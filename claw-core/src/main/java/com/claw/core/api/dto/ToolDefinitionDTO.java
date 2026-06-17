package com.claw.core.api.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * 工具定义 DTO，用于在 Anthropic API 请求中声明可用工具
 */
public class ToolDefinitionDTO {

    private String name;
    private String description;

    /** JSON Schema 格式的入参定义 */
    @JsonProperty("input_schema")
    private JsonNode inputSchema;

    public ToolDefinitionDTO() {}

    public ToolDefinitionDTO(String name, String description, JsonNode inputSchema) {
        this.name = name;
        this.description = description;
        this.inputSchema = inputSchema;
    }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public JsonNode getInputSchema() { return inputSchema; }
    public void setInputSchema(JsonNode inputSchema) { this.inputSchema = inputSchema; }
}
