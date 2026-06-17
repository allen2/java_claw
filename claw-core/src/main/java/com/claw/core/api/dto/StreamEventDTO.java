package com.claw.core.api.dto;

/**
 * SSE 流式事件 DTO：承载从 Anthropic API 解析出的单个事件
 * 字段按需填充，未用字段保持 null
 */
public class StreamEventDTO {

    /** 事件类型：content_block_start / content_block_delta / message_delta 等 */
    private String type;

    /** delta 类型：text_delta / input_json_delta */
    private String deltaType;

    /** content_block 类型：text / tool_use */
    private String contentBlockType;

    /** 文本内容（text_delta 时有值） */
    private String text;

    /** 工具名称（tool_use 时有值） */
    private String toolName;

    /** 工具调用 ID（tool_use 时有值） */
    private String toolId;

    /** 输入 JSON 片段（input_json_delta 时有值，需拼接） */
    private String partialJson;

    /** 输出 token 数（message_delta 时有值） */
    private int outputTokens;

    /** 停止原因（message_delta 时有值） */
    private String stopReason;

    public String getType() { return type; }
    public void setType(String type) { this.type = type; }

    public String getDeltaType() { return deltaType; }
    public void setDeltaType(String deltaType) { this.deltaType = deltaType; }

    public String getContentBlockType() { return contentBlockType; }
    public void setContentBlockType(String contentBlockType) {
        this.contentBlockType = contentBlockType;
    }

    public String getText() { return text; }
    public void setText(String text) { this.text = text; }

    public String getToolName() { return toolName; }
    public void setToolName(String toolName) { this.toolName = toolName; }

    public String getToolId() { return toolId; }
    public void setToolId(String toolId) { this.toolId = toolId; }

    public String getPartialJson() { return partialJson; }
    public void setPartialJson(String partialJson) { this.partialJson = partialJson; }

    public int getOutputTokens() { return outputTokens; }
    public void setOutputTokens(int outputTokens) { this.outputTokens = outputTokens; }

    public String getStopReason() { return stopReason; }
    public void setStopReason(String stopReason) { this.stopReason = stopReason; }
}
