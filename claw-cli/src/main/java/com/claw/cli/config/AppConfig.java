package com.claw.cli.config;

import com.claw.core.api.provider.AnthropicProvider;
import com.claw.core.api.provider.ProviderClient;
import com.claw.core.api.provider.SseStreamParser;
import com.claw.core.config.ClawConfig;
import com.claw.core.config.ConfigLoader;
import com.claw.core.session.SessionCompactor;
import com.claw.core.session.SessionStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

/**
 * claw-cli Spring 配置类
 * 负责将需要参数化构造的 Bean 注册到 Spring 容器
 * 显式注册 ProviderClient，避免 AnthropicProvider/OpenAiCompatProvider 歧义
 */
@Configuration
public class AppConfig {

    private static final Logger log = LoggerFactory.getLogger(AppConfig.class);

    /**
     * 配置加载器：使用默认三层配置路径
     */
    @Bean
    public ConfigLoader configLoader() {
        return new ConfigLoader(null, null, null);
    }

    /**
     * 应用配置：从配置文件加载
     */
    @Bean
    public ClawConfig clawConfig(ConfigLoader configLoader) {
        ClawConfig config = configLoader.load();
        log.info("配置已加载: model={}, permissionMode={}", config.getModel(),
                config.getPermissionMode());
        return config;
    }

    /**
     * 会话存储：保存到 ~/.claw/sessions/ 目录
     */
    @Bean
    public SessionStore sessionStore() {
        String sessionsDir = System.getProperty("user.home") + "/.claw/sessions";
        log.info("会话存储目录: {}", sessionsDir);
        return new SessionStore(sessionsDir);
    }

    /**
     * 显式注册 ProviderClient（使用 Anthropic 实现）
     * 避免 AnthropicProvider 和 OpenAiCompatProvider 的 @Component 歧义
     */
    @Bean
    @Primary
    public ProviderClient providerClient(ClawConfig config, SseStreamParser sseStreamParser) {
        log.info("注册 AnthropicProvider 作为主 ProviderClient");
        return new AnthropicProvider(config, sseStreamParser);
    }

    /**
     * 会话压缩器：使用默认配置（保留 4 条，阈值 10000 token）
     */
    @Bean
    public SessionCompactor sessionCompactor() {
        log.info("注册 SessionCompactor（默认配置）");
        return new SessionCompactor();
    }

    /**
     * 工作目录字符串 Bean（供 ReadFileTool/WriteFileTool 注入 workspaceRoot 参数）
     */
    @Bean
    public String workspaceRoot(ClawConfig config) {
        String root = config.getWorkspaceRoot() != null
                ? config.getWorkspaceRoot()
                : System.getProperty("user.dir");
        log.info("工作目录: {}", root);
        return root;
    }
}
