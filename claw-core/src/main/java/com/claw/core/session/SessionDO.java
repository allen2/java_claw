package com.claw.core.session;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * 会话持久化 DO：对应 JSONL 文件中的单行记录
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class SessionDO {

    /** 记录类型：session_start / user_message / assistant_message */
    private String type;

    /** 会话 ID */
    private String sessionId;

    /** 使用的模型 */
    private String model;

    /** 消息内容 */
    private String content;

    /** 输入 token 数（assistant_message 时有值） */
    private int inputTokens;

    /** 输出 token 数（assistant_message 时有值） */
    private int outputTokens;

    /** 记录时间戳（ISO-8601） */
    private String timestamp;

    public String getType() { return type; }
    public void setType(String type) { this.type = type; }
    public String getSessionId() { return sessionId; }
    public void setSessionId(String sessionId) { this.sessionId = sessionId; }
    public String getModel() { return model; }
    public void setModel(String model) { this.model = model; }
    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }
    public int getInputTokens() { return inputTokens; }
    public void setInputTokens(int inputTokens) { this.inputTokens = inputTokens; }
    public int getOutputTokens() { return outputTokens; }
    public void setOutputTokens(int outputTokens) { this.outputTokens = outputTokens; }
    public String getTimestamp() { return timestamp; }
    public void setTimestamp(String timestamp) { this.timestamp = timestamp; }
}
