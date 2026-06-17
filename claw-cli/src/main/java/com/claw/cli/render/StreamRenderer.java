package com.claw.cli.render;

import com.claw.core.api.dto.StreamEventDTO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.PrintWriter;

/**
 * SSE 流式事件渲染器：将 StreamEventDTO 实时输出到终端
 * 处理文本增量、工具调用开始/结束、消息完成
 */
@Component
public class StreamRenderer {

    private static final Logger log = LoggerFactory.getLogger(StreamRenderer.class);

    // ANSI 颜色常量
    private static final String RESET  = "\u001B[0m";
    private static final String BLUE   = "\u001B[34m";
    private static final String YELLOW = "\u001B[33m";
    private static final String GREEN  = "\u001B[32m";
    private static final String DIM    = "\u001B[2m";

    private final MarkdownAnsiRenderer markdownRenderer;

    public StreamRenderer(MarkdownAnsiRenderer markdownRenderer) {
        this.markdownRenderer = markdownRenderer;
    }

    /**
     * 处理单个流式事件并输出到 writer
     *
     * @param event  流式事件
     * @param writer 输出目标
     */
    public void handleEvent(StreamEventDTO event, PrintWriter writer) {
        if (event == null || event.getType() == null) {
            return;
        }

        log.debug("渲染事件: type={}, deltaType={}", event.getType(), event.getDeltaType());

        switch (event.getType()) {
            case "content_block_delta":
                handleContentBlockDelta(event, writer);
                break;
            case "content_block_start":
                handleContentBlockStart(event, writer);
                break;
            case "message_delta":
                handleMessageDelta(event, writer);
                break;
            case "message_stop":
                // 消息结束，换行
                writer.println();
                writer.flush();
                break;
            default:
                log.debug("忽略事件类型: {}", event.getType());
                break;
        }
    }

    /**
     * 渲染工具调用结果
     *
     * @param toolName 工具名
     * @param output   工具输出
     * @param writer   输出目标
     */
    public void renderToolResult(String toolName, String output, PrintWriter writer) {
        writer.println();
        writer.print(DIM + "[工具: " + toolName + "] " + RESET);
        if (output != null && output.length() > 200) {
            writer.println(output.substring(0, 200) + "...");
        } else {
            writer.println(output != null ? output : "(无输出)");
        }
        writer.flush();
    }

    /**
     * 渲染 token 使用统计
     *
     * @param inputTokens  输入 token 数
     * @param outputTokens 输出 token 数
     * @param writer       输出目标
     */
    public void renderTokenUsage(int inputTokens, int outputTokens, PrintWriter writer) {
        writer.println(DIM + String.format(
                "[tokens: 输入=%d 输出=%d 合计=%d]",
                inputTokens, outputTokens, inputTokens + outputTokens) + RESET);
        writer.flush();
    }

    // -------------------------------------------------------------------------
    // 私有方法
    // -------------------------------------------------------------------------

    private void handleContentBlockDelta(StreamEventDTO event, PrintWriter writer) {
        String deltaType = event.getDeltaType();
        if ("text_delta".equals(deltaType) && event.getText() != null) {
            // 直接输出文本增量（不做 Markdown 渲染，因为是流式增量）
            writer.print(event.getText());
            writer.flush();
        } else if ("input_json_delta".equals(deltaType) && event.getPartialJson() != null) {
            // 工具参数增量，调试时输出
            log.debug("工具参数增量: {}", event.getPartialJson());
        }
    }

    private void handleContentBlockStart(StreamEventDTO event, PrintWriter writer) {
        if ("tool_use".equals(event.getContentBlockType()) && event.getToolName() != null) {
            writer.println();
            writer.print(YELLOW + "[调用工具: " + event.getToolName() + "]" + RESET + " ");
            writer.flush();
            log.info("工具调用开始: name={}, id={}", event.getToolName(), event.getToolId());
        }
    }

    private void handleMessageDelta(StreamEventDTO event, PrintWriter writer) {
        if (event.getStopReason() != null) {
            log.debug("消息停止原因: {}", event.getStopReason());
        }
        if (event.getOutputTokens() > 0) {
            log.debug("输出 token 数: {}", event.getOutputTokens());
        }
    }
}
