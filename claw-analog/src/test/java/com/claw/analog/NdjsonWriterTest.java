package com.claw.analog;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * NdjsonWriter 单元测试
 * 验证 NDJSON 格式写入和正确追加行为
 */
class NdjsonWriterTest {

    @TempDir
    Path tempDir;

    /**
     * 验证：写入的 NDJSON 文件每行都是合法 JSON
     */
    @Test
    void writesValidNdjsonLines() throws IOException {
        Path output = tempDir.resolve("events.ndjson");
        NdjsonWriter writer = new NdjsonWriter(output.toString());

        writer.writeEvent("task_start", "ci-001", "开始 CI 任务");
        writer.writeEvent("tool_call", "ci-001", "调用 bash 工具");
        writer.writeEvent("task_end", "ci-001", "任务完成");
        writer.close();

        List<String> lines = Files.readAllLines(output);
        assertEquals(3, lines.size());

        // 每行都包含必要字段
        for (String line : lines) {
            assertTrue(line.startsWith("{"), "每行应以 { 开头: " + line);
            assertTrue(line.contains("\"type\""), "应包含 type 字段");
            assertTrue(line.contains("\"taskId\""), "应包含 taskId 字段");
            assertTrue(line.contains("\"message\""), "应包含 message 字段");
            assertTrue(line.contains("\"timestamp\""), "应包含 timestamp 字段");
        }
    }

    /**
     * 验证：追加模式下多次写入不会覆盖
     */
    @Test
    void appendsToExistingFile() throws IOException {
        Path output = tempDir.resolve("events.ndjson");

        NdjsonWriter writer1 = new NdjsonWriter(output.toString());
        writer1.writeEvent("event_a", "t1", "第一条");
        writer1.close();

        NdjsonWriter writer2 = new NdjsonWriter(output.toString());
        writer2.writeEvent("event_b", "t1", "第二条");
        writer2.close();

        List<String> lines = Files.readAllLines(output);
        assertEquals(2, lines.size());
        assertTrue(lines.get(0).contains("event_a"));
        assertTrue(lines.get(1).contains("event_b"));
    }
}
