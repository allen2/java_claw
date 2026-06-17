package com.claw.core.session;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 对话会话：持有消息历史和 token 累计统计
 */
public class ConversationSession {

    private final String sessionId;
    private final String model;
    private final List<SessionDO> messages = new ArrayList<>();
    private int totalInputTokens;
    private int totalOutputTokens;

    public ConversationSession(String sessionId, String model) {
        this.sessionId = sessionId;
        this.model = model;
    }

    /**
     * 添加用户消息
     *
     * @param content 消息文本内容
     */
    public void addUserMessage(String content) {
        SessionDO record = new SessionDO();
        record.setType("user_message");
        record.setSessionId(sessionId);
        record.setContent(content);
        record.setTimestamp(java.time.Instant.now().toString());
        messages.add(record);
    }

    /**
     * 添加助手消息并累加 token 统计
     *
     * @param content      消息文本内容
     * @param inputTokens  本轮输入 token 数
     * @param outputTokens 本轮输出 token 数
     */
    public void addAssistantMessage(String content, int inputTokens, int outputTokens) {
        SessionDO record = new SessionDO();
        record.setType("assistant_message");
        record.setSessionId(sessionId);
        record.setContent(content);
        record.setInputTokens(inputTokens);
        record.setOutputTokens(outputTokens);
        record.setTimestamp(java.time.Instant.now().toString());
        messages.add(record);
        this.totalInputTokens += inputTokens;
        this.totalOutputTokens += outputTokens;
    }

    public String getSessionId() { return sessionId; }
    public String getModel() { return model; }
    public List<SessionDO> getMessages() { return Collections.unmodifiableList(messages); }
    public int getTotalInputTokens() { return totalInputTokens; }
    public int getTotalOutputTokens() { return totalOutputTokens; }

    /** 从持久化记录重建会话（resume 用） */
    public void addRecord(SessionDO record) {
        messages.add(record);
        if ("assistant_message".equals(record.getType())) {
            this.totalInputTokens += record.getInputTokens();
            this.totalOutputTokens += record.getOutputTokens();
        }
    }
}
