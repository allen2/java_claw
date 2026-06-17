package com.claw.analog;

import com.claw.core.api.dto.ContentBlockDTO;
import com.claw.core.api.dto.MessageDTO;
import com.claw.core.api.dto.MessageRequestDTO;
import com.claw.core.api.dto.StreamEventDTO;
import com.claw.core.api.provider.ProviderClient;
import com.claw.core.config.ClawConfig;
import com.claw.core.exception.ClawException;
import com.claw.core.permission.PermissionContext;
import com.claw.core.permission.PermissionMode;
import com.claw.core.session.CompactionResult;
import com.claw.core.session.ConversationSession;
import com.claw.core.session.SessionCompactor;
import com.claw.core.session.SessionDO;
import com.claw.tools.ToolRegistry;
import com.claw.tools.ToolResultDTO;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/**
 * CI 自动化代理：执行任务提示，将所有事件写入 NDJSON 日志
 * 非交互式，适用于 CI/CD 流水线调用
 */
@Component
public class AnalogAgent {

    private static final Logger log = LoggerFactory.getLogger(AnalogAgent.class);
    private static final int MAX_TOOL_ROUNDS = 20;

    private final ProviderClient providerClient;
    private final ToolRegistry toolRegistry;
    private final ClawConfig config;
    private final SessionCompactor sessionCompactor;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public AnalogAgent(ProviderClient providerClient,
                       ToolRegistry toolRegistry,
                       ClawConfig config,
                       SessionCompactor sessionCompactor) {
        this.providerClient = providerClient;
        this.toolRegistry = toolRegistry;
        this.config = config;
        this.sessionCompactor = sessionCompactor;
    }

    /**
     * 执行 CI 任务：发送提示给 Claude，使用工具完成任务，记录所有事件
     *
     * @param taskId     任务 ID（用于事件追踪）
     * @param prompt     任务提示文本
     * @param ndjson     事件写入器（可为 null，则不写入事件）
     * @return 0 成功，1 失败
     */
    public int runTask(String taskId, String prompt, NdjsonWriter ndjson) {
        log.info("开始 CI 任务: taskId={}, prompt={}", taskId,
                prompt.length() > 100 ? prompt.substring(0, 100) + "..." : prompt);

        writeEvent(ndjson, "task_start", taskId, "开始执行任务: " + prompt);

        try {
            ConversationSession session = new ConversationSession(
                    taskId != null ? taskId : UUID.randomUUID().toString(),
                    config.getModel());
            session.addUserMessage(prompt);

            PermissionContext permCtx = new PermissionContext(
                    PermissionMode.FULL_ACCESS,
                    config.getWorkspaceRoot() != null ? config.getWorkspaceRoot() : ".");

            String finalOutput = runConversationLoop(session, permCtx, taskId, ndjson);

            writeEvent(ndjson, "task_end", taskId, "任务完成: " + truncate(finalOutput, 200));
            log.info("CI 任务完成: taskId={}", taskId);
            return 0;

        } catch (ClawException e) {
            log.error("CI 任务失败 API 错误: taskId={}, code={}, msg={}",
                    taskId, e.getErrorCode(), e.getMessage());
            writeEvent(ndjson, "task_error", taskId, "API 错误: " + e.getMessage());
            return 1;
        } catch (Exception e) {
            log.error("CI 任务失败 未预期异常: taskId={}", taskId, e);
            writeEvent(ndjson, "task_error", taskId, "异常: " + e.getMessage());
            return 1;
        }
    }

    // -------------------------------------------------------------------------
    // 私有方法：对话循环
    // -------------------------------------------------------------------------

