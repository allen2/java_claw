package com.claw.core.api.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.List;

/**
 * 对话消息 DTO，对应 Anthropic messages 数组中的单条消息
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class MessageDTO {

    /** 角色：user / assistant */
    private String role;

    /** 内容块列表（复杂消息用列表，简单文本可用 String） */
    private List<ContentBlockDTO> content;

    public MessageDTO() {}

    public MessageDTO(String role, List<ContentBlockDTO> content) {
        this.role = role;
        this.content = content;
    }

    public String getRole() { return role; }
    public void setRole(String role) { this.role = role; }
    public List<ContentBlockDTO> getContent() { return content; }
    public void setContent(List<ContentBlockDTO> content) { this.content = content; }
}
