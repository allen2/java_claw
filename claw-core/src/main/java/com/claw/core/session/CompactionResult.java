package com.claw.core.session;

/**
 * 会话压缩结果
 * 包含压缩摘要、格式化摘要、压缩后的会话以及移除的消息数
 */
public class CompactionResult {

    /** 原始压缩摘要（XML 格式） */
    private final String summary;

    /** 格式化后的摘要（用于注入系统消息） */
    private final String formattedSummary;

    /** 压缩后的会话（含系统摘要消息 + 保留的最近消息） */
    private final ConversationSession compactedSession;

    /** 被移除的消息数量 */
    private final int removedMessageCount;

    public CompactionResult(String summary, String formattedSummary,
                            ConversationSession compactedSession, int removedMessageCount) {
        this.summary = summary;
        this.formattedSummary = formattedSummary;
        this.compactedSession = compactedSession;
        this.removedMessageCount = removedMessageCount;
    }

    public String getSummary() {
        return summary;
    }

    public String getFormattedSummary() {
        return formattedSummary;
    }

    public ConversationSession getCompactedSession() {
        return compactedSession;
    }

    public int getRemovedMessageCount() {
        return removedMessageCount;
    }
}
