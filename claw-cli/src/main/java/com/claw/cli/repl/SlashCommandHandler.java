package com.claw.cli.repl;

import com.claw.core.config.ClawConfig;
import com.claw.core.permission.PermissionMode;
import com.claw.core.session.CompactionResult;
import com.claw.core.session.ConversationSession;
import com.claw.core.session.SessionCompactor;
import com.claw.core.session.SessionStore;
import org.jline.reader.LineReader;
import org.jline.terminal.Attributes;
import org.jline.terminal.Terminal;
import org.jline.utils.NonBlockingReader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * REPL 斜杠命令处理器
 *
 * <p>支持的命令：
 * /help, /exit, /clear, /session, /tokens,
 * /compact, /resume, /model, /permissions, /cost, /status, /config, /version, /diff
 */
@Component
public class SlashCommandHandler {

    private static final Logger log = LoggerFactory.getLogger(SlashCommandHandler.class);

    // -----------------------------------------------------------------------
    // ANSI 颜色常量
    // -----------------------------------------------------------------------

    private static final String RESET  = "\u001B[0m";
    private static final String BOLD   = "\u001B[1m";
    private static final String CYAN   = "\u001B[36m";
    private static final String YELLOW = "\u001B[33m";
    private static final String GREEN  = "\u001B[32m";
    private static final String DIM    = "\u001B[2m";
    private static final String RED    = "\u001B[31m";

    /** claw-java 版本号 */
    private static final String VERSION = "1.0.0-SNAPSHOT";

    // -----------------------------------------------------------------------
    // 命令结果
    // -----------------------------------------------------------------------

    /**
     * 命令执行结果：包含动作类型和可选的新会话（/clear、/resume 时使用）
     */
    public static class CommandResult {

        public enum Action {
            /** 命令已处理，继续 REPL */
            HANDLED,
            /** 未识别的斜杠命令 */
            UNKNOWN,
            /** 请求退出 REPL */
            EXIT,
            /** 需要用新会话替换当前会话（/clear、/resume） */
            REPLACE_SESSION
        }

        private final Action action;
        private final ConversationSession newSession;

        private CommandResult(Action action, ConversationSession newSession) {
            this.action = action;
            this.newSession = newSession;
        }

        public static CommandResult handled() {
            return new CommandResult(Action.HANDLED, null);
        }

        public static CommandResult unknown() {
            return new CommandResult(Action.UNKNOWN, null);
        }

        public static CommandResult exit() {
            return new CommandResult(Action.EXIT, null);
        }

        public static CommandResult replaceSession(ConversationSession session) {
            return new CommandResult(Action.REPLACE_SESSION, session);
        }

        public Action getAction() { return action; }

        public ConversationSession getNewSession() { return newSession; }
    }

    // -----------------------------------------------------------------------
    // 依赖
    // -----------------------------------------------------------------------

    private final SessionCompactor sessionCompactor;
    private final SessionStore sessionStore;
    private final ClawConfig config;

    /** 当前 JLine LineReader，由 ReplLoop 在创建后注入；null 表示非交互环境 */
    private volatile LineReader lineReader;

    public SlashCommandHandler(SessionCompactor sessionCompactor,
                               SessionStore sessionStore,
                               ClawConfig config) {
        this.sessionCompactor = sessionCompactor;
        this.sessionStore = sessionStore;
        this.config = config;
    }

    /**
     * 注入当前 REPL LineReader，使 /permissions 等命令可以显示交互式选择器
     * ReplLoop 在创建 LineReader 后调用此方法，退出时传入 null
     *
     * @param lineReader JLine LineReader，或 null（非交互模式）
     */
    public void setLineReader(LineReader lineReader) {
        this.lineReader = lineReader;
    }

    // -----------------------------------------------------------------------
    // 主入口
    // -----------------------------------------------------------------------

