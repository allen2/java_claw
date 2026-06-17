package com.claw.core.session;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.LinkedHashSet;

/**
 * 会话压缩器：当会话 token 超过阈值时，将历史消息压缩为摘要，
 * 保留最近若干条消息不压缩，避免上下文窗口溢出。
 *
 * <p>移植自 Rust claw-code 的 compact.rs，核心逻辑保持一致：
 * <ul>
 *   <li>估算消息 token 数（content.length / 4 + 1）</li>
 *   <li>检查是否需要压缩（超过阈值 AND 可压缩消息数 &gt; 保留数）</li>
 *   <li>边界保护：不在 tool_call / tool_result 配对之间切割</li>
 *   <li>生成结构化摘要，插入系统消息头部</li>
 *   <li>支持重复压缩时合并已有摘要</li>
 * </ul>
 */
public class SessionCompactor {

    private static final Logger log = LoggerFactory.getLogger(SessionCompactor.class);

    // -----------------------------------------------------------------------
    // 系统消息常量（与 Rust compact.rs 保持一致）
    // -----------------------------------------------------------------------

    static final String COMPACT_CONTINUATION_PREAMBLE =
            "This session is being continued from a previous conversation that ran out of context. "
                    + "The conversation is summarized below.";

    static final String COMPACT_RECENT_MESSAGES_NOTE =
            "Recent messages are preserved verbatim.";

    static final String COMPACT_DIRECT_RESUME_INSTRUCTION =
            "Continue the conversation from where it left off without asking the user any further "
                    + "questions. Resume directly — do not acknowledge the summary, do not recap what "
                    + "was happening, do not preface with \"I'll continue\" or similar. "
                    + "Pick up the last task as if the break never happened.";

    // -----------------------------------------------------------------------
    // 消息类型常量
    // -----------------------------------------------------------------------

    private static final String TYPE_USER = "user_message";
    private static final String TYPE_ASSISTANT = "assistant_message";
    private static final String TYPE_SYSTEM = "system";

    // -----------------------------------------------------------------------
    // 工具调用检测关键字
    // -----------------------------------------------------------------------

    /** assistant 消息中包含 tool_use 的标志（JSON content block） */
    private static final String TOOL_USE_MARKER = "\"type\":\"tool_use\"";

    /** user 消息中包含 tool_result 的标志 */
    private static final String TOOL_RESULT_MARKER = "\"type\":\"tool_result\"";

    private final CompactionConfig config;

    public SessionCompactor() {
        this.config = new CompactionConfig();
    }

    public SessionCompactor(CompactionConfig config) {
        this.config = config;
    }

    // -----------------------------------------------------------------------
    // 公共 API
    // -----------------------------------------------------------------------

    /**
     * 检查会话是否需要压缩。
     *
     * @param session 当前会话
     * @return true 表示需要压缩
     */
    public boolean shouldCompact(ConversationSession session) {
        List<SessionDO> messages = session.getMessages();

        // 排除已有摘要的系统消息，统计可压缩消息
        List<SessionDO> compactable = getCompactableMessages(messages);

        if (compactable.size() <= config.getPreserveRecentMessages()) {
            log.debug("会话消息数 {} 未超过保留阈值 {}, 跳过压缩",
                    compactable.size(), config.getPreserveRecentMessages());
            return false;
        }

        long estimatedTokens = estimateTokens(compactable);
        boolean needsCompact = estimatedTokens >= config.getMaxEstimatedTokens();

        log.debug("会话估算 token={}, 阈值={}, 需要压缩={}",
                estimatedTokens, config.getMaxEstimatedTokens(), needsCompact);
        return needsCompact;
    }

