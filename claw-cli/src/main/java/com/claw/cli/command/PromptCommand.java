package com.claw.cli.command;

import com.claw.core.api.dto.ContentBlockDTO;
import com.claw.core.api.dto.MessageDTO;
import com.claw.core.api.dto.MessageRequestDTO;
import com.claw.core.api.dto.StreamEventDTO;
import com.claw.core.api.provider.ProviderClient;
import com.claw.core.config.ClawConfig;
import com.claw.core.exception.ClawException;
import com.claw.core.permission.PermissionContext;
import com.claw.core.permission.PermissionEnforcer;
import com.claw.core.session.ConversationSession;
import com.claw.core.session.SessionDO;
import com.claw.core.session.SessionStore;
import com.claw.tools.ToolRegistry;
import com.claw.tools.ToolResultDTO;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import picocli.CommandLine.Command;
import picocli.CommandLine.Parameters;

import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;

/**
 * prompt 子命令：向 Claude 发送单次提示并流式输出结果
 * 支持工具调用循环（tool_use → tool_result）
 *
 * <pre>
 *   claw prompt "列出当前目录文件"
 * </pre>
 */
@Command(
        name = "prompt",
        description = "向 Claude 发送提示并流式输出结果",
        mixinStandardHelpOptions = true
)
public class PromptCommand implements Callable<Integer> {

    private static final Logger log = LoggerFactory.getLogger(PromptCommand.class);
    private static final int MAX_TOOL_ROUNDS = 10;

    @Parameters(index = "0", description = "发送给 Claude 的提示文本")
    public String prompt;

    private final ProviderClient providerClient;
    private final ToolRegistry toolRegistry;
    private final SessionStore sessionStore;
    private final PermissionEnforcer permissionEnforcer;
    private final ClawConfig config;
    private final PrintWriter writer;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public PromptCommand(ProviderClient providerClient,
                         ToolRegistry toolRegistry,
                         SessionStore sessionStore,
                         PermissionEnforcer permissionEnforcer,
                         ClawConfig config,
                         PrintWriter writer) {
        this.providerClient = providerClient;
        this.toolRegistry = toolRegistry;
        this.sessionStore = sessionStore;
        this.permissionEnforcer = permissionEnforcer;
        this.config = config;
        this.writer = writer;
    }

    /**
     * 执行 prompt 命令
     *
     * @return 0 成功，1 失败
     */
    @Override
    public Integer call() {
        log.info("执行 prompt 命令: prompt={}", prompt);
        try {
            String sessionId = UUID.randomUUID().toString();
            ConversationSession session = new ConversationSession(sessionId, config.getModel());
            session.addUserMessage(prompt);

            PermissionContext permCtx = new PermissionContext(
                    config.getPermissionMode(),
                    config.getWorkspaceRoot() != null ? config.getWorkspaceRoot() : ".");

            runConversationLoop(session, permCtx);

            sessionStore.save(session);
            log.info("会话已保存: sessionId={}", session.getSessionId());
            return 0;

        } catch (ClawException e) {
            log.error("API 调用失败: code={}, msg={}", e.getErrorCode(), e.getMessage());
            writer.println("[错误] " + e.getMessage());
            writer.flush();
            return 1;
        } catch (Exception e) {
            log.error("未预期异常", e);
            writer.println("[错误] " + e.getMessage());
            writer.flush();
            return 1;
        }
    }

    // -------------------------------------------------------------------------
    // 私有方法：对话循环
    // -------------------------------------------------------------------------

    private void runConversationLoop(ConversationSession session, PermissionContext permCtx) {
        for (int round = 0; round < MAX_TOOL_ROUNDS; round++) {
            log.debug("对话轮次: round={}", round);

            MessageRequestDTO request = buildRequest(session);
            StreamAccumulator accumulator = new StreamAccumulator();

            providerClient.streamMessage(request, event -> handleStreamEvent(event, accumulator));

            // 记录助手文本到会话
            String assistantText = accumulator.getText();
            if (!assistantText.isEmpty()) {
                session.addAssistantMessage(assistantText, 0, accumulator.getOutputTokens());
            }

            // 无工具调用则结束
            List<ToolCallInfo> toolCalls = accumulator.getToolCalls();
            if (toolCalls.isEmpty()) {
                log.debug("无工具调用，对话结束");
                break;
            }

            // 执行工具，将结果作为 user 消息追加到会话
            for (ToolCallInfo tc : toolCalls) {
                JsonNode input = parseJson(tc.jsonAccumulator.toString());
                ToolResultDTO result = toolRegistry.dispatch(tc.name, input, permCtx);
                String content = result.isSuccess() ? result.getOutput() : result.getError();

                writer.println("\u001B[2m[工具结果: " + tc.name + "] " +
                        truncate(content, 150) + "\u001B[0m");
                writer.flush();

                // 将工具结果作为用户消息追加
                SessionDO toolResult = new SessionDO();
                toolResult.setType("user_message");
                toolResult.setSessionId(session.getSessionId());
                toolResult.setContent("[tool_result:" + tc.id + "] " + (content != null ? content : ""));
                toolResult.setTimestamp(java.time.Instant.now().toString());
                session.addRecord(toolResult);
            }
            log.debug("工具轮次完成，继续: toolCount={}", toolCalls.size());
        }
    }

    private void handleStreamEvent(StreamEventDTO event, StreamAccumulator accumulator) {
        if (event == null || event.getType() == null) {
            return;
        }
        switch (event.getType()) {
            case "content_block_delta":
                if ("text_delta".equals(event.getDeltaType()) && event.getText() != null) {
                    accumulator.appendText(event.getText());
                    writer.print(event.getText());
                    writer.flush();
                } else if ("input_json_delta".equals(event.getDeltaType())) {
                    accumulator.appendToolJson(event.getPartialJson());
                }
                break;
            case "content_block_start":
                if ("tool_use".equals(event.getContentBlockType())) {
                    accumulator.startToolCall(event.getToolName(), event.getToolId());
                    writer.println();
                    writer.print("\u001B[33m[调用工具: " + event.getToolName() + "]\u001B[0m ");
                    writer.flush();
                    log.info("工具调用开始: name={}, id={}", event.getToolName(), event.getToolId());
                }
                break;
            case "message_delta":
                if (event.getOutputTokens() > 0) {
                    accumulator.setOutputTokens(event.getOutputTokens());
                }
                break;
            case "message_stop":
                writer.println();
                writer.flush();
                break;
            default:
                log.debug("忽略事件: {}", event.getType());
                break;
        }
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

    // -------------------------------------------------------------------------
    // 内部类
    // -------------------------------------------------------------------------

    private static class StreamAccumulator {
        private final StringBuilder textBuilder = new StringBuilder();
        private final List<ToolCallInfo> toolCalls = new ArrayList<>();
        private ToolCallInfo currentToolCall;
        private int outputTokens;

        void appendText(String text) { textBuilder.append(text); }

        void startToolCall(String name, String id) {
            currentToolCall = new ToolCallInfo(name, id);
            toolCalls.add(currentToolCall);
        }

        void appendToolJson(String json) {
            if (currentToolCall != null && json != null) {
                currentToolCall.jsonAccumulator.append(json);
            }
        }

        void setOutputTokens(int tokens) { this.outputTokens = tokens; }

        String getText() { return textBuilder.toString(); }
        List<ToolCallInfo> getToolCalls() { return toolCalls; }
        int getOutputTokens() { return outputTokens; }
    }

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