    /**
     * 处理斜杠命令
     *
     * @param input   用户输入（以 / 开头）
     * @param session 当前会话
     * @param writer  输出目标
     * @return 命令执行结果
     */
    public CommandResult handle(String input, ConversationSession session, PrintWriter writer) {
        if (input == null || !input.startsWith("/")) {
            return CommandResult.unknown();
        }

        String[] parts = input.trim().split("\\s+", 2);
        String command = parts[0].toLowerCase();
        String args = parts.length > 1 ? parts[1].trim() : "";

        log.debug("处理斜杠命令: command={}, args={}", command, args);

        switch (command) {
            case "/help":
            case "/?":
                printHelp(writer);
                return CommandResult.handled();

            case "/exit":
            case "/quit":
            case "/q":
                writer.println(DIM + "再见！" + RESET);
                writer.flush();
                return CommandResult.exit();

            case "/clear":
                return doClear(session, writer);

            case "/session":
                printSession(session, writer);
                return CommandResult.handled();

            case "/tokens":
                printTokens(session, writer);
                return CommandResult.handled();

            case "/compact":
                return doCompact(session, writer);

            case "/resume":
                return doResume(args, session, writer);

            case "/model":
                return doModel(args, writer);

            case "/permissions":
            case "/permission":
                return doPermissions(args, writer);

            case "/cost":
                printCost(session, writer);
                return CommandResult.handled();

            case "/status":
                printStatus(session, writer);
                return CommandResult.handled();

            case "/config":
                printConfig(writer);
                return CommandResult.handled();

            case "/version":
                printVersion(writer);
                return CommandResult.handled();

            case "/diff":
                printDiff(writer);
                return CommandResult.handled();

            default:
                writer.println(YELLOW + "未知命令: " + command + "，输入 /help 查看可用命令" + RESET);
                writer.flush();
                return CommandResult.unknown();
        }
    }

    // -----------------------------------------------------------------------
    // 命令实现
    // -----------------------------------------------------------------------

    /**
     * /clear — 清除当前会话，开始新会话
     * 先保存旧会话，再返回新会话替换信号
     */
    private CommandResult doClear(ConversationSession session, PrintWriter writer) {
        if (!session.getMessages().isEmpty()) {
            sessionStore.save(session);
            log.info("clearSession: 旧会话已保存, sessionId={}", session.getSessionId());
        }
        ConversationSession fresh = new ConversationSession(
                UUID.randomUUID().toString(), config.getModel());
        writer.println(DIM + "会话已清除，开始新对话。" + RESET);
        writer.flush();
        return CommandResult.replaceSession(fresh);
    }

    /**
     * /compact — 立即触发会话压缩
     */
    private CommandResult doCompact(ConversationSession session, PrintWriter writer) {
        int before = session.getMessages().size();
        if (before == 0) {
            writer.println(DIM + "当前会话为空，无需压缩。" + RESET);
            writer.flush();
            return CommandResult.handled();
        }

        CompactionResult result = sessionCompactor.compact(session);
        int removed = result.getRemovedMessageCount();
        int after = result.getCompactedSession().getMessages().size();

        writer.println(CYAN + "会话压缩完成：移除 " + removed + " 条历史消息，保留 " + after
                + " 条消息。" + RESET);
        writer.flush();

        log.info("手动压缩: before={}, removed={}, after={}", before, removed, after);
        return CommandResult.replaceSession(result.getCompactedSession());
    }

    /**
     * /resume [latest | session-id | /path/to/file.jsonl] — 加载已保存的会话
     */
    private CommandResult doResume(String args, ConversationSession current, PrintWriter writer) {
        if (!current.getMessages().isEmpty()) {
            sessionStore.save(current);
            log.info("resume: 当前会话已保存, sessionId={}", current.getSessionId());
        }

        Optional<ConversationSession> loaded;

        if (args.isEmpty() || "latest".equals(args)) {
            loaded = sessionStore.loadLatest();
            if (!loaded.isPresent()) {
                writer.println(YELLOW + "没有找到已保存的会话。" + RESET);
                writer.flush();
                return CommandResult.handled();
            }
        } else if (args.contains("/") || args.contains("\\") || args.endsWith(".jsonl")) {
            // 路径形式
            loaded = sessionStore.loadFromPath(args);
        } else {
            // 按 session ID 加载
            loaded = sessionStore.load(args);
        }

        if (!loaded.isPresent()) {
            writer.println(YELLOW + "无法加载会话: " + (args.isEmpty() ? "latest" : args) + RESET);
            writer.flush();
            return CommandResult.handled();
        }

        ConversationSession resumed = loaded.get();
        writer.println(GREEN + "已加载会话: " + resumed.getSessionId()
                + "（" + resumed.getMessages().size() + " 条消息）" + RESET);
        writer.flush();
        log.info("resume: sessionId={}, messages={}", resumed.getSessionId(),
                resumed.getMessages().size());
        return CommandResult.replaceSession(resumed);
    }

