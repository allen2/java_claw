package com.claw.tools;

import com.claw.core.api.dto.ToolDefinitionDTO;
import com.claw.core.exception.ClawException;
import com.claw.core.permission.PermissionContext;
import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 工具注册表：Spring 启动时自动收集所有 ClawTool Bean，统一分发工具调用
 */
@Component
public class ToolRegistry {

    private static final Logger log = LoggerFactory.getLogger(ToolRegistry.class);

    private final Map<String, ClawTool> tools;

    public ToolRegistry(List<ClawTool> toolList) {
        this.tools = toolList.stream()
            .collect(Collectors.toMap(ClawTool::getName, t -> t));
        log.info("工具注册表初始化完成，已注册工具: {}", tools.keySet());
    }

    /**
     * 按工具名称分发工具调用
     *
     * @param name  工具名称
     * @param input 工具输入参数
     * @param ctx   权限上下文
     * @return 工具执行结果
     */
    public ToolResultDTO dispatch(String name, JsonNode input, PermissionContext ctx) {
        ClawTool tool = tools.get(name);
        if (tool == null) {
            log.error("未找到工具: {}", name);
            throw new ClawException("TOOL_NOT_FOUND", "未知工具: " + name);
        }
        log.info("执行工具: name={}", name);
        return tool.execute(input, ctx);
    }

    /**
     * 返回所有已注册工具的 Schema 列表（用于 Anthropic API 请求）
     */
    public List<ToolDefinitionDTO> getAllSchemas() {
        return tools.values().stream()
            .map(ClawTool::getSchema)
            .collect(Collectors.toList());
    }
}
