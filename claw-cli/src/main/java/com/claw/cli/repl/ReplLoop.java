package com.claw.cli.repl;

import com.claw.core.api.dto.ContentBlockDTO;
import com.claw.core.api.dto.MessageDTO;
import com.claw.core.api.dto.MessageRequestDTO;
import com.claw.core.api.dto.StreamEventDTO;
import com.claw.core.api.provider.ProviderClient;
import com.claw.core.config.ClawConfig;
import com.claw.core.exception.ClawException;
import com.claw.core.permission.PermissionContext;
import com.claw.core.permission.PermissionEnforcer;
import com.claw.core.session.CompactionResult;
import com.claw.core.session.ConversationSession;
import com.claw.core.session.SessionCompactor;
import com.claw.core.session.SessionDO;
import com.claw.core.session.SessionStore;
import com.claw.tools.ToolRegistry;
import com.claw.tools.ToolResultDTO;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.jline.reader.EndOfFileException;
import org.jline.reader.LineReader;
import org.jline.reader.LineReaderBuilder;
import org.jline.reader.UserInterruptException;
import org.jline.terminal.Terminal;
import org.jline.terminal.TerminalBuilder;
import org.jline.utils.NonBlockingReader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Scanner;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 交互式 REPL 主循环
 * 使用 JLine 提供行编辑、历史记录，支持斜杠命令
 * 流式对话在后台线程执行，主线程监听 ESC 键以中断
 */
@Component
public class ReplLoop {

    private static final Logger log = LoggerFactory.getLogger(ReplLoop.class);
    private static final int MAX_TOOL_ROUNDS = 10;

    private static final String RESET  = "[0m";
    private static final String BOLD   = "[1m";
    private static final String CYAN   = "[36m";
    private static final String YELLOW = "[33m";
    private static final String DIM    = "[2m";
    private static final String RED    = "[31m";

    private static final String PROMPT = CYAN + "claw>" + RESET + " ";

    private final ProviderClient providerClient;
    private final ToolRegistry toolRegistry;
    private final SessionStore sessionStore;
    private final PermissionEnforcer permissionEnforcer;
    private final SlashCommandHandler slashCommandHandler;
    private final ClawConfig config;
    private final SessionCompactor sessionCompactor;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public ReplLoop(ProviderClient providerClient,
                    ToolRegistry toolRegistry,
                    SessionStore sessionStore,
                    PermissionEnforcer permissionEnforcer,
                    SlashCommandHandler slashCommandHandler,
                    ClawConfig config,
                    SessionCompactor sessionCompactor) {
        this.providerClient = providerClient;
        this.toolRegistry = toolRegistry;
        this.sessionStore = sessionStore;
        this.permissionEnforcer = permissionEnforcer;
        this.slashCommandHandler = slashCommandHandler;
        this.config = config;
        this.sessionCompactor = sessionCompactor;
    }

