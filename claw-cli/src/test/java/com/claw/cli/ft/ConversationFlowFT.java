package com.claw.cli.ft;

import com.claw.cli.command.PromptCommand;
import com.claw.core.api.dto.StreamEventDTO;
import com.claw.core.api.provider.ProviderClient;
import com.claw.core.config.ClawConfig;
import com.claw.core.permission.PermissionEnforcer;
import com.claw.core.permission.PermissionMode;
import com.claw.core.session.SessionStore;
import com.claw.tools.ToolRegistry;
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
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * FT: 纯文本对话全链路测试
 * 使用 mock ProviderClient，验证 PromptCommand 的输出、会话保存、多事件拼接
 */
@ExtendWith(MockitoExtension.class)
class ConversationFlowFT {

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
        config.setPermissionMode(PermissionMode.READ_ONLY);
        config.setModel("claude-opus-4-7");
        config.setWorkspaceRoot(tempDir.toString());

        out = new StringWriter();
        writer = new PrintWriter(out);

        when(toolRegistry.getAllSchemas()).thenReturn(Collections.emptyList());
    }

    /**
     * FT-CONV-01: 多段 text_delta 拼接后完整输出，退出码为 0
     */
    @Test
    void multipleTextDeltasConcatenatedAndFlushed() {
        doAnswer(inv -> {
            @SuppressWarnings("unchecked")
            Consumer<StreamEventDTO> handler = inv.getArgument(1);
            emitTextDelta(handler, "你好，");
            emitTextDelta(handler, "我是");
            emitTextDelta(handler, "助手。");
            emitMessageStop(handler);
            return null;
        }).when(providerClient).streamMessage(any(), any());

        PromptCommand cmd = buildCommand();
        cmd.prompt = "你能做什么？";
        int exitCode = cmd.call();

        assertEquals(0, exitCode, "退出码应为 0");
        String output = out.toString();
        assertTrue(output.contains("你好，"), "应含第一段文本");
        assertTrue(output.contains("我是"), "应含第二段文本");
        assertTrue(output.contains("助手。"), "应含第三段文本");
    }

    /**
     * FT-CONV-02: 会话在对话结束后被保存
     */
    @Test
    void sessionSavedAfterConversation() {
        doAnswer(inv -> {
            @SuppressWarnings("unchecked")
            Consumer<StreamEventDTO> handler = inv.getArgument(1);
            emitTextDelta(handler, "回复内容");
            emitMessageStop(handler);
            return null;
        }).when(providerClient).streamMessage(any(), any());

        PromptCommand cmd = buildCommand();
        cmd.prompt = "测试";
        cmd.call();

        // 验证 sessionStore.save() 被调用一次
        verify(sessionStore, times(1)).save(any());
    }

    /**
     * FT-CONV-03: provider 无事件（空响应）时，会话也能正常结束，退出码 0
     */
    @Test
    void emptyResponseCompletesNormally() {
        doAnswer(inv -> null).when(providerClient).streamMessage(any(), any());

        PromptCommand cmd = buildCommand();
        cmd.prompt = "空响应测试";
        int exitCode = cmd.call();

        assertEquals(0, exitCode);
        verify(sessionStore, times(1)).save(any());
    }

    /**
     * FT-CONV-04: message_delta 事件中的 outputTokens 被正确记录（不抛异常）
     */
    @Test
    void messageDeltaWithTokensHandledGracefully() {
        doAnswer(inv -> {
            @SuppressWarnings("unchecked")
            Consumer<StreamEventDTO> handler = inv.getArgument(1);
            emitTextDelta(handler, "内容文本");

            StreamEventDTO delta = new StreamEventDTO();
            delta.setType("message_delta");
            delta.setOutputTokens(42);
            delta.setStopReason("end_turn");
            handler.accept(delta);

            emitMessageStop(handler);
            return null;
        }).when(providerClient).streamMessage(any(), any());

        PromptCommand cmd = buildCommand();
        cmd.prompt = "token 测试";
        int exitCode = cmd.call();

        assertEquals(0, exitCode);
        assertTrue(out.toString().contains("内容文本"));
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
        StreamEventDTO event = new StreamEventDTO();
        event.setType("content_block_delta");
        event.setDeltaType("text_delta");
        event.setText(text);
        handler.accept(event);
    }

    private void emitMessageStop(Consumer<StreamEventDTO> handler) {
        StreamEventDTO stop = new StreamEventDTO();
        stop.setType("message_stop");
        handler.accept(stop);
    }
}
