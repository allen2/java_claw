package com.claw.tools.ft;

import com.claw.core.permission.PermissionContext;
import com.claw.core.permission.PermissionEnforcer;
import com.claw.core.permission.PermissionMode;
import com.claw.tools.ToolResultDTO;
import com.claw.tools.file.ReadFileTool;
import com.claw.tools.file.WriteFileTool;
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
 * FT: ReadFileTool / WriteFileTool 端到端测试
 */
class FileToolFT {

    private final PermissionEnforcer enforcer = new PermissionEnforcer();
    private final ObjectMapper om = new ObjectMapper();

    @TempDir
    Path workspaceDir;

    private PermissionContext ctx(PermissionMode mode) {
        return new PermissionContext(mode, workspaceDir.toString());
    }

    /**
     * FT-FILE-01: WriteFileTool 写入后 ReadFileTool 可读取同样内容
     */
    @Test
    void writeAndReadRoundTrip() {
        WriteFileTool write = new WriteFileTool(enforcer, workspaceDir.toString());
        ReadFileTool  read  = new ReadFileTool(enforcer,  workspaceDir.toString());

        String filePath = workspaceDir.resolve("hello.txt").toString();
        String content  = "Hello from FT test!\n第二行中文内容\n";

        // 写入
        ObjectNode writeInput = om.createObjectNode();
        writeInput.put("path", filePath);
        writeInput.put("content", content);
        ToolResultDTO writeResult = write.execute(writeInput, ctx(PermissionMode.WORKSPACE_WRITE));
        assertTrue(writeResult.isSuccess(), "写入应成功: " + writeResult.getError());

        // 读取
        ObjectNode readInput = om.createObjectNode();
        readInput.put("path", filePath);
        ToolResultDTO readResult = read.execute(readInput, ctx(PermissionMode.READ_ONLY));
        assertTrue(readResult.isSuccess(), "读取应成功: " + readResult.getError());
        assertTrue(readResult.getOutput().contains("Hello from FT test!"),
                "输出应含写入内容: " + readResult.getOutput());
        assertTrue(readResult.getOutput().contains("第二行中文内容"),
                "输出应含中文内容: " + readResult.getOutput());
    }

    /**
     * FT-FILE-02: ReadFileTool 读取不存在的文件应返回失败
     */
    @Test
    void readNonExistentFileReturnsError() {
        ReadFileTool read = new ReadFileTool(enforcer, workspaceDir.toString());
        ObjectNode input = om.createObjectNode();
        input.put("path", workspaceDir.resolve("not_exist.txt").toString());

        ToolResultDTO result = read.execute(input, ctx(PermissionMode.READ_ONLY));
        assertFalse(result.isSuccess(), "读取不存在文件应失败");
    }

    /**
     * FT-FILE-03: WriteFileTool 在 READ_ONLY 权限下被拒绝
     */
    @Test
    void writeBlockedInReadOnlyMode() {
        WriteFileTool write = new WriteFileTool(enforcer, workspaceDir.toString());
        ObjectNode input = om.createObjectNode();
        input.put("path", workspaceDir.resolve("blocked.txt").toString());
        input.put("content", "should not be written");

        ToolResultDTO result = write.execute(input, ctx(PermissionMode.READ_ONLY));
        assertFalse(result.isSuccess(), "READ_ONLY 下写入应被拒绝");
        assertFalse(Files.exists(workspaceDir.resolve("blocked.txt")),
                "文件不应被创建");
    }

    /**
     * FT-FILE-04: WriteFileTool 自动创建中间目录
     */
    @Test
    void writeCreatesIntermediateDirectories() throws IOException {
        WriteFileTool write = new WriteFileTool(enforcer, workspaceDir.toString());
        Path deepFile = workspaceDir.resolve("a/b/c/deep.txt");

        ObjectNode input = om.createObjectNode();
        input.put("path", deepFile.toString());
        input.put("content", "deep content");

        ToolResultDTO result = write.execute(input, ctx(PermissionMode.WORKSPACE_WRITE));
        assertTrue(result.isSuccess(), "写入深层目录应成功: " + result.getError());
        assertEquals("deep content",
                new String(Files.readAllBytes(deepFile), StandardCharsets.UTF_8));
    }
}