    /**
     * 执行会话压缩。
     *
     * @param session 当前会话
     * @return 压缩结果
     */
    public CompactionResult compact(ConversationSession session) {
        List<SessionDO> messages = session.getMessages();
        log.info("开始压缩会话 sessionId={}, 消息总数={}", session.getSessionId(), messages.size());

        // 分离已有系统摘要 vs 普通消息
        String existingSummary = extractExistingSummary(messages);
        List<SessionDO> compactable = getCompactableMessages(messages);

        int preserve = config.getPreserveRecentMessages();
        int cutIndex = compactable.size() - preserve;

        // 边界保护：不在 tool_call / tool_result 配对之间切割
        cutIndex = findSafeCutIndex(compactable, cutIndex);

        List<SessionDO> toSummarize = compactable.subList(0, cutIndex);
        List<SessionDO> toPreserve = compactable.subList(cutIndex, compactable.size());

        log.info("压缩范围: 摘要 {} 条，保留 {} 条", toSummarize.size(), toPreserve.size());

        // 生成摘要
        String rawSummary = buildSummary(toSummarize, existingSummary);
        String formattedSummary = formatSummary(rawSummary);
        String systemMessage = buildSystemMessage(formattedSummary, !toPreserve.isEmpty());

        // 构建压缩后的会话
        ConversationSession compacted = new ConversationSession(
                session.getSessionId(), session.getModel());

        // 插入系统摘要作为第一条记录
        SessionDO systemRecord = new SessionDO();
        systemRecord.setType(TYPE_SYSTEM);
        systemRecord.setSessionId(session.getSessionId());
        systemRecord.setContent(systemMessage);
        systemRecord.setTimestamp(java.time.Instant.now().toString());
        compacted.addRecord(systemRecord);

        // 追加保留的最近消息
        for (SessionDO msg : toPreserve) {
            compacted.addRecord(msg);
        }

        int removed = toSummarize.size();
        log.info("会话压缩完成: 移除 {} 条，保留 {} 条消息", removed, toPreserve.size());

        return new CompactionResult(rawSummary, formattedSummary, compacted, removed);
    }

    // -----------------------------------------------------------------------
    // Token 估算
    // -----------------------------------------------------------------------

    /**
     * 估算消息列表的总 token 数。
     * 使用简单启发式：chars / 4 + 1。
     *
     * @param messages 消息列表
     * @return 估算 token 数
     */
    public long estimateTokens(List<SessionDO> messages) {
        long total = 0;
        for (SessionDO msg : messages) {
            String content = msg.getContent();
            if (content != null && !content.isEmpty()) {
                total += (long) (content.length() / 4) + 1;
            } else {
                total += 1;
            }
        }
        return total;
    }

    // -----------------------------------------------------------------------
    // 内部辅助方法
    // -----------------------------------------------------------------------

    /**
     * 获取可压缩的普通消息（排除系统/摘要消息）。
     */
    private List<SessionDO> getCompactableMessages(List<SessionDO> messages) {
        List<SessionDO> result = new ArrayList<>();
        for (SessionDO msg : messages) {
            if (!TYPE_SYSTEM.equals(msg.getType()) && !"session_start".equals(msg.getType())) {
                result.add(msg);
            }
        }
        return result;
    }

    /**
     * 提取已有系统摘要内容（用于重复压缩时合并）。
     */
    private String extractExistingSummary(List<SessionDO> messages) {
        for (SessionDO msg : messages) {
            if (TYPE_SYSTEM.equals(msg.getType()) && msg.getContent() != null
                    && msg.getContent().contains(COMPACT_CONTINUATION_PREAMBLE)) {
                return msg.getContent();
            }
        }
        return null;
    }

    /**
     * 查找安全的切割索引：不在 tool_call / tool_result 配对之间切割。
     *
     * <p>规则：如果目标切割位置落在 user_message（包含 tool_result）之前，
     * 且该 user_message 的上一条是 assistant_message（包含 tool_use），
     * 则向前移动切割点，直到找到安全边界。
     *
     * @param messages    可压缩消息列表
     * @param targetIndex 目标切割索引
     * @return 调整后的安全切割索引
     */
    int findSafeCutIndex(List<SessionDO> messages, int targetIndex) {
        if (targetIndex <= 0) {
            return 0;
        }
        if (targetIndex >= messages.size()) {
            return messages.size();
        }

        // 向前搜索安全边界：确保切割点不在 tool_use/tool_result 配对中间
        int idx = targetIndex;
        while (idx > 0) {
            SessionDO cutMsg = messages.get(idx);

            // 如果切割处是 user_message 且包含 tool_result，检查前一条是否含 tool_use
            if (TYPE_USER.equals(cutMsg.getType()) && isToolResultMessage(cutMsg)) {
                SessionDO prevMsg = messages.get(idx - 1);
                if (TYPE_ASSISTANT.equals(prevMsg.getType()) && isToolUseMessage(prevMsg)) {
                    // 不安全：tool_use 在保留区，tool_result 也需要保留
                    log.debug("边界保护：索引 {} 在 tool 配对中，向前移动", idx);
                    idx--;
                    continue;
                }
            }
            break;
        }

        return idx;
    }

