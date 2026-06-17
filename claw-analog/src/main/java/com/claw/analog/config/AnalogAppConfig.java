package com.claw.analog.config;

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
 * claw-analog Spring 配置类
 * 将需要参数化构造的 Bean 注册到 Spring 容器
 * 避免在 ClawAnalogApplication 中定义 @Bean 导致的循环依赖
 */
@Configuration
public class AnalogAppConfig {

    private static final Logger log = LoggerFactory.getLogger(AnalogAppConfig.class);

    @Bean
    public ConfigLoader configLoader() {
        return new ConfigLoader(null, null, null);
    }

    @Bean
    public ClawConfig clawConfig(ConfigLoader configLoader) {
        ClawConfig config = configLoader.load();
        log.info("配置已加载: model={}, permissionMode={}", config.getModel(),
                config.getPermissionMode());
        return config;
    }

    @Bean
    public SessionStore sessionStore() {
        String sessionsDir = System.getProperty("user.home") + "/.claw/sessions";
        log.info("会话存储目录: {}", sessionsDir);
        return new SessionStore(sessionsDir);
    }

    @Bean
    @Primary
    public ProviderClient providerClient(ClawConfig config, SseStreamParser sseStreamParser) {
        log.info("注册 AnthropicProvider 作为主 ProviderClient");
        return new AnthropicProvider(config, sseStreamParser);
    }

    @Bean
    public SessionCompactor sessionCompactor() {
        log.info("注册 SessionCompactor（默认配置）");
        return new SessionCompactor();
    }

    @Bean
    public String workspaceRoot(ClawConfig config) {
        String root = config.getWorkspaceRoot() != null
                ? config.getWorkspaceRoot()
                : System.getProperty("user.dir");
        log.info("工作目录: {}", root);
        return root;
    }
}
