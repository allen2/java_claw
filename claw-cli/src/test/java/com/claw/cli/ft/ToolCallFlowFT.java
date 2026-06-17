package com.claw.cli.ft;

import com.claw.cli.command.PromptCommand;
import com.claw.core.api.dto.StreamEventDTO;
import com.claw.core.api.provider.ProviderClient;
import com.claw.core.config.ClawConfig;
import com.claw.core.permission.PermissionEnforcer;
import com.claw.core.permission.PermissionMode;
import com.claw.core.session.SessionStore;
import com.claw.tools.ToolRegistry;
import com.claw.tools.ToolResultDTO;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Path;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * FT: 工具调用全链路测试
 * 第一轮：provider 返回工具调用事件 → ToolRegistry 派发 → 结果注入会话
 * 第二轮：provider 返回文本响应 → 对话结束
 */
@ExtendWith(MockitoExtension.class)
class ToolCallFlowFT {

    @Mock
    private ProviderClient providerClient;

    @Mock
    private ToolRegistry toolRegistry;

    @Mock
    private SessionStore sessionStore;

    @Mock
    private PermissionEnforcer permissionEnforcer;

    @TempDir
    Path tempDir;

    private ClawConfig config;
    private StringWriter out;
    private PrintWriter writer;

    @BeforeEach
    void setUp() {
        config = new ClawConfig();
        config.setPermissionMode(PermissionMode.FULL_ACCESS);
        config.setModel("claude-opus-4-7");
        config.setWorkspaceRoot(tempDir.toString());

        out = new StringWriter();
        writer = new PrintWriter(out);

        when(toolRegistry.getAllSchemas()).thenReturn(Collections.emptyList());
    }

    /**
     * FT-TOOL-01: 工具调用一次后继续文本响应，整个流程正常结束
     */
    @Test
    void singleToolCallRoundTripCompletes() {
        // 第一轮：返回 bash 工具调用事件
        // 第二轮：返回文本
        AtomicInteger round = new AtomicInteger(0);
        doAnswer(inv -> {
            @SuppressWarnings("unchecked")
            Consumer<StreamEventDTO> handler = inv.getArgument(1);
            if (round.getAndIncrement() == 0) {
                emitToolStart(handler, "bash", "tool-id-001");
                emitJsonDelta(handler, "{\"command\":\"echo hello\"}");
                emitContentBlockStop(handler);
                emitMessageStop(handler);
            } else {
                emitTextDelta(handler, "工具执行完成。");
                emitMessageStop(handler);
            }
            return null;
        }).when(providerClient).streamMessage(any(), any());

        // ToolRegistry 返回成功结果
        ToolResultDTO successResult = ToolResultDTO.ok("hello");
        when(toolRegistry.dispatch(eq("bash"), any(JsonNode.class), any()))
                .thenReturn(successResult);

        PromptCommand cmd = buildCommand();
        cmd.prompt = "请执行 echo hello";
        int exitCode = cmd.call();

        assertEquals(0, exitCode, "退出码应为 0");
        // 验证工具被派发
        verify(toolRegistry, times(1)).dispatch(eq("bash"), any(JsonNode.class), any());
        // 验证最终文本输出
        assertTrue(out.toString().contains("工具执行完成。"), "最终文本应在输出中");
        // 验证会话被保存
        verify(sessionStore, times(1)).save(any());
    }

