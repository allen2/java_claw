package com.claw.core.api.provider;

import com.claw.core.api.dto.MessageRequestDTO;
import com.claw.core.api.dto.StreamEventDTO;
import com.claw.core.config.ClawConfig;
import com.claw.core.exception.ClawException;
import com.fasterxml.jackson.databind.ObjectMapper;
import okhttp3.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * Anthropic API 提供商客户端：负责流式对话请求与 SSE 响应处理
 */
@Component
public class AnthropicProvider implements ProviderClient {

    private static final Logger log = LoggerFactory.getLogger(AnthropicProvider.class);
    private static final String MESSAGES_PATH = "/v1/messages";
    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");

    private final ClawConfig config;
    private final SseStreamParser sseParser;
    private final OkHttpClient httpClient;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final AtomicReference<Call> activeCall = new AtomicReference<>();

    /** 生产构造器：使用默认 OkHttpClient */
    public AnthropicProvider(ClawConfig config, SseStreamParser sseParser) {
        this(config, sseParser, buildDefaultClient());
    }

    /** 测试构造器：注入 mock OkHttpClient */
    public AnthropicProvider(ClawConfig config, SseStreamParser sseParser,
                             OkHttpClient httpClient) {
        this.config = config;
        this.sseParser = sseParser;
        this.httpClient = httpClient;
    }

    @Override
    public void cancel() {
        Call c = activeCall.get();
        if (c != null) {
            log.info("取消当前 Anthropic API 请求");
            c.cancel();
        }
    }

    @Override
    public void streamMessage(MessageRequestDTO request, Consumer<StreamEventDTO> consumer) {
        Request httpRequest = buildRequest(request);
        Call call = httpClient.newCall(httpRequest);
        activeCall.set(call);
        log.info("发送 Anthropic API 请求: model={}, stream=true", request.getModel());

        try (Response response = call.execute()) {
            if (!response.isSuccessful()) {
                String errorBody = response.body() != null ? response.body().string() : "";
                throw new ClawException("API_ERROR",
                    "Anthropic API 返回错误: " + response.code() + " " + errorBody);
            }

            ResponseBody body = response.body();
            if (body == null) {
                throw new ClawException("API_ERROR", "Anthropic API 响应体为空");
            }

            // 逐行读取 SSE 流，按 \n\n 组装帧；明确使用 UTF-8 避免 Windows 默认编码误读
            StringBuilder frameBuffer = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(body.byteStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    frameBuffer.append(line).append("\n");
                    if (line.isEmpty()) {
                        // 空行表示一个 SSE 帧结束
                        String frame = frameBuffer.toString();
                        frameBuffer.setLength(0);
                        sseParser.parse(frame, consumer);
                    }
                }
            }
            log.info("Anthropic API 流式响应接收完毕");
        } catch (IOException e) {
            if (call.isCanceled()) {
                log.info("Anthropic API 请求已被用户取消");
                return;
            }
            throw new ClawException("NETWORK_ERROR", "网络请求失败: " + e.getMessage(), e);
        } finally {
            activeCall.compareAndSet(call, null);
        }
    }

    /**
     * 构建 Anthropic API HTTP 请求
     *
     * @param request 消息请求 DTO
     * @return OkHttp Request 对象
     */
    public Request buildRequest(MessageRequestDTO request) {
        String apiKey = config.getApiKey();
        if (apiKey == null || apiKey.isEmpty()) {
            throw new ClawException("MISSING_API_KEY",
                "未配置 ANTHROPIC_API_KEY，请在环境变量或 .claw.json 中设置 apiKey");
        }

        String url = config.getBaseUrl() + MESSAGES_PATH;
        log.debug("构建 API 请求: url={}", url);

        try {
            String json = objectMapper.writeValueAsString(request);
            RequestBody body = RequestBody.create(json, JSON);

            return new Request.Builder()
                .url(url)
                .post(body)
                .header("x-api-key", apiKey)
                .header("Content-Type", "application/json")
                .header("anthropic-version", "2023-06-01")
                .header("Accept", "text/event-stream")
                .build();
        } catch (Exception e) {
            throw new ClawException("REQUEST_BUILD_ERROR", "请求序列化失败: " + e.getMessage(), e);
        }
    }

    private static OkHttpClient buildDefaultClient() {
        return new OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(300, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build();
    }
}
