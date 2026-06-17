package com.claw.core.api.provider;

import com.claw.core.api.dto.MessageRequestDTO;
import com.claw.core.api.dto.StreamEventDTO;
import java.util.function.Consumer;

/**
 * LLM 提供商客户端接口，支持 Anthropic 和 OpenAI-compatible 协议
 */
public interface ProviderClient {

    /**
     * 流式发送消息，SSE 事件通过 consumer 回调推送
     *
     * @param request  消息请求 DTO
     * @param consumer 事件消费者
     */
    void streamMessage(MessageRequestDTO request, Consumer<StreamEventDTO> consumer);

    /**
     * 取消当前正在进行的流式请求（ESC 中断时调用）
     * 默认为空操作，各实现按需覆盖
     */
    default void cancel() {}
}
