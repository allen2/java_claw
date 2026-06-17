package com.claw.core.provider;

import com.claw.core.api.dto.StreamEventDTO;
import com.claw.core.api.provider.SseStreamParser;
import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

/**
 * SseStreamParser 单元测试：验证 Anthropic SSE 帧解析逻辑
 */
class SseStreamParserTest {

    private final SseStreamParser parser = new SseStreamParser();

    @Test
    void parsesSingleTextDelta() {
        String sseData = "data: {\"type\":\"content_block_delta\"," +
            "\"index\":0,\"delta\":{\"type\":\"text_delta\",\"text\":\"Hello\"}}\n\n";

        List<StreamEventDTO> events = new ArrayList<>();
        parser.parse(sseData, events::add);

        assertEquals(1, events.size());
        StreamEventDTO event = events.get(0);
        assertEquals("content_block_delta", event.getType());
        assertEquals("text_delta", event.getDeltaType());
        assertEquals("Hello", event.getText());
    }

    @Test
    void parsesMessageDeltaWithUsage() {
        String sseData = "data: {\"type\":\"message_delta\"," +
            "\"delta\":{\"stop_reason\":\"end_turn\"}," +
            "\"usage\":{\"output_tokens\":42}}\n\n";

        List<StreamEventDTO> events = new ArrayList<>();
        parser.parse(sseData, events::add);

        assertEquals(1, events.size());
        StreamEventDTO event = events.get(0);
        assertEquals("message_delta", event.getType());
        assertEquals(42, event.getOutputTokens());
    }

    @Test
    void ignoresDoneMarker() {
        String sseData = "data: [DONE]\n\n";
        List<StreamEventDTO> events = new ArrayList<>();
        parser.parse(sseData, events::add);
        assertTrue(events.isEmpty());
    }

    @Test
    void parsesMultipleEventsInOneChunk() {
        String sseData =
            "data: {\"type\":\"content_block_delta\",\"index\":0," +
            "\"delta\":{\"type\":\"text_delta\",\"text\":\"Hi\"}}\n\n" +
            "data: {\"type\":\"content_block_delta\",\"index\":0," +
            "\"delta\":{\"type\":\"text_delta\",\"text\":\" there\"}}\n\n";

        List<StreamEventDTO> events = new ArrayList<>();
        parser.parse(sseData, events::add);

        assertEquals(2, events.size());
        assertEquals("Hi", events.get(0).getText());
        assertEquals(" there", events.get(1).getText());
    }

    @Test
    void parsesToolUseDelta() {
        String sseData = "data: {\"type\":\"content_block_start\",\"index\":1," +
            "\"content_block\":{\"type\":\"tool_use\",\"id\":\"tool_123\"," +
            "\"name\":\"read_file\",\"input\":{}}}\n\n";

        List<StreamEventDTO> events = new ArrayList<>();
        parser.parse(sseData, events::add);

        assertEquals(1, events.size());
        StreamEventDTO event = events.get(0);
        assertEquals("content_block_start", event.getType());
        assertEquals("tool_use", event.getContentBlockType());
        assertEquals("read_file", event.getToolName());
        assertEquals("tool_123", event.getToolId());
    }
}
