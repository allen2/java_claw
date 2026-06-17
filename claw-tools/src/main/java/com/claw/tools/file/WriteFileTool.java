package com.claw.tools.file;

import com.claw.core.api.dto.ToolDefinitionDTO;
import com.claw.core.permission.PermissionContext;
import com.claw.core.permission.PermissionEnforcer;
import com.claw.core.permission.PermissionMode;
import com.claw.tools.ClawTool;
import com.claw.tools.ToolResultDTO;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;

/**
 * 文件写入工具：向工作空间内的文件写入内容
 * 安全限制：最大 10MB，禁止 workspace 外路径（由 PermissionEnforcer 控制）
 */
@Component
public class WriteFileTool implements ClawTool {

    private static final Logger log = LoggerFactory.getLogger(WriteFileTool.class);
    private static final long MAX_WRITE_SIZE = 10 * 1024 * 1024L; // 10MB

    private final PermissionEnforcer enforcer;
    private final String workspaceRoot;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public WriteFileTool(PermissionEnforcer enforcer, String workspaceRoot) {
        this.enforcer = enforcer;
        this.workspaceRoot = workspaceRoot;
    }

    @Override
    public String getName() {
        return "write_file";
    }

    @Override
    public ToolDefinitionDTO getSchema() {
        try {
            JsonNode schema = objectMapper.readTree(
                "{\"type\":\"object\",\"properties\":{" +
                "\"path\":{\"type\":\"string\",\"description\":\"目标文件路径\"}," +
                "\"content\":{\"type\":\"string\",\"description\":\"写入内容\"}}" +
                ",\"required\":[\"path\",\"content\"]}");
            return new ToolDefinitionDTO("write_file", "向工作空间内的文件写入文本内容", schema);
        } catch (Exception e) {
            throw new RuntimeException("Schema 解析失败", e);
        }
    }

    @Override
    public ToolResultDTO execute(JsonNode input, PermissionContext ctx) {
        String pathStr = input.path("path").asText();
        String content = input.path("content").asText();
        log.debug("执行 write_file: path={}, contentLength={}", pathStr, content.length());

        // 权限检查（READ_ONLY 模式下拒绝，WORKSPACE_WRITE 检查路径边界）
        Path resolvedPath;
        try {
            Path rawPath = Paths.get(pathStr).toAbsolutePath().normalize();
            Path workspaceRootPath = Paths.get(workspaceRoot).toAbsolutePath();
            // 先用 normalize 路径做边界检查，文件可以不存在
            enforcer.checkFileWrite(ctx, rawPath.toString());
            if (!rawPath.startsWith(workspaceRootPath) && ctx.getMode() != PermissionMode.FULL_ACCESS) {
                return ToolResultDTO.fail("路径超出工作空间范围: " + pathStr);
            }
            resolvedPath = rawPath;
        } catch (com.claw.core.exception.PermissionDeniedException e) {
            return ToolResultDTO.fail(e.getMessage());
        }

        // 内容大小检查
        byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_WRITE_SIZE) {
            return ToolResultDTO.fail("写入内容超过 10MB 限制");
        }

        try {
            // 创建父目录（如不存在）
            if (resolvedPath.getParent() != null) {
                Files.createDirectories(resolvedPath.getParent());
            }
            Files.write(resolvedPath, bytes, StandardOpenOption.CREATE,
                StandardOpenOption.TRUNCATE_EXISTING);
            log.info("write_file 成功: path={}, size={}", resolvedPath, bytes.length);
            return ToolResultDTO.ok("成功写入 " + bytes.length + " 字节到 " + pathStr);
        } catch (IOException e) {
            return ToolResultDTO.fail("写入文件失败: " + e.getMessage());
        }
    }
}
