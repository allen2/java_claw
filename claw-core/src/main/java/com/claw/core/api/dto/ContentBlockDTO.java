package com.claw.core.api.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * 消息内容块 DTO，对应 Anthropic API 的 content block 结构
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class ContentBlockDTO {

    /** 类型：text / tool_use / tool_result */
    private String type;

    /** 文本内容（type=text 时有值） */
    private String text;

    /** 工具调用 ID（type=tool_use 时有值） */
    private String id;

    /** 工具名称（type=tool_use 时有值） */
    private String name;

    /** 工具输入参数（type=tool_use 时有值） */
    private JsonNode input;

    /** 关联的工具调用 ID（type=tool_result 时有值） */
    @JsonProperty("tool_use_id")
    private String toolUseId;

    /** 工具结果内容（type=tool_result 时有值） */
    private String content;

    public String getType() { return type; }
    public void setType(String type) { this.type = type; }
    public String getText() { return text; }
    public void setText(String text) { this.text = text; }
    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public JsonNode getInput() { return input; }
    public void setInput(JsonNode input) { this.input = input; }
    public String getToolUseId() { return toolUseId; }
    public void setToolUseId(String toolUseId) { this.toolUseId = toolUseId; }
    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }
}
