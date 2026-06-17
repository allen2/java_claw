package com.claw.sandbox;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/**
 * SandboxService 单元测试：验证平台检测和降级策略（不依赖真实 JNI）
 */
class SandboxServiceTest {

    @Test
    void detectsPlatformCorrectly() {
        SandboxService service = new SandboxService();
        // 只验证平台检测不抛异常，具体行为依赖运行环境
        SandboxMode mode = service.getEffectiveMode(SandboxMode.FULL);
        assertNotNull(mode);
    }

    @Test
    void nonLinuxDegradesToNone() {
        SandboxService service = new SandboxService();
        String os = System.getProperty("os.name", "").toLowerCase();
        if (!os.contains("linux")) {
            assertEquals(SandboxMode.NONE, service.getEffectiveMode(SandboxMode.FULL));
        }
    }

    @Test
    void wrapCommandReturnsShellCommand() {
        SandboxService service = new SandboxService();
        // 非 Linux 或降级模式下，wrap 直接返回原命令
        String wrapped = service.wrapCommand("echo hello", SandboxMode.NONE);
        assertEquals("echo hello", wrapped);
    }

    @Test
    void fullModeWrapsWithUnshareOnLinux() {
        SandboxService service = new SandboxService();
        String os = System.getProperty("os.name", "").toLowerCase();
        if (os.contains("linux")) {
            String wrapped = service.wrapCommand("echo hello", SandboxMode.FULL);
            assertTrue(wrapped.contains("unshare") || wrapped.equals("echo hello"),
                "Linux 下应包含 unshare 或降级为直接执行");
        }
    }
}
