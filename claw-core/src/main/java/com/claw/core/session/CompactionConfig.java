package com.claw.core.session;

/**
 * 会话压缩配置
 * 控制触发压缩的阈值以及保留的最近消息数
 */
public class CompactionConfig {

    /** 默认：保留最近 4 条消息不压缩 */
    public static final int DEFAULT_PRESERVE_RECENT = 4;

    /** 默认：超过 10000 个估算 token 时触发压缩 */
    public static final long DEFAULT_MAX_TOKENS = 10_000L;

    /** 保留末尾消息数（不纳入压缩范围） */
    private int preserveRecentMessages;

    /** 触发压缩的估算 token 上限 */
    private long maxEstimatedTokens;

    public CompactionConfig() {
        this.preserveRecentMessages = DEFAULT_PRESERVE_RECENT;
        this.maxEstimatedTokens = DEFAULT_MAX_TOKENS;
    }

    public CompactionConfig(int preserveRecentMessages, long maxEstimatedTokens) {
        this.preserveRecentMessages = preserveRecentMessages;
        this.maxEstimatedTokens = maxEstimatedTokens;
    }

    public int getPreserveRecentMessages() {
        return preserveRecentMessages;
    }

    public void setPreserveRecentMessages(int preserveRecentMessages) {
        this.preserveRecentMessages = preserveRecentMessages;
    }

    public long getMaxEstimatedTokens() {
        return maxEstimatedTokens;
    }

    public void setMaxEstimatedTokens(long maxEstimatedTokens) {
        this.maxEstimatedTokens = maxEstimatedTokens;
    }
}
