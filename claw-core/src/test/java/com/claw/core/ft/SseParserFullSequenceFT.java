package com.claw.core.ft;

import com.claw.core.api.dto.StreamEventDTO;
import com.claw.core.api.provider.SseStreamParser;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * FT: SSE 解析器全链路功能测试
 * 覆盖完整的 Anthropic SSE 序列，包含 event: 行、工具调用、message_stop、error
 */
class SseParserFullSequenceFT {

    private final SseStreamParser parser = new SseStreamParser();

    /**
     * FT-SSE-01: 完整文本响应 SSE 序列
     * message_start → content_block_start(text) → content_block_delta×N → content_block_stop → message_delta → message_stop
     */
    @Test
    void fullTextResponseSequence() {
        String sse =
            "event: message_start\n" +
            "data: {\"type\":\"message_start\",\"message\":{\"id\":\"msg_01\",\"type\":\"message\"," +
            "\"role\":\"assistant\",\"content\":[],\"model\":\"claude-opus-4-7\"," +
            "\"stop_reason\":null,\"stop_sequence\":null,\"usage\":{\"input_tokens\":10,\"output_tokens\":0}}}\n\n" +

            "event: content_block_start\n" +
            "data: {\"type\":\"content_block_start\",\"index\":0,\"content_block\":{\"type\":\"text\",\"text\":\"\"}}\n\n" +

            "event: ping\n" +
            "data: {\"type\":\"ping\"}\n\n" +

            "event: content_block_delta\n" +
            "data: {\"type\":\"content_block_delta\",\"index\":0,\"delta\":{\"type\":\"text_delta\",\"text\":\"你好\"}}\n\n" +

            "event: content_block_delta\n" +
            "data: {\"type\":\"content_block_delta\",\"index\":0,\"delta\":{\"type\":\"text_delta\",\"text\":\"，我是助手\"}}\n\n" +

            "event: content_block_stop\n" +
            "data: {\"type\":\"content_block_stop\",\"index\":0}\n\n" +

            "event: message_delta\n" +
            "data: {\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"end_turn\",\"stop_sequence\":null}," +
            "\"usage\":{\"output_tokens\":15}}\n\n" +

            "event: message_stop\n" +
            "data: {\"type\":\"message_stop\"}\n\n";

        List<StreamEventDTO> events = new ArrayList<>();
        parser.parse(sse, events::add);

        // message_start 和 ping 返回 null，不计入
        List<StreamEventDTO> nonNull = events;
        List<String> types = nonNull.stream().map(StreamEventDTO::getType).collect(Collectors.toList());

        // 预期: content_block_start, content_block_delta×2, content_block_stop, message_delta, message_stop
        assertTrue(types.contains("content_block_start"), "应包含 content_block_start");
        assertTrue(types.contains("content_block_delta"), "应包含 content_block_delta");
        assertTrue(types.contains("content_block_stop"), "应包含 content_block_stop");
        assertTrue(types.contains("message_delta"),      "应包含 message_delta");
        assertTrue(types.contains("message_stop"),       "应包含 message_stop");

        // 验证文本 delta 内容
        List<String> texts = events.stream()
            .filter(e -> "content_block_delta".equals(e.getType())
                    && "text_delta".equals(e.getDeltaType()))
            .map(StreamEventDTO::getText)
            .collect(Collectors.toList());
        assertEquals(2, texts.size());
        assertEquals("你好", texts.get(0));
        assertEquals("，我是助手", texts.get(1));

        // 验证 token 统计
        StreamEventDTO msgDelta = events.stream()
            .filter(e -> "message_delta".equals(e.getType()))
            .findFirst().orElseThrow(() -> new RuntimeException("未找到 message_delta 事件"));
        assertEquals(15, msgDelta.getOutputTokens());
        assertEquals("end_turn", msgDelta.getStopReason());
    }

