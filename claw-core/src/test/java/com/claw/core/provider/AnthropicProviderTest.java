package com.claw.core.provider;

import com.claw.core.api.dto.*;
import com.claw.core.api.provider.AnthropicProvider;
import com.claw.core.api.provider.SseStreamParser;
import com.claw.core.config.ClawConfig;
import com.claw.core.exception.ClawException;
import okhttp3.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * AnthropicProvider 单元测试：验证请求构建和 SSE 流式事件分发
 */
@ExtendWith(MockitoExtension.class)
class AnthropicProviderTest {

    @Mock
    private OkHttpClient mockHttpClient;

    @Mock
    private Call mockCall;

    @Test
    void buildRequestSetsApiKeyHeader() throws IOException {
        ClawConfig config = new ClawConfig();
        config.setApiKey("sk-ant-test-key");
        config.setModel("claude-opus-4-7");

        AnthropicProvider provider = new AnthropicProvider(config, new SseStreamParser());

        Request request = provider.buildRequest(sampleRequest(config));
        assertEquals("sk-ant-test-key", request.header("x-api-key"));
        assertEquals("application/json", request.header("Content-Type"));
    }

    @Test
    void throwsClawExceptionWhenApiKeyMissing() {
        ClawConfig config = new ClawConfig();
        config.setApiKey(null);

        AnthropicProvider provider = new AnthropicProvider(config, new SseStreamParser());
        assertThrows(ClawException.class, () -> provider.buildRequest(sampleRequest(config)));
    }

    @Test
    void streamMessageDispatchesTextEvents() throws IOException {
        ClawConfig config = new ClawConfig();
        config.setApiKey("sk-ant-test");
        config.setModel("claude-opus-4-7");
        config.setBaseUrl("https://api.anthropic.com");

        String sseBody =
            "data: {\"type\":\"content_block_delta\",\"index\":0," +
            "\"delta\":{\"type\":\"text_delta\",\"text\":\"Hello\"}}\n\n" +
            "data: {\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"end_turn\"}," +
            "\"usage\":{\"output_tokens\":5}}\n\n" +
            "data: [DONE]\n\n";

        ResponseBody responseBody = ResponseBody.create(
            sseBody, MediaType.parse("text/event-stream"));
        Response fakeResponse = new Response.Builder()
            .request(new Request.Builder().url("https://api.anthropic.com/v1/messages").build())
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(responseBody)
            .build();

        when(mockHttpClient.newCall(any())).thenReturn(mockCall);
        when(mockCall.execute()).thenReturn(fakeResponse);

        AnthropicProvider provider = new AnthropicProvider(
            config, new SseStreamParser(), mockHttpClient);

        List<StreamEventDTO> events = new ArrayList<>();
        provider.streamMessage(sampleRequest(config), events::add);

        assertTrue(events.stream()
            .anyMatch(e -> "Hello".equals(e.getText())));
        AtomicInteger outputTokens = new AtomicInteger();
        events.stream()
            .filter(e -> "message_delta".equals(e.getType()))
            .findFirst()
            .ifPresent(e -> outputTokens.set(e.getOutputTokens()));
        assertEquals(5, outputTokens.get());
    }

    private MessageRequestDTO sampleRequest(ClawConfig config) {
        ContentBlockDTO block = new ContentBlockDTO();
        block.setType("text");
        block.setText("Hello");

        MessageDTO msg = new MessageDTO("user", Arrays.asList(block));
        MessageRequestDTO req = new MessageRequestDTO();
        req.setModel(config.getModel());
        req.setMaxTokens(100);
        req.setMessages(Arrays.asList(msg));
        req.setStream(true);
        return req;
    }
}
