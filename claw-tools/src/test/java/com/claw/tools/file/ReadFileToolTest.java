package com.claw.tools.file;

import com.claw.core.exception.ClawException;
import com.claw.core.permission.PermissionContext;
import com.claw.core.permission.PermissionEnforcer;
import com.claw.core.permission.PermissionMode;
import com.claw.tools.ToolResultDTO;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

/**
 * ReadFileTool 单元测试：验证文件读取、安全限制和二进制检测
 */
class ReadFileToolTest {

    private final PermissionEnforcer enforcer = new PermissionEnforcer();
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void readsTextFileSuccessfully(@TempDir Path tempDir) throws IOException {
        Path file = tempDir.resolve("hello.txt");
        Files.write(file, "Hello, World!".getBytes());

        ReadFileTool tool = new ReadFileTool(enforcer, tempDir.toString());
        PermissionContext ctx = new PermissionContext(PermissionMode.READ_ONLY,
            tempDir.toString());

        ObjectNode input = mapper.createObjectNode();
        input.put("path", file.toString());

        ToolResultDTO result = tool.execute(input, ctx);
        assertTrue(result.isSuccess());
        assertEquals("Hello, World!", result.getOutput());
    }

    @Test
    void rejectsPathOutsideWorkspace(@TempDir Path tempDir) throws IOException {
        ReadFileTool tool = new ReadFileTool(enforcer, tempDir.toString());
        PermissionContext ctx = new PermissionContext(PermissionMode.READ_ONLY,
            tempDir.toString());

        ObjectNode input = mapper.createObjectNode();
        // 使用一个在 tempDir 外部但确实存在的文件
        Path outsideFile = tempDir.getParent().resolve("outside.txt");
        Files.write(outsideFile, "outside".getBytes());
        input.put("path", outsideFile.toString());

        ToolResultDTO result = tool.execute(input, ctx);
        assertFalse(result.isSuccess());
        assertTrue(result.getError().contains("workspace") ||
            result.getError().contains("工作空间"));
    }

    @Test
    void rejectsBinaryFile(@TempDir Path tempDir) throws IOException {
        Path binFile = tempDir.resolve("binary.bin");
        byte[] binaryData = new byte[]{0x00, 0x01, 0x02, 0x00, 0x03};
        Files.write(binFile, binaryData);

        ReadFileTool tool = new ReadFileTool(enforcer, tempDir.toString());
        PermissionContext ctx = new PermissionContext(PermissionMode.READ_ONLY,
            tempDir.toString());

        ObjectNode input = mapper.createObjectNode();
        input.put("path", binFile.toString());

        ToolResultDTO result = tool.execute(input, ctx);
        assertFalse(result.isSuccess());
        assertTrue(result.getError().contains("二进制") || result.getError().contains("binary"));
    }

    @Test
    void returnsErrorForNonExistentFile(@TempDir Path tempDir) {
        ReadFileTool tool = new ReadFileTool(enforcer, tempDir.toString());
        PermissionContext ctx = new PermissionContext(PermissionMode.READ_ONLY,
            tempDir.toString());

        ObjectNode input = mapper.createObjectNode();
        input.put("path", tempDir.resolve("nonexistent.txt").toString());

        ToolResultDTO result = tool.execute(input, ctx);
        assertFalse(result.isSuccess());
    }
}
