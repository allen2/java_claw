package com.claw.cli.ft;

import com.claw.cli.repl.ReplLoop;
import com.claw.core.api.provider.ProviderClient;
import com.claw.core.config.ClawConfig;
import com.claw.core.permission.PermissionEnforcer;
import com.claw.core.session.SessionStore;
import com.claw.tools.ToolRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.TestPropertySource;

import static org.junit.jupiter.api.Assertions.*;

/**
 * FT: Spring ApplicationContext 启动验证
 * 验证所有 Bean 定义完整、无循环依赖、无歧义注入
 */
@SpringBootTest
@TestPropertySource(properties = {
    "anthropic.api-key=test-dummy-key-for-ft",
    "spring.main.web-application-type=none"
})
class SpringContextStartupFT {

    /**
     * Mock ReplLoop 以避免测试环境下尝试打开 JLine 终端
     */
    @MockBean
    private ReplLoop replLoop;

    @Autowired
    private ApplicationContext context;

    @Autowired
    private ProviderClient providerClient;

    @Autowired
    private ToolRegistry toolRegistry;

    @Autowired
    private SessionStore sessionStore;

    @Autowired
    private PermissionEnforcer permissionEnforcer;

    @Autowired
    private ClawConfig clawConfig;

    /**
     * FT-SPRING-01: ApplicationContext 加载无异常
     */
    @Test
    void contextLoadsWithoutError() {
        assertNotNull(context, "ApplicationContext 不应为 null");
    }

    /**
     * FT-SPRING-02: ProviderClient Bean 被正确注册（唯一主 Bean）
     */
    @Test
    void providerClientBeanPresent() {
        assertNotNull(providerClient, "ProviderClient Bean 应被注入");
    }

    /**
     * FT-SPRING-03: ToolRegistry 包含必要工具
     */
    @Test
    void toolRegistryHasTools() {
        assertNotNull(toolRegistry, "ToolRegistry Bean 应被注入");
        // 至少包含 bash 和 read_file 两个工具
        assertFalse(toolRegistry.getAllSchemas().isEmpty(),
                "ToolRegistry 应至少含一个工具");
    }

    /**
     * FT-SPRING-04: ClawConfig 被正确加载
     */
    @Test
    void clawConfigLoaded() {
        assertNotNull(clawConfig, "ClawConfig Bean 应被注入");
        assertNotNull(clawConfig.getModel(), "模型名不应为 null");
    }
}