    /**
     * /model [model-name] — 显示或切换当前模型
     */
    private CommandResult doModel(String args, PrintWriter writer) {
        if (args.isEmpty()) {
            writer.println();
            writer.println(BOLD + "当前模型：" + RESET + config.getModel());
            writer.println(DIM + "用法：/model <model-id>  — 例：/model claude-sonnet-4-6" + RESET);
            writer.println();
            writer.flush();
        } else {
            String oldModel = config.getModel();
            config.setModel(args);
            writer.println(GREEN + "模型已切换：" + oldModel + " → " + args + RESET);
            writer.flush();
            log.info("模型切换: {} → {}", oldModel, args);
        }
        return CommandResult.handled();
    }

    /**
     * /permissions [mode] — 显示或切换权限模式
     * 无参数时：若终端支持则显示箭头键交互列表，否则显示文本提示
     * 有参数时：直接切换到指定模式
     */
    private CommandResult doPermissions(String args, PrintWriter writer) {
        if (args.isEmpty()) {
            if (lineReader != null) {
                // 交互式选择
                PermissionMode selected = showPermissionSelector(writer);
                if (selected != null && selected != config.getPermissionMode()) {
                    PermissionMode oldMode = config.getPermissionMode();
                    config.setPermissionMode(selected);
                    writer.println(GREEN + "权限模式已切换：" + formatPermMode(oldMode)
                            + " → " + formatPermMode(selected) + RESET);
                    writer.flush();
                    log.info("权限模式切换: {} → {}", oldMode, selected);
                } else if (selected != null) {
                    writer.println(DIM + "权限模式未变：" + formatPermMode(selected) + RESET);
                    writer.flush();
                } else {
                    writer.println(DIM + "已取消" + RESET);
                    writer.flush();
                }
            } else {
                // 非交互式：纯文本提示
                writer.println();
                writer.println(BOLD + "当前权限模式：" + RESET + formatPermMode(config.getPermissionMode()));
                writer.println();
                writer.println("  可选值：");
                writer.println("    read-only        仅允许读文件");
                writer.println("    workspace-write  允许读写工作目录内的文件和执行 bash");
                writer.println("    full-access      允许读写任意路径，可执行任意 bash");
                writer.println();
                writer.println(DIM + "用法：/permissions <mode>" + RESET);
                writer.println();
                writer.flush();
            }
            return CommandResult.handled();
        } else {
            PermissionMode newMode = parsePermMode(args);
            if (newMode == null) {
                writer.println(YELLOW + "未知权限模式: " + args
                        + "。有效值：read-only | workspace-write | full-access" + RESET);
                writer.flush();
                return CommandResult.handled();
            }
            PermissionMode oldMode = config.getPermissionMode();
            config.setPermissionMode(newMode);
            writer.println(GREEN + "权限模式已切换：" + formatPermMode(oldMode)
                    + " → " + formatPermMode(newMode) + RESET);
            writer.flush();
            log.info("权限模式切换: {} → {}", oldMode, newMode);
        }
        return CommandResult.handled();
    }

    /**
     * /cost — 显示 token 用量与估算费用（使用 claude-opus-4-x 定价）
     */
    private void printCost(ConversationSession session, PrintWriter writer) {
        long inputTokens = session.getTotalInputTokens();
        long outputTokens = session.getTotalOutputTokens();

        // Opus 4 定价（$/百万 token，仅估算用）
        double inputPricePerM = 15.0;
        double outputPricePerM = 75.0;

        double inputCost  = inputTokens  * inputPricePerM  / 1_000_000.0;
        double outputCost = outputTokens * outputPricePerM / 1_000_000.0;
        double totalCost  = inputCost + outputCost;

        writer.println();
        writer.println(BOLD + "Token 用量与费用估算：" + RESET);
        writer.printf("  输入 token    : %,d  （≈ $%.4f）%n", inputTokens, inputCost);
        writer.printf("  输出 token    : %,d  （≈ $%.4f）%n", outputTokens, outputCost);
        writer.printf("  合计          : %,d  （≈ $%.4f）%n", inputTokens + outputTokens, totalCost);
        writer.println(DIM + "  注：基于 claude-opus-4-x 参考定价，实际费用以 Anthropic 账单为准" + RESET);
        writer.println();
        writer.flush();
    }