    /**
     * 启动 REPL 循环，阻塞直到用户退出
     */
    public void start() {
        log.info("启动 REPL 循环: model={}", config.getModel());

        ExecutorService streamExecutor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "claw-stream");
            t.setDaemon(true);
            return t;
        });

        try {
            try (Terminal terminal = TerminalBuilder.builder()
                    .system(true)
                    .jna(true)       // 在 Windows 上使用 JNA 创建真实终端，支持 raw 模式和 ESC 序列
                    .build()) {
                LineReader lineReader = LineReaderBuilder.builder()
                        .terminal(terminal)
                        .variable(LineReader.HISTORY_FILE,
                                System.getProperty("user.home") + "/.claw_history")
                        .build();

                PrintWriter writer = terminal.writer();
                ConversationSession session = newSession();

                // 注入终端，使斜杠命令（如 /permissions）可显示交互式选择器
                slashCommandHandler.setLineReader(lineReader);

                printWelcome(writer);

                while (true) {
                    String input;
                    try {
                        input = lineReader.readLine(PROMPT);
                    } catch (UserInterruptException e) {
                        log.debug("收到 UserInterrupt，继续");
                        continue;
                    } catch (EndOfFileException e) {
                        log.info("收到 EOF，退出 REPL");
                        writer.println();
                        break;
                    }

                    if (input == null || input.trim().isEmpty()) {
                        continue;
                    }

                    String trimmed = input.trim();

                    if (trimmed.startsWith("/")) {
                        SlashCommandHandler.CommandResult cmdResult =
                                slashCommandHandler.handle(trimmed, session, writer);
                        if (cmdResult.getAction() == SlashCommandHandler.CommandResult.Action.EXIT) {
                            break;
                        }
                        if (cmdResult.getAction() == SlashCommandHandler.CommandResult.Action.REPLACE_SESSION) {
                            session = cmdResult.getNewSession();
                        }
                        continue;
                    }

                    // 每次对话前重新读取当前权限模式，确保 /permissions 切换立即生效
                    PermissionContext permCtx = new PermissionContext(
                            config.getPermissionMode(),
                            config.getWorkspaceRoot() != null ? config.getWorkspaceRoot() : ".");

                    session.addUserMessage(trimmed);

                    // 在后台线程执行流式对话，主线程通过 ESC 键可随时中断
                    final ConversationSession taskSession = session;
                    final AtomicReference<ConversationSession> nextSessionRef =
                            new AtomicReference<>(session);
                    final AtomicReference<Exception> errorRef = new AtomicReference<>();

                    Future<?> future = streamExecutor.submit(() -> {
                        try {
                            nextSessionRef.set(runConversationRound(taskSession, permCtx, writer));
                        } catch (Exception e) {
                            errorRef.set(e);
                        }
                    });

                    boolean cancelled = waitWithEscCancel(future, terminal);

                    if (cancelled) {
                        writer.println("\n" + YELLOW + "[已中断]" + RESET);
                        writer.flush();
                    } else if (errorRef.get() != null) {
                        Exception e = errorRef.get();
                        if (e instanceof ClawException) {
                            ClawException ce = (ClawException) e;
                            log.error("API 调用失败: code={}, msg={}", ce.getErrorCode(), ce.getMessage());
                            writer.println(RED + "[错误] " + ce.getMessage() + RESET);
                        } else {
                            log.error("未预期异常", e);
                            writer.println(RED + "[错误] " + e.getMessage() + RESET);
                        }
                        writer.flush();
                    } else {
                        session = nextSessionRef.get();
                    }
                }

                if (!session.getMessages().isEmpty()) {
                    sessionStore.save(session);
                    log.info("会话已保存: sessionId={}", session.getSessionId());
                }

                slashCommandHandler.setLineReader(null);

            } catch (IOException e) {
                log.error("终端初始化失败，降级到标准 IO: {}", e.getMessage());
                runFallbackRepl();
            }
        } finally {
            streamExecutor.shutdownNow();
        }
    }

    // -------------------------------------------------------------------------
    // 私有方法
    // -------------------------------------------------------------------------

    /**
     * 等待 future 完成，期间每 50ms 检查一次 ESC 键（ASCII 27）。
     * 收到 ESC 则取消 API 请求、中断 future，返回 true。
     *
     * @param future   后台流式任务
     * @param terminal JLine 终端（NonBlockingReader 用于原始键盘输入）
     * @return true 表示被 ESC 中断，false 表示正常完成或出错
     */
    private boolean waitWithEscCancel(Future<?> future, Terminal terminal) {
        try {
            NonBlockingReader nbReader = terminal.reader();
            while (!future.isDone()) {
                int ch = nbReader.read(50L);
                if (ch == 27) { // ESC
                    log.info("收到 ESC，取消当前流式任务");
                    providerClient.cancel();
                    future.cancel(true);
                    try {
                        future.get(3, TimeUnit.SECONDS);
                    } catch (Exception ignored) {}
                    return true;
                }
            }
            future.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            providerClient.cancel();
            future.cancel(true);
            return true;
        } catch (ExecutionException e) {
            // 异常已存入 errorRef，由调用方处理
        } catch (IOException e) {
            log.warn("ESC 键监听读取出错: {}", e.getMessage());
        }
        return false;
    }

    private ConversationSession newSession() {
        return new ConversationSession(UUID.randomUUID().toString(), config.getModel());
    }

    private ConversationSession runConversationRound(ConversationSession session,
                                                     PermissionContext permCtx,
                                                     PrintWriter writer) {
        for (int round = 0; round < MAX_TOOL_ROUNDS; round++) {
            log.debug("REPL 对话轮次: round={}", round);

            // 超过 token 阈值时自动压缩，避免上下文窗口溢出
            if (sessionCompactor.shouldCompact(session)) {
                log.info("触发会话压缩: messageCount={}", session.getMessages().size());
                CompactionResult cr = sessionCompactor.compact(session);
                session = cr.getCompactedSession();
                writer.println(DIM + "[会话已压缩，移除 " + cr.getRemovedMessageCount()
                        + " 条历史消息]" + RESET);
                writer.flush();
            }

            MessageRequestDTO request = buildRequest(session);
            StringBuilder textAccumulator = new StringBuilder();
            List<ToolCallInfo> toolCalls = new ArrayList<>();
            final ToolCallInfo[] currentToolRef = {null};

            providerClient.streamMessage(request, event -> {
                if (event == null || event.getType() == null) {
                    return;
                }
                switch (event.getType()) {
                    case "content_block_delta":
                        if ("text_delta".equals(event.getDeltaType())
                                && event.getText() != null
                                && !event.getText().isEmpty()) {
                            textAccumulator.append(event.getText());
                            System.out.print(event.getText());
                            System.out.flush();
                        } else if ("input_json_delta".equals(event.getDeltaType())
                                && event.getPartialJson() != null
                                && currentToolRef[0] != null) {
                            currentToolRef[0].jsonAccumulator.append(event.getPartialJson());
                        }
                        break;
                    case "content_block_start":
                        if ("tool_use".equals(event.getContentBlockType())) {
                            ToolCallInfo tc = new ToolCallInfo(
                                    event.getToolName(), event.getToolId());
                            toolCalls.add(tc);
                            currentToolRef[0] = tc;
                            System.out.println();
                            System.out.print(YELLOW + "[调用工具: " + event.getToolName()
                                    + "]" + RESET + " ");
                            System.out.flush();
                            log.info("工具调用: name={}, id={}",
                                    event.getToolName(), event.getToolId());
                        }
                        break;
                    case "message_stop":
                        System.out.println();
                        System.out.flush();
                        break;
                    case "message_delta":
                        if (event.getOutputTokens() > 0) {
                            log.debug("本轮输出 token: {}", event.getOutputTokens());
                        }
                        break;
                    default:
                        break;
                }
            });

            // 记录助手文本
            String assistantText = textAccumulator.toString();
            log.info("模型响应累计文本长度: {} 字符", assistantText.length());
            if (!assistantText.isEmpty()) {
                session.addAssistantMessage(assistantText, 0, 0);
            } else {
                System.out.println();
                System.out.flush();
            }

            if (toolCalls.isEmpty()) {
                break;
            }

            // 执行工具，追加结果
            for (ToolCallInfo tc : toolCalls) {
                JsonNode input = parseJson(tc.jsonAccumulator.toString());
                ToolResultDTO result = toolRegistry.dispatch(tc.name, input, permCtx);
                String content = result.isSuccess() ? result.getOutput() : result.getError();

                System.out.println(DIM + "[工具结果: " + tc.name + "] "
                        + truncate(content, 150) + RESET);
                System.out.flush();

                SessionDO toolResult = new SessionDO();
                toolResult.setType("user_message");
                toolResult.setSessionId(session.getSessionId());
                toolResult.setContent("[tool_result:" + tc.id + "] "
                        + (content != null ? content : ""));
                toolResult.setTimestamp(java.time.Instant.now().toString());
                session.addRecord(toolResult);
            }
        }
        return session;
    }

    private MessageRequestDTO buildRequest(ConversationSession session) {
        MessageRequestDTO request = new MessageRequestDTO();
        request.setModel(config.getModel());
        request.setMaxTokens(config.getMaxTokens() > 0 ? config.getMaxTokens() : 8096);
        request.setStream(true);
        request.setTools(toolRegistry.getAllSchemas());

        List<MessageDTO> messages = new ArrayList<>();
        for (SessionDO record : session.getMessages()) {
            String role = "user_message".equals(record.getType()) ? "user" : "assistant";
            MessageDTO msg = new MessageDTO();
            msg.setRole(role);
            ContentBlockDTO block = new ContentBlockDTO();
            block.setType("text");
            block.setText(record.getContent());
            msg.setContent(Collections.singletonList(block));
            messages.add(msg);
        }
        request.setMessages(messages);
        return request;
    }

    private JsonNode parseJson(String json) {
        try {
            return objectMapper.readTree(json == null || json.isEmpty() ? "{}" : json);
        } catch (JsonProcessingException e) {
            log.warn("工具参数 JSON 解析失败: {}", e.getMessage());
            return objectMapper.createObjectNode();
        }
    }

    private String truncate(String s, int maxLen) {
        if (s == null) {
            return "(null)";
        }
        return s.length() > maxLen ? s.substring(0, maxLen) + "..." : s;
    }

    private void printWelcome(PrintWriter writer) {
        writer.println(BOLD + CYAN);
        writer.println("  ██████╗██╗      █████╗ ██╗    ██╗");
        writer.println(" ██╔════╝██║     ██╔══██╗██║    ██║");
        writer.println(" ██║     ██║     ███████║██║ █╗ ██║");
        writer.println(" ██║     ██║     ██╔══██║██║███╗██║");
        writer.println(" ╚██████╗███████╗██║  ██║╚███╔███╔╝");
        writer.println("  ╚═════╝╚══════╝╚═╝  ╚═╝ ╚══╝╚══╝ ");
        writer.println(RESET);
        writer.println("输入提示开始对话，/help 查看命令，/exit 退出");
        writer.println(DIM + "提示：按 ESC 可中断当前正在进行的对话" + RESET);
        writer.println();
        writer.flush();
    }

    private void runFallbackRepl() {
        log.warn("使用标准 IO 降级 REPL");
        PrintWriter writer = new PrintWriter(System.out, true);
        ConversationSession session = newSession();

        Scanner scanner = new Scanner(System.in);
        writer.println("claw REPL (降级模式)。输入 /exit 退出。");

        while (scanner.hasNextLine()) {
            String line = scanner.nextLine().trim();
            if (line.isEmpty()) {
                continue;
            }
            if (line.startsWith("/")) {
                SlashCommandHandler.CommandResult cmdResult =
                        slashCommandHandler.handle(line, session, writer);
                if (cmdResult.getAction() == SlashCommandHandler.CommandResult.Action.EXIT) {
                    break;
                }
                if (cmdResult.getAction() == SlashCommandHandler.CommandResult.Action.REPLACE_SESSION) {
                    session = cmdResult.getNewSession();
                }
                continue;
            }
            // 每次对话前重新读取当前权限模式
            PermissionContext permCtx = new PermissionContext(
                    config.getPermissionMode(),
                    config.getWorkspaceRoot() != null ? config.getWorkspaceRoot() : ".");
            try {
                session.addUserMessage(line);
                session = runConversationRound(session, permCtx, writer);
            } catch (Exception e) {
                writer.println(RED + "[错误] " + e.getMessage() + RESET);
            }
        }
    }

    // -------------------------------------------------------------------------
    // 内部类
    // -------------------------------------------------------------------------

    private static class ToolCallInfo {
        final String name;
        final String id;
        final StringBuilder jsonAccumulator = new StringBuilder();

        ToolCallInfo(String name, String id) {
            this.name = name;
            this.id = id;
        }
    }
}
