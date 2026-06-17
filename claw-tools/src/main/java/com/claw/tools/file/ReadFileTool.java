package com.claw.tools.file;

import com.claw.core.api.dto.ToolDefinitionDTO;
import com.claw.core.permission.PermissionContext;
import com.claw.core.permission.PermissionEnforcer;
import com.claw.tools.ClawTool;
import com.claw.tools.ToolResultDTO;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import java.io.IOException;
import java.nio.file.*;

/**
 * 文件读取工具：读取工作空间内的文本文件
 * 安全限制：最大 10MB，禁止二进制文件，禁止 workspace 外路径
 */
@Component
public class ReadFileTool implements ClawTool {

    private static final Logger log = LoggerFactory.getLogger(ReadFileTool.class);
    private static final long MAX_FILE_SIZE = 10 * 1024 * 1024L; // 10MB
    private static final int BINARY_CHECK_BYTES = 8192; // 前 8KB 检测二进制

    private final PermissionEnforcer enforcer;
    private final String workspaceRoot;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public ReadFileTool(PermissionEnforcer enforcer, String workspaceRoot) {
        this.enforcer = enforcer;
        this.workspaceRoot = workspaceRoot;
    }

    @Override
    public String getName() {
        return "read_file";
    }

    @Override
    public ToolDefinitionDTO getSchema() {
        try {
            JsonNode schema = objectMapper.readTree(
                "{\"type\":\"object\",\"properties\":{" +
                "\"path\":{\"type\":\"string\",\"description\":\"要读取的文件路径\"}}" +
                ",\"required\":[\"path\"]}");
            return new ToolDefinitionDTO("read_file", "读取工作空间内的文本文件", schema);
        } catch (Exception e) {
            throw new RuntimeException("Schema 解析失败", e);
        }
    }

    @Override
    public ToolResultDTO execute(JsonNode input, PermissionContext ctx) {
        String pathStr = input.path("path").asText();
        log.debug("执行 read_file: path={}", pathStr);

        // 权限检查（所有模式均允许读取）
        enforcer.checkFileRead(ctx, pathStr);

        Path path;
        try {
            path = Paths.get(pathStr).toRealPath();
        } catch (IOException e) {
            return ToolResultDTO.fail("文件不存在或路径无效: " + pathStr);
        }

        // 工作空间边界检查：防止 ../ 逃逸和符号链接攻击
        Path workspaceRootPath = Paths.get(workspaceRoot).toAbsolutePath();
        if (!path.startsWith(workspaceRootPath)) {
            log.warn("read_file 路径越界: path={}, workspaceRoot={}", path, workspaceRoot);
            return ToolResultDTO.fail("路径超出工作空间范围: " + pathStr);
        }

        // 文件大小检查
        try {
            long fileSize = Files.size(path);
            if (fileSize > MAX_FILE_SIZE) {
                return ToolResultDTO.fail("文件超过 10MB 限制，大小: " + fileSize + " bytes");
            }
        } catch (IOException e) {
            return ToolResultDTO.fail("无法获取文件大小: " + e.getMessage());
        }

        // 读取文件内容
        byte[] bytes;
        try {
            bytes = Files.readAllBytes(path);
        } catch (IOException e) {
            return ToolResultDTO.fail("读取文件失败: " + e.getMessage());
        }

        // 二进制文件检测：扫描前 8KB 是否含 NUL 字节
        int checkLen = (int) Math.min(bytes.length, BINARY_CHECK_BYTES);
        for (int i = 0; i < checkLen; i++) {
            if (bytes[i] == 0) {
                return ToolResultDTO.fail("不支持读取二进制文件: " + pathStr);
            }
        }

        String content = new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
        log.info("read_file 成功: path={}, size={}", path, bytes.length);
        return ToolResultDTO.ok(content);
    }
}