    /**
     * /status — 显示会话完整状态快照
     */
    private void printStatus(ConversationSession session, PrintWriter writer) {
        writer.println();
        writer.println(BOLD + CYAN + "=== claw 状态 ===" + RESET);
        writer.println("  模型         : " + config.getModel());
        writer.println("  权限模式     : " + formatPermMode(config.getPermissionMode()));
        writer.println("  工作目录     : " + config.getWorkspaceRoot());
        writer.println("  API 地址     : " + config.getBaseUrl());
        writer.println("  会话 ID      : " + session.getSessionId());
        writer.println("  消息数       : " + session.getMessages().size());
        writer.printf("  输入 token   : %,d%n", session.getTotalInputTokens());
        writer.printf("  输出 token   : %,d%n", session.getTotalOutputTokens());
        writer.println();
        writer.flush();
    }

    /**
     * /config — 显示当前生效的配置
     */
    private void printConfig(PrintWriter writer) {
        writer.println();
        writer.println(BOLD + "当前配置：" + RESET);
        writer.println("  model           : " + config.getModel());
        writer.println("  permissionMode  : " + formatPermMode(config.getPermissionMode()));
        writer.println("  maxTokens       : " + config.getMaxTokens());
        writer.println("  workspaceRoot   : " + config.getWorkspaceRoot());
        writer.println("  baseUrl         : " + config.getBaseUrl());
        String apiKey = config.getApiKey();
        String maskedKey = (apiKey != null && apiKey.length() > 8)
                ? apiKey.substring(0, 7) + "***"
                : (apiKey != null ? "***" : "(未设置)");
        writer.println("  apiKey          : " + maskedKey);
        writer.println();
        writer.println(DIM + "配置文件搜索顺序：");
        writer.println("  1. ~/.claw/config.json");
        writer.println("  2. .claw.json（当前目录）");
        writer.println("  3. .claw/settings.local.json");
        writer.println("  4. 环境变量（最高优先级）" + RESET);
        writer.println();
        writer.flush();
    }

    /**
     * /version — 显示版本信息
     */
    private void printVersion(PrintWriter writer) {
        writer.println();
        writer.println(BOLD + "claw-java " + VERSION + RESET);
        writer.println("  Java  : " + System.getProperty("java.version"));
        writer.println("  JVM   : " + System.getProperty("java.vm.name"));
        writer.println("  OS    : " + System.getProperty("os.name") + " " + System.getProperty("os.version"));
        writer.println();
        writer.flush();
    }

