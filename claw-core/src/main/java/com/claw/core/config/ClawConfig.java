package com.claw.core.config;

import com.claw.core.permission.PermissionMode;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Claw 配置对象，对应 .claw.json 文件结构
 * 三层配置（user → project → local）合并后的最终配置
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class ClawConfig {

    /** LLM 模型标识，默认 claude-opus-4-7 */
    private String model = "claude-opus-4-7";

    /** 权限模式，默认只读 */
    @JsonProperty("permissionMode")
    private PermissionMode permissionMode = PermissionMode.READ_ONLY;

    /** Anthropic API Key */
    private String apiKey;

    /** API 基础 URL，支持代理，默认 Anthropic 官方 */
    private String baseUrl = "https://api.anthropic.com";

    /** 单次对话最大 token 数 */
    private int maxTokens = 8096;

    /** 工作空间根目录 */
    private String workspaceRoot = System.getProperty("user.dir");

    public String getModel() { return model; }
    public void setModel(String model) { this.model = model; }

    public PermissionMode getPermissionMode() { return permissionMode; }
    public void setPermissionMode(PermissionMode permissionMode) {
        this.permissionMode = permissionMode;
    }

    public String getApiKey() { return apiKey; }
    public void setApiKey(String apiKey) { this.apiKey = apiKey; }

    public String getBaseUrl() { return baseUrl; }
    public void setBaseUrl(String baseUrl) { this.baseUrl = baseUrl; }

    public int getMaxTokens() { return maxTokens; }
    public void setMaxTokens(int maxTokens) { this.maxTokens = maxTokens; }

    public String getWorkspaceRoot() { return workspaceRoot; }
    public void setWorkspaceRoot(String workspaceRoot) { this.workspaceRoot = workspaceRoot; }
}
