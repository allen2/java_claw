package com.claw.core.api.provider;

import com.claw.core.api.dto.StreamEventDTO;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import java.util.function.Consumer;

/**
 * SSE 流式事件解析器：将 Anthropic SSE 原始文本解析为 StreamEventDTO
 * 支持多事件块一次性解析（按 \n\n 分隔）
 */
@Component
public class SseStreamParser {

    private static final Logger log = LoggerFactory.getLogger(SseStreamParser.class);
    private static final String DATA_PREFIX = "data: ";
    private static final String DONE_MARKER = "[DONE]";
    private final ObjectMapper objectMapper = new ObjectMapper();

    /**
     * 解析 SSE 数据块，每解析出一个事件回调 consumer
     *
     * @param rawChunk SSE 原始文本（可包含多个 data: 行）
     * @param consumer 事件消费者回调
     */
    public void parse(String rawChunk, Consumer<StreamEventDTO> consumer) {
        // 按空行分割 SSE 帧
        String[] frames = rawChunk.split("\n\n");
        for (String frame : frames) {
            frame = frame.trim();
            if (frame.isEmpty()) {
                continue;
            }
            // 取 data: 行的值
            for (String line : frame.split("\n")) {
                if (!line.startsWith(DATA_PREFIX)) {
                    continue;
                }
                String data = line.substring(DATA_PREFIX.length()).trim();
                if (DONE_MARKER.equals(data)) {
                    log.debug("SSE 流结束标记 [DONE]");
                    continue;
                }
                try {
                    StreamEventDTO event = parseEvent(data);
                    if (event != null) {
                        consumer.accept(event);
                    }
                } catch (Exception e) {
                    log.warn("SSE 事件解析失败，跳过: data={}, error={}", data, e.getMessage());
                }
            }
        }
    }

    /**
     * 将单个 SSE data JSON 字符串解析为 StreamEventDTO
     */
    private StreamEventDTO parseEvent(String json) throws Exception {
        JsonNode root = objectMapper.readTree(json);
        String type = root.path("type").asText();

        StreamEventDTO event = new StreamEventDTO();
        event.setType(type);

        switch (type) {
            case "content_block_delta":
                JsonNode delta = root.path("delta");
                String deltaType = delta.path("type").asText();
                event.setDeltaType(deltaType);
                if ("text_delta".equals(deltaType)) {
                    event.setText(delta.path("text").asText());
                } else if ("input_json_delta".equals(deltaType)) {
                    event.setPartialJson(delta.path("partial_json").asText());
                } else {
                    // thinking_delta 等扩展类型：透传 deltaType，不做处理
                    log.debug("忽略非文本 delta 类型: {}", deltaType);
                }
                break;

            case "content_block_start":
                JsonNode block = root.path("content_block");
                String blockType = block.path("type").asText();
                event.setContentBlockType(blockType);
                if ("tool_use".equals(blockType)) {
                    event.setToolName(block.path("name").asText());
                    event.setToolId(block.path("id").asText());
                }
                break;

            case "content_block_stop":
                // 无需携带额外数据，直接返回事件让消费者感知块结束
                break;

            case "message_delta":
                JsonNode usage = root.path("usage");
                if (!usage.isMissingNode()) {
                    event.setOutputTokens(usage.path("output_tokens").asInt());
                }
                JsonNode msgDelta = root.path("delta");
                if (!msgDelta.isMissingNode()) {
                    event.setStopReason(msgDelta.path("stop_reason").asText());
                }
                break;

            case "message_stop":
                // 流结束信号，透传给消费者打换行
                break;

            case "message_start":
                // 记录初始 token 信息，目前忽略
                log.debug("消息开始: {}", json);
                return null;

            case "ping":
                log.debug("收到 SSE ping");
                return null;

            case "error":
                // API 在 SSE 流中返回错误（如过载），记录并透传
                JsonNode err = root.path("error");
                log.error("Anthropic SSE 流错误: type={}, message={}",
                        err.path("type").asText(), err.path("message").asText());
                event.setStopReason("error");
                break;

            default:
                log.debug("忽略未处理的 SSE 事件类型: {}", type);
                return null;
        }
        return event;
    }
}
