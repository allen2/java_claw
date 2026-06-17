package com.claw.analog.ft;

import com.claw.analog.AnalogAgent;
import com.claw.analog.NdjsonWriter;
import com.claw.core.api.dto.StreamEventDTO;
import com.claw.core.api.provider.ProviderClient;
import com.claw.core.config.ClawConfig;
import com.claw.core.permission.PermissionMode;
import com.claw.core.session.ConversationSession;
import com.claw.core.session.SessionCompactor;
import com.claw.tools.ToolRegistry;
import com.claw.tools.ToolResultDTO;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * FT: AnalogAgent CI 任务全链路测试
 * 使用 mock ProviderClient，验证 NDJSON 事件写入、工具调用、任务完成
 */
@ExtendWith(MockitoExtension.class)
class AnalogAgentFT {

    @Mock
    private ProviderClient providerClient;

    @Mock
    private ToolRegistry toolRegistry;

    @TempDir
    Path tempDir;

    private ClawConfig config;
    private ObjectMapper om = new ObjectMapper();

    @BeforeEach
    void setUp() {
        config = new ClawConfig();
        config.setModel("claude-opus-4-7");
        config.setPermissionMode(PermissionMode.FULL_ACCESS);
        config.setWorkspaceRoot(tempDir.toString());
        config.setMaxTokens(8096);

        when(toolRegistry.getAllSchemas()).thenReturn(Collections.emptyList());
    }

    /**
     * FT-ANALOG-01: 纯文本任务 — NDJSON 包含 task_start, assistant_text, task_end
     */
    @Test
    void textOnlyTaskWritesExpectedEvents() throws IOException {
        doAnswer(inv -> {
            @SuppressWarnings("unchecked")
            Consumer<StreamEventDTO> handler = inv.getArgument(1);
            emitTextDelta(handler, "任务已完成，结果如下。");
            emitMessageStop(handler);
            return null;
        }).when(providerClient).streamMessage(any(), any());

        Path ndjsonPath = tempDir.resolve("events.ndjson");
        try (NdjsonWriter ndjson = new NdjsonWriter(ndjsonPath.toString())) {
            AnalogAgent agent = new AnalogAgent(
                    providerClient, toolRegistry, config, new SessionCompactor());
            int code = agent.runTask("task-001", "请总结今日工作", ndjson);
            assertEquals(0, code, "返回码应为 0");
        }

        List<String> lines = Files.readAllLines(ndjsonPath);
        assertFalse(lines.isEmpty(), "NDJSON 文件不应为空");

        List<String> types = extractTypes(lines);
        assertTrue(types.contains("task_start"),     "应含 task_start 事件");
        assertTrue(types.contains("assistant_text"), "应含 assistant_text 事件");
        assertTrue(types.contains("task_end"),       "应含 task_end 事件");
    }

    /**
     * FT-ANALOG-02: 工具调用任务 — NDJSON 包含 tool_call, tool_result 事件
     */
    @Test
    void toolCallTaskWritesToolEvents() throws IOException {
        AtomicInteger round = new AtomicInteger(0);
        doAnswer(inv -> {
            @SuppressWarnings("unchecked")
            Consumer<StreamEventDTO> handler = inv.getArgument(1);
            if (round.getAndIncrement() == 0) {
                emitToolStart(handler, "bash", "t-01");
                emitJsonDelta(handler, "{\"command\":\"echo done\"}");
                emitContentBlockStop(handler);
                emitMessageStop(handler);
            } else {
                emitTextDelta(handler, "命令已执行。");
                emitMessageStop(handler);
            }
            return null;
        }).when(providerClient).streamMessage(any(), any());

        when(toolRegistry.dispatch(eq("bash"), any(JsonNode.class), any()))
                .thenReturn(ToolResultDTO.ok("done"));

        Path ndjsonPath = tempDir.resolve("tool-events.ndjson");
        try (NdjsonWriter ndjson = new NdjsonWriter(ndjsonPath.toString())) {
            AnalogAgent agent = new AnalogAgent(
                    providerClient, toolRegistry, config, new SessionCompactor());
            int code = agent.runTask("task-002", "执行 echo done", ndjson);
            assertEquals(0, code);
        }

        List<String> lines = Files.readAllLines(ndjsonPath);
        List<String> types = extractTypes(lines);

        assertTrue(types.contains("tool_call"),   "应含 tool_call 事件");
        assertTrue(types.contains("tool_result"), "应含 tool_result 事件");
        verify(toolRegistry, times(1)).dispatch(eq("bash"), any(JsonNode.class), any());
    }

