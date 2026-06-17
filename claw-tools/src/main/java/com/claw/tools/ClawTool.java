package com.claw.tools;

import com.claw.core.api.dto.ToolDefinitionDTO;
import com.claw.core.permission.PermissionContext;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * 所有 Claw 工具必须实现此接口
 * 工具实现类使用 @Component 注解，由 ToolRegistry 自动收集
 */
public interface ClawTool {

    /**
     * 返回工具名称（与 Anthropic API 工具名称一致）
     */
    String getName();

    /**
     * 返回工具的 JSON Schema 定义（用于 Anthropic API 请求中的 tools 字段）
     */
    ToolDefinitionDTO getSchema();

    /**
     * 执行工具逻辑
     *
     * @param input 工具输入参数（JSON 对象）
     * @param ctx   当前权限上下文
     * @return 执行结果
     */
    ToolResultDTO execute(JsonNode input, PermissionContext ctx);
}
