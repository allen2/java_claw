package com.claw.core.api.provider;

import com.claw.core.api.dto.MessageRequestDTO;
import com.claw.core.api.dto.StreamEventDTO;
import com.claw.core.config.ClawConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import java.util.function.Consumer;

/**
 * OpenAI-compatible 提供商客户端（桩实现，后续迭代补全）
 * 支持 Ollama、llama.cpp、vLLM 等本地模型
 */
@Component
public class OpenAiCompatProvider implements ProviderClient {

    private static final Logger log = LoggerFactory.getLogger(OpenAiCompatProvider.class);

    private final ClawConfig config;

    public OpenAiCompatProvider(ClawConfig config) {
        this.config = config;
    }

    @Override
    public void streamMessage(MessageRequestDTO request, Consumer<StreamEventDTO> consumer) {
        // TODO(v2): 实现 OpenAI /v1/chat/completions 流式协议
        log.warn("OpenAI-compatible 提供商暂未实现，请使用 Anthropic 提供商");
        throw new UnsupportedOperationException("OpenAI-compatible 提供商将在 v2 实现");
    }
}