    private String runConversationLoop(ConversationSession session,
                                        PermissionContext permCtx,
                                        String taskId,
                                        NdjsonWriter ndjson) {
        String lastAssistantText = "";

        for (int round = 0; round < MAX_TOOL_ROUNDS; round++) {
            log.debug("CI 对话轮次: taskId={}, round={}", taskId, round);

            // 超过 token 阈值时自动压缩
            if (sessionCompactor.shouldCompact(session)) {
                log.info("CI 任务触发会话压缩: taskId={}, messageCount={}",
                        taskId, session.getMessages().size());
                CompactionResult cr = sessionCompactor.compact(session);
                session = cr.getCompactedSession();
                writeEvent(ndjson, "session_compacted", taskId,
                        "会话已压缩，移除 " + cr.getRemovedMessageCount() + " 条历史消息");
            }

            MessageRequestDTO request = buildRequest(session);
            StringBuilder textAccumulator = new StringBuilder();
            List<ToolCallInfo> toolCalls = new ArrayList<>();
            final ToolCallInfo[] currentToolRef = {null};

            providerClient.streamMessage(request, event -> {
                if (event == null || event.getType() == null) {
                    return;
                }
                switch (event.getType()) {
                    case "content_block_delta":
                        if ("text_delta".equals(event.getDeltaType())
                                && event.getText() != null) {
                            textAccumulator.append(event.getText());
                        } else if ("input_json_delta".equals(event.getDeltaType())
                                && event.getPartialJson() != null
                                && currentToolRef[0] != null) {
                            currentToolRef[0].jsonAccumulator.append(event.getPartialJson());
                        }
                        break;
                    case "content_block_start":
                        if ("tool_use".equals(event.getContentBlockType())) {
                            ToolCallInfo tc = new ToolCallInfo(
                                    event.getToolName(), event.getToolId());
                            toolCalls.add(tc);
                            currentToolRef[0] = tc;
                            log.info("CI 工具调用开始: taskId={}, tool={}, id={}",
                                    taskId, event.getToolName(), event.getToolId());
                        }
                        break;
                    default:
                        break;
                }
            });

            String assistantText = textAccumulator.toString();
            if (!assistantText.isEmpty()) {
                lastAssistantText = assistantText;
                session.addAssistantMessage(assistantText, 0, 0);
                writeEvent(ndjson, "assistant_text", taskId, truncate(assistantText, 500));
                log.debug("助手文本: taskId={}, text={}", taskId, truncate(assistantText, 100));
            }

            if (toolCalls.isEmpty()) {
                log.debug("无工具调用，CI 对话结束: taskId={}", taskId);
                break;
            }

            // 执行工具
            for (ToolCallInfo tc : toolCalls) {
                JsonNode input = parseJson(tc.jsonAccumulator.toString());
                log.info("CI 执行工具: taskId={}, tool={}, input={}",
                        taskId, tc.name, truncate(input.toString(), 200));

                writeEvent(ndjson, "tool_call", taskId,
                        "调用工具: " + tc.name + " 参数: " + truncate(input.toString(), 100));

                ToolResultDTO result = toolRegistry.dispatch(tc.name, input, permCtx);
                String content = result.isSuccess() ? result.getOutput() : result.getError();

                log.info("CI 工具结果: taskId={}, tool={}, success={}, output={}",
                        taskId, tc.name, result.isSuccess(), truncate(content, 200));

                writeEvent(ndjson, "tool_result", taskId,
                        "工具结果 " + tc.name + ": " + truncate(content, 200));

                SessionDO toolResult = new SessionDO();
                toolResult.setType("user_message");
                toolResult.setSessionId(session.getSessionId());
                toolResult.setContent("[tool_result:" + tc.id + "] "
                        + (content != null ? content : ""));
                toolResult.setTimestamp(java.time.Instant.now().toString());
                session.addRecord(toolResult);
            }
        }

        return lastAssistantText;
    }

    // -------------------------------------------------------------------------
    // 私有工具方法
    // -------------------------------------------------------------------------

    private MessageRequestDTO buildRequest(ConversationSession session) {
        MessageRequestDTO request = new MessageRequestDTO();
        request.setModel(config.getModel());
        request.setMaxTokens(config.getMaxTokens() > 0 ? config.getMaxTokens() : 8096);
        request.setStream(true);
        request.setTools(toolRegistry.getAllSchemas());

        List<MessageDTO> messages = new ArrayList<>();
        for (SessionDO record : session.getMessages()) {
            String role = "user_message".equals(record.getType()) ? "user" : "assistant";
            MessageDTO msg = new MessageDTO();
            msg.setRole(role);
            ContentBlockDTO block = new ContentBlockDTO();
            block.setType("text");
            block.setText(record.getContent());
            msg.setContent(Collections.singletonList(block));
            messages.add(msg);
        }
        request.setMessages(messages);
        return request;
    }

    private JsonNode parseJson(String json) {
        try {
            return objectMapper.readTree(json == null || json.isEmpty() ? "{}" : json);
        } catch (JsonProcessingException e) {
            log.warn("工具参数 JSON 解析失败: {}", e.getMessage());
            return objectMapper.createObjectNode();
        }
    }

    private String truncate(String s, int maxLen) {
        if (s == null) {
            return "(null)";
        }
        return s.length() > maxLen ? s.substring(0, maxLen) + "..." : s;
    }

    private void writeEvent(NdjsonWriter ndjson, String type, String taskId, String message) {
        if (ndjson == null) {
            return;
        }
        try {
            ndjson.writeEvent(type, taskId, message);
        } catch (IOException e) {
            log.warn("写入 NDJSON 事件失败: type={}, reason={}", type, e.getMessage());
        }
    }

    // -------------------------------------------------------------------------
    // 内部类
    // -------------------------------------------------------------------------

    private static class ToolCallInfo {
        final String name;
        final String id;
        final StringBuilder jsonAccumulator = new StringBuilder();

        ToolCallInfo(String name, String id) {
            this.name = name;
            this.id = id;
        }
    }
}
