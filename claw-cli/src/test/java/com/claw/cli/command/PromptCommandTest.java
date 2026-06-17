package com.claw.cli.command;

import com.claw.core.api.dto.StreamEventDTO;
import com.claw.core.api.provider.ProviderClient;
import com.claw.core.config.ClawConfig;
import com.claw.core.exception.ClawException;
import com.claw.core.permission.PermissionEnforcer;
import com.claw.core.permission.PermissionMode;
import com.claw.core.session.SessionStore;
import com.claw.tools.ToolRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;

/**
 * PromptCommand 单元测试
 * 验证流式输出和异常降级行为
 */
@ExtendWith(MockitoExtension.class)
class PromptCommandTest {

    @Mock
    private ProviderClient providerClient;

    @Mock
    private ToolRegistry toolRegistry;

    @Mock
    private SessionStore sessionStore;

    @Mock
    private PermissionEnforcer permissionEnforcer;

    private ClawConfig config;
    private StringWriter stringWriter;
    private PrintWriter printWriter;

    @BeforeEach
    void setUp() {
        config = new ClawConfig();
        config.setPermissionMode(PermissionMode.READ_ONLY);
        config.setModel("claude-opus-4-7");
        stringWriter = new StringWriter();
        printWriter = new PrintWriter(stringWriter);
    }

    /**
     * 验证：流式事件正确输出到 stdout，退出码 = 0
     */
    @Test
    void callStreamsOutputAndReturnsZero() {
        // 模拟 provider 推送一个文本事件
        doAnswer(invocation -> {
            @SuppressWarnings("unchecked")
            Consumer<StreamEventDTO> handler = invocation.getArgument(1);
            StreamEventDTO event = new StreamEventDTO();
            event.setType("content_block_delta");
            event.setDeltaType("text_delta");
            event.setText("Hello, world!");
            handler.accept(event);
            return null;
        }).when(providerClient).streamMessage(any(), any());

        PromptCommand cmd = new PromptCommand(
                providerClient, toolRegistry, sessionStore,
                permissionEnforcer, config, printWriter);
        cmd.prompt = "test prompt";

        int exitCode = cmd.call();

        assertEquals(0, exitCode);
        String output = stringWriter.toString();
        // 至少包含模型输出的文本
        assertEquals(true, output.contains("Hello, world!"));
    }

    /**
     * 验证：ClawException 时退出码 = 1，且错误信息输出
     */
    @Test
    void callReturnsOneOnClawException() {
        doThrow(new ClawException("API_ERROR", "连接失败"))
                .when(providerClient).streamMessage(any(), any());

        PromptCommand cmd = new PromptCommand(
                providerClient, toolRegistry, sessionStore,
                permissionEnforcer, config, printWriter);
        cmd.prompt = "test prompt";

        int exitCode = cmd.call();

        assertEquals(1, exitCode);
        String output = stringWriter.toString();
        assertEquals(true, output.contains("连接失败"));
    }
}
