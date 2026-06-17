package com.claw.analog;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedWriter;
import java.io.Closeable;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.time.Instant;

/**
 * NDJSON（换行分隔 JSON）事件写入器
 * 追加模式写入，每行一个 JSON 对象，用于 CI 任务事件日志
 */
public class NdjsonWriter implements Closeable {

    private static final Logger log = LoggerFactory.getLogger(NdjsonWriter.class);

    private final String outputPath;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private BufferedWriter writer;

    /**
     * 创建 NDJSON 写入器（追加模式）
     *
     * @param outputPath 输出文件路径
     * @throws IOException 文件打开失败时抛出
     */
    public NdjsonWriter(String outputPath) throws IOException {
        this.outputPath = outputPath;
        // 追加模式打开文件（true = append）
        this.writer = new BufferedWriter(
                new OutputStreamWriter(
                        new FileOutputStream(outputPath, true), StandardCharsets.UTF_8));
        log.debug("NdjsonWriter 已打开: path={}", outputPath);
    }

    /**
     * 写入一条事件记录
     *
     * @param type    事件类型（如 task_start, tool_call, task_end）
     * @param taskId  任务 ID
     * @param message 事件消息
     * @throws IOException 写入失败时抛出
     */
    public void writeEvent(String type, String taskId, String message) throws IOException {
        ObjectNode node = objectMapper.createObjectNode();
        node.put("type", type);
        node.put("taskId", taskId);
        node.put("message", message);
        node.put("timestamp", Instant.now().toString());

        String line = objectMapper.writeValueAsString(node);
        writer.write(line);
        writer.newLine();
        writer.flush();
        log.debug("写入事件: type={}, taskId={}", type, taskId);
    }

    /**
     * 写入带额外数据的事件记录
     *
     * @param type    事件类型
     * @param taskId  任务 ID
     * @param message 事件消息
     * @param data    额外数据（JSON 字符串，允许为 null）
     * @throws IOException 写入失败时抛出
     */
    public void writeEventWithData(String type, String taskId, String message, String data)
            throws IOException {
        ObjectNode node = objectMapper.createObjectNode();
        node.put("type", type);
        node.put("taskId", taskId);
        node.put("message", message);
        node.put("timestamp", Instant.now().toString());
        if (data != null && !data.isEmpty()) {
            node.put("data", data);
        }

        String line = objectMapper.writeValueAsString(node);
        writer.write(line);
        writer.newLine();
        writer.flush();
        log.debug("写入事件（含数据）: type={}, taskId={}", type, taskId);
    }

    /**
     * 关闭写入器，释放文件资源
     */
    @Override
    public void close() throws IOException {
        if (writer != null) {
            writer.close();
            writer = null;
            log.debug("NdjsonWriter 已关闭: path={}", outputPath);
        }
    }
}