    /**
     * FT-ANALOG-03: ndjson 为 null 时任务也能正常完成（不写入文件，不崩溃）
     */
    @Test
    void nullNdjsonDoesNotCrash() {
        doAnswer(inv -> {
            @SuppressWarnings("unchecked")
            Consumer<StreamEventDTO> handler = inv.getArgument(1);
            emitTextDelta(handler, "完成");
            emitMessageStop(handler);
            return null;
        }).when(providerClient).streamMessage(any(), any());

        AnalogAgent agent = new AnalogAgent(
                providerClient, toolRegistry, config, new SessionCompactor());
        int code = agent.runTask("task-003", "无日志任务", null);
        assertEquals(0, code, "null NdjsonWriter 时返回码应为 0");
    }

    /**
     * FT-ANALOG-04: provider 抛出异常时返回码为 1，NDJSON 含 task_error 事件
     */
    @Test
    void providerExceptionWritesErrorEvent() throws IOException {
        doThrow(new RuntimeException("连接超时"))
                .when(providerClient).streamMessage(any(), any());

        Path ndjsonPath = tempDir.resolve("error-events.ndjson");
        try (NdjsonWriter ndjson = new NdjsonWriter(ndjsonPath.toString())) {
            AnalogAgent agent = new AnalogAgent(
                    providerClient, toolRegistry, config, new SessionCompactor());
            int code = agent.runTask("task-004", "会失败的任务", ndjson);
            assertEquals(1, code, "异常时返回码应为 1");
        }

        List<String> lines = Files.readAllLines(ndjsonPath);
        List<String> types = extractTypes(lines);
        assertTrue(types.contains("task_error"), "应含 task_error 事件");
    }

    // -------------------------------------------------------------------------
    // 辅助方法
    // -------------------------------------------------------------------------

    private List<String> extractTypes(List<String> ndjsonLines) {
        return ndjsonLines.stream().map(line -> {
            try {
                return om.readTree(line).path("type").asText();
            } catch (Exception e) {
                return "parse_error";
            }
        }).collect(Collectors.toList());
    }

    private void emitTextDelta(Consumer<StreamEventDTO> handler, String text) {
        StreamEventDTO e = new StreamEventDTO();
        e.setType("content_block_delta");
        e.setDeltaType("text_delta");
        e.setText(text);
        handler.accept(e);
    }

    private void emitToolStart(Consumer<StreamEventDTO> handler, String name, String id) {
        StreamEventDTO e = new StreamEventDTO();
        e.setType("content_block_start");
        e.setContentBlockType("tool_use");
        e.setToolName(name);
        e.setToolId(id);
        handler.accept(e);
    }

    private void emitJsonDelta(Consumer<StreamEventDTO> handler, String partial) {
        StreamEventDTO e = new StreamEventDTO();
        e.setType("content_block_delta");
        e.setDeltaType("input_json_delta");
        e.setPartialJson(partial);
        handler.accept(e);
    }

    private void emitContentBlockStop(Consumer<StreamEventDTO> handler) {
        StreamEventDTO e = new StreamEventDTO();
        e.setType("content_block_stop");
        handler.accept(e);
    }

    private void emitMessageStop(Consumer<StreamEventDTO> handler) {
        StreamEventDTO e = new StreamEventDTO();
        e.setType("message_stop");
        handler.accept(e);
    }
}