    /**
     * 判断 assistant 消息是否包含 tool_use 调用。
     */
    private boolean isToolUseMessage(SessionDO msg) {
        String content = msg.getContent();
        return content != null && content.contains(TOOL_USE_MARKER);
    }

    /**
     * 判断 user 消息是否包含 tool_result 结果。
     */
    private boolean isToolResultMessage(SessionDO msg) {
        String content = msg.getContent();
        return content != null && content.contains(TOOL_RESULT_MARKER);
    }

    /**
     * 构建结构化摘要文本（XML &lt;summary&gt; 格式）。
     * 当存在已有摘要时，执行合并逻辑。
     *
     * @param messages        需要压缩的消息列表
     * @param existingSummary 已有系统摘要（可为 null）
     * @return 原始摘要字符串
     */
    String buildSummary(List<SessionDO> messages, String existingSummary) {
        // 统计信息
        int userCount = 0;
        int assistantCount = 0;
        Set<String> toolsMentioned = new LinkedHashSet<>();
        List<String> recentUserRequests = new ArrayList<>();
        List<String> keyTimeline = new ArrayList<>();

        for (SessionDO msg : messages) {
            if (TYPE_USER.equals(msg.getType())) {
                userCount++;
                String content = msg.getContent();
                if (content != null && !content.isEmpty() && !isToolResultMessage(msg)) {
                    // 保留最近 3 条用户请求的摘要
                    if (recentUserRequests.size() < 3) {
                        recentUserRequests.add(truncate(content, 200));
                    }
                }
            } else if (TYPE_ASSISTANT.equals(msg.getType())) {
                assistantCount++;
                String content = msg.getContent();
                if (content != null) {
                    // 提取工具名称
                    extractToolNames(content, toolsMentioned);
                }
            }
        }

        // 关键时间线：取前 5 条消息内容摘录
        int timelineLimit = Math.min(5, messages.size());
        for (int i = 0; i < timelineLimit; i++) {
            SessionDO msg = messages.get(i);
            String role = TYPE_USER.equals(msg.getType()) ? "User" : "Assistant";
            String snippet = msg.getContent() != null ? truncate(msg.getContent(), 100) : "(empty)";
            keyTimeline.add(role + ": " + snippet);
        }

        StringBuilder sb = new StringBuilder();
        sb.append("<summary>\n");

        // 范围统计
        sb.append("Scope: ").append(messages.size()).append(" messages compacted (")
                .append(userCount).append(" user, ")
                .append(assistantCount).append(" assistant).\n\n");

        // 工具列表
        if (!toolsMentioned.isEmpty()) {
            sb.append("Tools used: ").append(String.join(", ", toolsMentioned)).append(".\n\n");
        }

        // 最近用户请求
        if (!recentUserRequests.isEmpty()) {
            sb.append("Recent user requests:\n");
            for (String req : recentUserRequests) {
                sb.append("- ").append(req).append("\n");
            }
            sb.append("\n");
        }

        // 关键时间线
        if (!keyTimeline.isEmpty()) {
            sb.append("Key timeline:\n");
            for (String entry : keyTimeline) {
                sb.append("- ").append(entry).append("\n");
            }
            sb.append("\n");
        }

        sb.append("</summary>");

        String newSummary = sb.toString();

        // 合并已有摘要
        if (existingSummary != null && !existingSummary.isEmpty()) {
            return mergeCompactSummaries(existingSummary, newSummary);
        }
        return newSummary;
    }