    /**
     * /diff — 显示当前工作目录的 git diff（仅 staged + unstaged 变更）
     */
    private void printDiff(PrintWriter writer) {
        try {
            Process process = Runtime.getRuntime().exec(
                    new String[]{"git", "diff", "HEAD"},
                    null,
                    new java.io.File(config.getWorkspaceRoot() != null
                            ? config.getWorkspaceRoot() : "."));

            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getInputStream()))) {
                StringBuilder output = new StringBuilder();
                String line;
                int lineCount = 0;
                while ((line = reader.readLine()) != null && lineCount < 200) {
                    output.append(line).append("\n");
                    lineCount++;
                }
                process.waitFor();

                if (output.length() == 0) {
                    writer.println(DIM + "无变更（working tree clean）" + RESET);
                } else {
                    if (lineCount >= 200) {
                        output.append(DIM).append("... (输出已截断，超过 200 行)").append(RESET);
                    }
                    writer.println(output);
                }
            }
        } catch (Exception e) {
            writer.println(YELLOW + "git diff 执行失败: " + e.getMessage() + RESET);
            log.warn("git diff 执行失败: {}", e.getMessage());
        }
        writer.flush();
    }

    // -----------------------------------------------------------------------
    // 帮助文本
    // -----------------------------------------------------------------------

    private void printHelp(PrintWriter writer) {
        writer.println();
        writer.println(BOLD + CYAN + "可用斜杠命令：" + RESET);
        writer.println();
        writer.println("  " + BOLD + "/help" + RESET + "                          显示此帮助信息");
        writer.println("  " + BOLD + "/exit" + RESET + "                          退出 REPL");
        writer.println("  " + BOLD + "/clear" + RESET + "                         清除当前会话，开始新对话");
        writer.println("  " + BOLD + "/status" + RESET + "                        显示当前会话和配置状态");
        writer.println("  " + BOLD + "/session" + RESET + "                       显示当前会话信息");
        writer.println("  " + BOLD + "/tokens" + RESET + "                        显示 token 使用统计");
        writer.println("  " + BOLD + "/cost" + RESET + "                          显示 token 用量及费用估算");
        writer.println("  " + BOLD + "/compact" + RESET + "                       立即压缩会话历史");
        writer.println("  " + BOLD + "/resume" + RESET + " [latest|id|path]       恢复已保存的会话");
        writer.println("  " + BOLD + "/model" + RESET + " [model-id]              显示或切换模型");
        writer.println("  " + BOLD + "/permissions" + RESET + " [mode]            显示或切换权限模式");
        writer.println("  " + BOLD + "/config" + RESET + "                        显示当前配置");
        writer.println("  " + BOLD + "/version" + RESET + "                       显示版本信息");
        writer.println("  " + BOLD + "/diff" + RESET + "                          显示 git diff");
        writer.println();
        writer.flush();
    }

    // -----------------------------------------------------------------------
    // 保留的信息展示方法
    // -----------------------------------------------------------------------

    private void printSession(ConversationSession session, PrintWriter writer) {
        writer.println();
        writer.println(BOLD + "当前会话：" + RESET);
        writer.println("  ID      : " + session.getSessionId());
        writer.println("  模型    : " + session.getModel());
        writer.println("  消息数  : " + session.getMessages().size());
        writer.println();
        writer.flush();
    }

    private void printTokens(ConversationSession session, PrintWriter writer) {
        writer.println();
        writer.println(BOLD + "Token 使用统计：" + RESET);
        writer.printf("  输入    : %,d%n", session.getTotalInputTokens());
        writer.printf("  输出    : %,d%n", session.getTotalOutputTokens());
        writer.printf("  合计    : %,d%n",
                session.getTotalInputTokens() + session.getTotalOutputTokens());
        writer.println();
        writer.flush();
    }

    // -----------------------------------------------------------------------
    // 辅助方法
    // -----------------------------------------------------------------------

    private String formatPermMode(PermissionMode mode) {
        if (mode == null) {
            return "unknown";
        }
        switch (mode) {
            case READ_ONLY:       return "read-only";
            case WORKSPACE_WRITE: return "workspace-write";
            case FULL_ACCESS:     return "full-access";
            default:              return mode.name().toLowerCase();
        }
    }

    private PermissionMode parsePermMode(String input) {
        if (input == null) {
            return null;
        }
        switch (input.toLowerCase().replace("_", "-")) {
            case "read-only":
            case "readonly":
            case "ro":
                return PermissionMode.READ_ONLY;
            case "workspace-write":
            case "workspace_write":
            case "ww":
                return PermissionMode.WORKSPACE_WRITE;
            case "full-access":
            case "full_access":
            case "danger-full-access":
            case "fa":
                return PermissionMode.FULL_ACCESS;
            default:
                return null;
        }
    }

    /**
     * 显示权限模式交互选择器，用户通过 ↑/↓ 选择，Enter 确认，ESC/Ctrl-G 取消。
     * 使用 JLine lineReader.readBinding() 确保跨平台（含 Windows）方向键正确识别。
     *
     * @param writer 输出写入器
     * @return 用户选中的权限模式，或 null（取消/超时）
     */
    private PermissionMode showPermissionSelector(PrintWriter writer) {
        final String[] labels = {"read-only", "workspace-write", "full-access"};
        final String[] descs  = {
            "仅允许读文件",
            "允许读写工作目录内的文件和执行 bash",
            "允许读写任意路径，可执行任意 bash"
        };
        final PermissionMode[] modes = {
            PermissionMode.READ_ONLY,
            PermissionMode.WORKSPACE_WRITE,
            PermissionMode.FULL_ACCESS
        };

        // 定位当前模式
        int selected = 0;
        for (int i = 0; i < modes.length; i++) {
            if (modes[i] == config.getPermissionMode()) {
                selected = i;
                break;
            }
        }

        int menuLines = renderPermMenu(writer, labels, descs, selected);

        Terminal terminal = lineReader.getTerminal();
        NonBlockingReader nbReader = terminal.reader();
        log.info("权限选择器启动: terminal={}, reader={}",
                terminal.getClass().getSimpleName(), nbReader.getClass().getSimpleName());

        // readLine() 返回后 terminal 恢复 cooked 模式，必须切换 raw 模式才能逐字节读取
        Attributes savedAttrs = terminal.enterRawMode();
        log.info("权限选择器: 已切换 raw 模式");
        try {
            while (true) {
                int ch = nbReader.read(Long.MAX_VALUE);

                // READ_EXPIRED 是正常超时，静默继续；只记录真正收到的字符
                if (ch == NonBlockingReader.READ_EXPIRED) {
                    continue;
                }

                log.info("权限选择器-收到字节: ch={} (char='{}')",
                        ch, (ch >= 32 && ch < 127) ? (char) ch : '?');

                if (ch == NonBlockingReader.EOF) {
                    log.info("权限选择器: EOF，退出");
                    clearMenuLines(writer, menuLines);
                    return null;

                } else if (ch == '\r' || ch == '\n') {
                    log.info("权限选择器: Enter确认, selected={}", selected);
                    clearMenuLines(writer, menuLines);
                    return modes[selected];

                } else if (ch == 3 || ch == 7) {
                    // Ctrl-C (3) 或 Ctrl-G (7)
                    log.info("权限选择器: Ctrl取消 ch={}", ch);
                    clearMenuLines(writer, menuLines);
                    return null;

                } else if (ch == 27) {
                    // ESC 序列：读后续字节判断是单独 ESC 还是方向键
                    int next = nbReader.read(100);
                    log.info("权限选择器-ESC后续: next={} (char='{}')",
                            next, (next >= 32 && next < 127) ? (char) next : '?');

                    if (next == NonBlockingReader.READ_EXPIRED) {
                        log.info("权限选择器: 单独ESC，取消");
                        clearMenuLines(writer, menuLines);
                        return null;
                    } else if (next == '[' || next == 'O') {
                        int dir = nbReader.read(100);
                        log.info("权限选择器-方向字节: dir={} (char='{}')",
                                dir, (dir >= 32 && dir < 127) ? (char) dir : '?');
                        if (dir == 'A') {
                            selected = (selected - 1 + modes.length) % modes.length;
                            log.info("权限选择器: 上方向键, 新selected={}", selected);
                            clearMenuLines(writer, menuLines);
                            menuLines = renderPermMenu(writer, labels, descs, selected);
                        } else if (dir == 'B') {
                            selected = (selected + 1) % modes.length;
                            log.info("权限选择器: 下方向键, 新selected={}", selected);
                            clearMenuLines(writer, menuLines);
                            menuLines = renderPermMenu(writer, labels, descs, selected);
                        } else {
                            log.info("权限选择器: 未识别方向字节 dir={}", dir);
                        }
                    } else {
                        log.info("权限选择器: ESC+{} 序列，忽略", next);
                    }
                } else {
                    log.info("权限选择器: 忽略字节 ch={}", ch);
                }
            }
        } catch (Exception e) {
            log.warn("权限选择器出错: {} - {}", e.getClass().getSimpleName(), e.getMessage(), e);
            clearMenuLines(writer, menuLines);
            return null;
        } finally {
            // 恢复 terminal 原始属性（cooked 模式）
            terminal.setAttributes(savedAttrs);
            log.info("权限选择器: 已恢复 terminal 属性");
        }
    }

    /**
     * 渲染权限选择菜单，返回已打印的行数（用于后续清除）
     */
    private int renderPermMenu(PrintWriter writer, String[] labels, String[] descs, int selected) {
        int lines = 0;
        writer.println();
        lines++;
        writer.println("  请选择权限模式（↑/↓ 选择，Enter 确认，ESC 取消）：");
        lines++;
        writer.println();
        lines++;
        for (int i = 0; i < labels.length; i++) {
            if (i == selected) {
                writer.println("  " + CYAN + "> " + BOLD + labels[i] + RESET
                        + "  " + DIM + descs[i] + RESET);
            } else {
                writer.println("    " + labels[i] + "  " + DIM + descs[i] + RESET);
            }
            lines++;
        }
        writer.println();
        lines++;
        writer.flush();
        return lines;
    }

    /**
     * 将光标上移 n 行并清除到屏幕末尾，用于重绘菜单
     */
    private void clearMenuLines(PrintWriter writer, int n) {
        if (n > 0) {
            writer.print("[" + n + "A[J");
            writer.flush();
        }
    }
}
