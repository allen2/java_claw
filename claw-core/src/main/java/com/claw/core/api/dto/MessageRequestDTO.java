package com.claw.core.api.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

/**
 * Anthropic /v1/messages API 请求体 DTO
 */
public class MessageRequestDTO {

    private String model;

    @JsonProperty("max_tokens")
    private int maxTokens;

    private List<MessageDTO> messages;
    private List<ToolDefinitionDTO> tools;
    private boolean stream;

    public MessageRequestDTO() {}

    public String getModel() { return model; }
    public void setModel(String model) { this.model = model; }
    public int getMaxTokens() { return maxTokens; }
    public void setMaxTokens(int maxTokens) { this.maxTokens = maxTokens; }
    public List<MessageDTO> getMessages() { return messages; }
    public void setMessages(List<MessageDTO> messages) { this.messages = messages; }
    public List<ToolDefinitionDTO> getTools() { return tools; }
    public void setTools(List<ToolDefinitionDTO> tools) { this.tools = tools; }
    public boolean isStream() { return stream; }
    public void setStream(boolean stream) { this.stream = stream; }
}