    /**
     * 合并已有摘要和新摘要（重复压缩场景）。
     * 将旧摘要的内容作为"先前上下文高亮"，新摘要作为"新近压缩上下文"。
     *
     * @param existingSummary 已有系统消息内容
     * @param newSummary      新生成的 &lt;summary&gt; 块
     * @return 合并后的摘要
     */
    String mergeCompactSummaries(String existingSummary, String newSummary) {
        // 提取已有摘要中的 <summary> 内容
        String previousContent = extractSummaryContent(existingSummary);

        StringBuilder merged = new StringBuilder();
        merged.append("<summary>\n");

        if (previousContent != null && !previousContent.trim().isEmpty()) {
            merged.append("Previously compacted context highlights:\n");
            merged.append(previousContent.trim()).append("\n\n");
        }

        merged.append("Newly compacted context:\n");
        // 提取新摘要的内容（去掉外层 <summary> 标签）
        String newContent = extractSummaryContent(newSummary);
        if (newContent != null) {
            merged.append(newContent.trim());
        }
        merged.append("\n</summary>");

        return merged.toString();
    }

    /**
     * 提取 &lt;summary&gt;...&lt;/summary&gt; 之间的内容。
     */
    private String extractSummaryContent(String text) {
        int start = text.indexOf("<summary>");
        int end = text.indexOf("</summary>");
        if (start >= 0 && end > start) {
            return text.substring(start + "<summary>".length(), end);
        }
        return text;
    }

    /**
     * 格式化摘要：去除 &lt;analysis&gt; 标签，将 &lt;summary&gt; 重新格式化为 "Summary:\n{content}"，
     * 合并多余空行。
     *
     * @param rawSummary 原始摘要文本
     * @return 格式化后的摘要
     */
    String formatSummary(String rawSummary) {
        // 去除 <analysis>...</analysis> 块（如有）
        String text = rawSummary.replaceAll("(?s)<analysis>.*?</analysis>", "").trim();

        // 将 <summary>...</summary> 转换为 "Summary:\n{content}"
        int summaryStart = text.indexOf("<summary>");
        int summaryEnd = text.indexOf("</summary>");
        if (summaryStart >= 0 && summaryEnd > summaryStart) {
            String content = text.substring(summaryStart + "<summary>".length(), summaryEnd).trim();
            text = "Summary:\n" + content;
        }

        // 合并连续空行（3 个以上换行 → 两个换行）
        text = text.replaceAll("(\r?\n){3,}", "\n\n");

        return text.trim();
    }

    /**
     * 构建完整的系统消息内容（前言 + 摘要 + 可选注解 + 恢复指令）。
     *
     * @param formattedSummary 格式化后的摘要
     * @param hasRecentMessages 是否有保留的最近消息
     * @return 系统消息完整内容
     */
    private String buildSystemMessage(String formattedSummary, boolean hasRecentMessages) {
        StringBuilder sb = new StringBuilder();
        sb.append(COMPACT_CONTINUATION_PREAMBLE).append("\n\n");
        sb.append(formattedSummary).append("\n\n");
        if (hasRecentMessages) {
            sb.append(COMPACT_RECENT_MESSAGES_NOTE).append("\n\n");
        }
        sb.append(COMPACT_DIRECT_RESUME_INSTRUCTION);
        return sb.toString();
    }

    /**
     * 从 assistant 消息内容中提取工具名称。
     * 识别 JSON content block 中的 tool_use name 字段。
     */
    private void extractToolNames(String content, Set<String> toolsMentioned) {
        // 简单启发式：查找 "name":"xxx" 紧随 tool_use
        int pos = 0;
        while ((pos = content.indexOf(TOOL_USE_MARKER, pos)) >= 0) {
            // 在后续文本中寻找 "name":"xxx"
            int nameStart = content.indexOf("\"name\":\"", pos);
            if (nameStart >= 0 && nameStart < pos + 200) {
                int valStart = nameStart + 8;
                int valEnd = content.indexOf("\"", valStart);
                if (valEnd > valStart) {
                    toolsMentioned.add(content.substring(valStart, valEnd));
                }
            }
            pos += TOOL_USE_MARKER.length();
        }
    }

    /**
     * 截断字符串至指定长度，超出部分用 "..." 替代。
     */
    private String truncate(String text, int maxLen) {
        if (text == null) {
            return "";
        }
        // 将换行符替换为空格，保持摘要可读
        String oneLine = text.replace('\n', ' ').replace('\r', ' ');
        if (oneLine.length() <= maxLen) {
            return oneLine;
        }
        return oneLine.substring(0, maxLen - 3) + "...";
    }
}
