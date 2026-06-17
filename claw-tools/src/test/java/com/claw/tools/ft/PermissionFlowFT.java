package com.claw.tools.ft;

import com.claw.core.permission.PermissionContext;
import com.claw.core.permission.PermissionMode;
import com.claw.tools.ToolResultDTO;
import com.claw.tools.bash.BashTool;
import com.claw.tools.bash.BashValidator;
import com.claw.tools.file.ReadFileTool;
import com.claw.core.permission.PermissionEnforcer;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/**
 * FT: 权限模式执行流程测试
 * 验证 READ_ONLY / WORKSPACE_WRITE / FULL_ACCESS 在工具层面的行为差异
 */
class PermissionFlowFT {

    private final PermissionEnforcer enforcer = new PermissionEnforcer();
    private final BashValidator validator = new BashValidator();
    private final ObjectMapper om = new ObjectMapper();

    @TempDir
    Path workspaceDir;

    // -------------------------------------------------------------------------
    // BashTool 权限验证
    // -------------------------------------------------------------------------

    /**
     * FT-PERM-01: READ_ONLY 模式下 BashTool 返回权限拒绝
     */
    @Test
    void readOnlyBlocksBashTool() {
        BashTool bash = new BashTool(enforcer, validator);
        PermissionContext ctx = new PermissionContext(
                PermissionMode.READ_ONLY, workspaceDir.toString());

        ObjectNode input = om.createObjectNode();
        input.put("command", "echo hello");

        ToolResultDTO result = bash.execute(input, ctx);

        assertFalse(result.isSuccess(), "READ_ONLY 模式下 bash 应被拒绝");
        assertNotNull(result.getError());
        assertTrue(result.getError().contains("READ_ONLY") || result.getError().contains("bash")
                || result.getError().contains("权限") || result.getError().contains("不允许"),
                "错误信息应提及 READ_ONLY 或权限限制: " + result.getError());
    }

    /**
     * FT-PERM-02: FULL_ACCESS 模式下 BashTool 可以执行
     */
    @Test
    void fullAccessAllowsBashTool() {
        BashTool bash = new BashTool(enforcer, validator);
        PermissionContext ctx = new PermissionContext(
                PermissionMode.FULL_ACCESS, workspaceDir.toString());

        ObjectNode input = om.createObjectNode();
        // 跨平台：echo 在 Windows cmd 和 Unix bash 都可用
        input.put("command", "echo hello");

        ToolResultDTO result = bash.execute(input, ctx);

        assertTrue(result.isSuccess(), "FULL_ACCESS 模式下 bash 应成功: " + result.getError());
        assertTrue(result.getOutput().contains("hello"),
                "输出应包含 'hello': " + result.getOutput());
    }

    // -------------------------------------------------------------------------
    // ReadFileTool 路径边界验证
    // -------------------------------------------------------------------------

    /**
     * FT-PERM-03: ReadFileTool 读取工作区内文件应成功
     */
    @Test
    void readFileWithinWorkspaceSucceeds() throws IOException {
        Path file = workspaceDir.resolve("test.txt");
        Files.write(file, "内容ABC".getBytes(StandardCharsets.UTF_8));

        ReadFileTool readTool = new ReadFileTool(enforcer, workspaceDir.toString());
        PermissionContext ctx = new PermissionContext(
                PermissionMode.READ_ONLY, workspaceDir.toString());

        ObjectNode input = om.createObjectNode();
        input.put("path", file.toString());

        ToolResultDTO result = readTool.execute(input, ctx);

        assertTrue(result.isSuccess(), "工作区内文件应可读: " + result.getError());
        assertTrue(result.getOutput().contains("内容ABC"),
                "输出应包含文件内容: " + result.getOutput());
    }

    /**
     * FT-PERM-04: ReadFileTool 路径穿越（../..）应被拒绝
     */
    @Test
    void readFileOutsideWorkspaceBlocked() {
        ReadFileTool readTool = new ReadFileTool(enforcer, workspaceDir.toString());
        PermissionContext ctx = new PermissionContext(
                PermissionMode.READ_ONLY, workspaceDir.toString());

        ObjectNode input = om.createObjectNode();
        // 尝试路径穿越
        input.put("path", workspaceDir.toString() + "/../../etc/passwd");

        ToolResultDTO result = readTool.execute(input, ctx);

        assertFalse(result.isSuccess(), "路径穿越应被拒绝");
    }
}