    /**
     * FT-SSE-02: 工具调用 SSE 序列 (input_json_delta 累积)
     */
    @Test
    void toolCallSequenceAccumulatesJson() {
        String sse =
            "event: content_block_start\n" +
            "data: {\"type\":\"content_block_start\",\"index\":1," +
            "\"content_block\":{\"type\":\"tool_use\",\"id\":\"tool_abc\",\"name\":\"bash\",\"input\":{}}}\n\n" +

            "event: content_block_delta\n" +
            "data: {\"type\":\"content_block_delta\",\"index\":1," +
            "\"delta\":{\"type\":\"input_json_delta\",\"partial_json\":\"{\\\"command\\\":\"}}\n\n" +

            "event: content_block_delta\n" +
            "data: {\"type\":\"content_block_delta\",\"index\":1," +
            "\"delta\":{\"type\":\"input_json_delta\",\"partial_json\":\"\\\"echo hi\\\"\"}}\n\n" +

            "event: content_block_delta\n" +
            "data: {\"type\":\"content_block_delta\",\"index\":1," +
            "\"delta\":{\"type\":\"input_json_delta\",\"partial_json\":\"}\"}}\n\n" +

            "event: content_block_stop\n" +
            "data: {\"type\":\"content_block_stop\",\"index\":1}\n\n" +

            "event: message_stop\n" +
            "data: {\"type\":\"message_stop\"}\n\n";

        List<StreamEventDTO> events = new ArrayList<>();
        parser.parse(sse, events::add);

        // content_block_start 应有工具信息
        StreamEventDTO toolStart = events.stream()
            .filter(e -> "content_block_start".equals(e.getType()))
            .findFirst().orElseThrow(() -> new RuntimeException("未找到 content_block_start 事件"));
        assertEquals("tool_use", toolStart.getContentBlockType());
        assertEquals("bash",     toolStart.getToolName());
        assertEquals("tool_abc", toolStart.getToolId());

        // input_json_delta 片段应可拼接成完整 JSON
        String assembled = events.stream()
            .filter(e -> "content_block_delta".equals(e.getType())
                    && "input_json_delta".equals(e.getDeltaType()))
            .map(StreamEventDTO::getPartialJson)
            .collect(Collectors.joining());
        assertEquals("{\"command\":\"echo hi\"}", assembled);

        // message_stop 应被收到
        assertTrue(events.stream().anyMatch(e -> "message_stop".equals(e.getType())));
    }

    /**
     * FT-SSE-03: SSE 流中 error 事件应记录并携带 stopReason=error
     */
    @Test
    void errorEventCarriesStopReason() {
        String sse =
            "event: error\n" +
            "data: {\"type\":\"error\",\"error\":{\"type\":\"overloaded_error\",\"message\":\"服务过载\"}}\n\n";

        List<StreamEventDTO> events = new ArrayList<>();
        parser.parse(sse, events::add);

        assertEquals(1, events.size());
        assertEquals("error", events.get(0).getStopReason());
    }

    /**
     * FT-SSE-04: 多帧逐行到达 — 模拟 AnthropicProvider 逐帧传入
     */
    @Test
    void multipleFramesDeliveredOneAtATime() {
        SseStreamParser p = new SseStreamParser();
        List<StreamEventDTO> collected = new ArrayList<>();

        // 模拟 AnthropicProvider 逐行读取后按空行切帧
        String[] frames = {
            "event: content_block_delta\ndata: {\"type\":\"content_block_delta\",\"index\":0," +
                "\"delta\":{\"type\":\"text_delta\",\"text\":\"A\"}}\n\n",
            "event: content_block_delta\ndata: {\"type\":\"content_block_delta\",\"index\":0," +
                "\"delta\":{\"type\":\"text_delta\",\"text\":\"B\"}}\n\n",
            "event: message_stop\ndata: {\"type\":\"message_stop\"}\n\n"
        };

        for (String frame : frames) {
            p.parse(frame, collected::add);
        }

        List<String> texts = collected.stream()
            .filter(e -> "content_block_delta".equals(e.getType()))
            .map(StreamEventDTO::getText)
            .collect(Collectors.toList());
        assertEquals(java.util.Arrays.asList("A", "B"), texts);
        assertTrue(collected.stream().anyMatch(e -> "message_stop".equals(e.getType())));
    }
}