    /**
     * FT-TOOL-02: 工具返回失败结果，流程仍正常继续（第二轮不再有工具调用）
     */
    @Test
    void toolFailureResultContinuesConversation() {
        AtomicInteger round = new AtomicInteger(0);
        doAnswer(inv -> {
            @SuppressWarnings("unchecked")
            Consumer<StreamEventDTO> handler = inv.getArgument(1);
            if (round.getAndIncrement() == 0) {
                emitToolStart(handler, "bash", "tool-id-002");
                emitJsonDelta(handler, "{\"command\":\"bad_cmd\"}");
                emitContentBlockStop(handler);
                emitMessageStop(handler);
            } else {
                emitTextDelta(handler, "命令执行失败，请检查。");
                emitMessageStop(handler);
            }
            return null;
        }).when(providerClient).streamMessage(any(), any());

        ToolResultDTO failResult = ToolResultDTO.fail("命令未找到: bad_cmd");
        when(toolRegistry.dispatch(eq("bash"), any(JsonNode.class), any()))
                .thenReturn(failResult);

        PromptCommand cmd = buildCommand();
        cmd.prompt = "执行坏命令";
        int exitCode = cmd.call();

        assertEquals(0, exitCode, "即使工具失败，命令整体应成功退出");
        verify(toolRegistry, times(1)).dispatch(eq("bash"), any(JsonNode.class), any());
    }

    /**
     * FT-TOOL-03: JSON 分段传输（多个 input_json_delta），最终拼接正确
     */
    @Test
    void fragmentedJsonDeltaAssembledCorrectly() {
        AtomicInteger round = new AtomicInteger(0);
        doAnswer(inv -> {
            @SuppressWarnings("unchecked")
            Consumer<StreamEventDTO> handler = inv.getArgument(1);
            if (round.getAndIncrement() == 0) {
                emitToolStart(handler, "bash", "tool-id-003");
                // 分三段传输 JSON
                emitJsonDelta(handler, "{\"comm");
                emitJsonDelta(handler, "and\":\"ec");
                emitJsonDelta(handler, "ho world\"}");
                emitContentBlockStop(handler);
                emitMessageStop(handler);
            } else {
                emitMessageStop(handler);
            }
            return null;
        }).when(providerClient).streamMessage(any(), any());

        when(toolRegistry.dispatch(eq("bash"), any(JsonNode.class), any()))
                .thenReturn(ToolResultDTO.ok("world"));

        PromptCommand cmd = buildCommand();
        cmd.prompt = "echo world";
        cmd.call();

        // 验证工具被正常派发（JSON 被正确拼接）
        verify(toolRegistry, times(1)).dispatch(eq("bash"), any(JsonNode.class), any());
    }

    /**
     * FT-TOOL-04: provider 在工具调用前先输出文本，再调用工具，整体流程正确
     */
    @Test
    void textBeforeToolCallHandledCorrectly() {
        AtomicInteger round = new AtomicInteger(0);
        doAnswer(inv -> {
            @SuppressWarnings("unchecked")
            Consumer<StreamEventDTO> handler = inv.getArgument(1);
            if (round.getAndIncrement() == 0) {
                // 先发文本
                emitTextDelta(handler, "我来帮你执行命令：");
                // 再发工具调用
                emitToolStart(handler, "bash", "tool-id-004");
                emitJsonDelta(handler, "{\"command\":\"ls\"}");
                emitContentBlockStop(handler);
                emitMessageStop(handler);
            } else {
                emitTextDelta(handler, "目录列表如上。");
                emitMessageStop(handler);
            }
            return null;
        }).when(providerClient).streamMessage(any(), any());

        when(toolRegistry.dispatch(eq("bash"), any(JsonNode.class), any()))
                .thenReturn(ToolResultDTO.ok("file1.txt\nfile2.txt"));

        PromptCommand cmd = buildCommand();
        cmd.prompt = "列出文件";
        int exitCode = cmd.call();

        assertEquals(0, exitCode);
        String output = out.toString();
        assertTrue(output.contains("我来帮你执行命令："), "工具调用前的文本应在输出中");
        assertTrue(output.contains("目录列表如上。"), "工具调用后的文本应在输出中");
    }

    // -------------------------------------------------------------------------
    // 辅助方法
    // -------------------------------------------------------------------------

    private PromptCommand buildCommand() {
        return new PromptCommand(
                providerClient, toolRegistry, sessionStore,
                permissionEnforcer, config, writer);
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
