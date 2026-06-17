package com.claw.core.config;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Paths;

/**
 * 配置加载器：按 user → project → local 优先级合并三层配置
 * local 优先级最高，可覆盖 project 和 user 的配置
 */
@Component
public class ConfigLoader {

    private static final Logger log = LoggerFactory.getLogger(ConfigLoader.class);

    private static final String DEFAULT_USER_CONFIG =
        System.getProperty("user.home") + "/.claw/config.json";
    private static final String DEFAULT_PROJECT_CONFIG = ".claw.json";
    private static final String DEFAULT_LOCAL_CONFIG = ".claw/settings.local.json";

    private final String userConfigPath;
    private final String projectConfigPath;
    private final String localConfigPath;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public ConfigLoader(String userConfigPath, String projectConfigPath,
                        String localConfigPath) {
        this.userConfigPath = userConfigPath != null ? userConfigPath : DEFAULT_USER_CONFIG;
        this.projectConfigPath = projectConfigPath != null
            ? projectConfigPath : DEFAULT_PROJECT_CONFIG;
        this.localConfigPath = localConfigPath != null ? localConfigPath : DEFAULT_LOCAL_CONFIG;
    }

    /**
     * 加载并合并三层配置，返回最终有效配置
     *
     * @return 合并后的 ClawConfig
     */
    public ClawConfig load() {
        log.info("加载配置文件: user={}, project={}, local={}",
            userConfigPath, projectConfigPath, localConfigPath);

        // 从默认值开始
        ObjectNode merged = objectMapper.createObjectNode();

        // 依次叠加各层配置（后者覆盖前者）
        mergeFile(merged, userConfigPath);
        mergeFile(merged, projectConfigPath);
        mergeFile(merged, localConfigPath);

        // 环境变量优先级最高：ANTHROPIC_API_KEY 覆盖配置文件中的 apiKey
        String envApiKey = System.getenv("ANTHROPIC_API_KEY");
        if (envApiKey != null && !envApiKey.isEmpty()) {
            log.debug("使用环境变量 ANTHROPIC_API_KEY");
            merged.put("apiKey", envApiKey);
        }

        String envBaseUrl = System.getenv("ANTHROPIC_BASE_URL");
        if (envBaseUrl != null && !envBaseUrl.isEmpty()) {
            log.debug("使用环境变量 ANTHROPIC_BASE_URL: {}", envBaseUrl);
            merged.put("baseUrl", envBaseUrl);
        }

        String envModel = System.getenv("CLAW_MODEL");
        if (envModel != null && !envModel.isEmpty()) {
            log.debug("使用环境变量 CLAW_MODEL: {}", envModel);
            merged.put("model", envModel);
        }

        try {
            ClawConfig config = objectMapper.treeToValue(merged, ClawConfig.class);
            log.info("配置加载完成: model={}, permissionMode={}",
                config.getModel(), config.getPermissionMode());
            return config;
        } catch (IOException e) {
            log.warn("配置反序列化失败，使用默认值: {}", e.getMessage());
            return new ClawConfig();
        }
    }

    /**
     * 将指定路径的 JSON 文件内容合并到 target 节点中
     */
    private void mergeFile(ObjectNode target, String path) {
        if (path == null) {
            return;
        }
        File file = new File(path);
        if (!file.exists()) {
            log.debug("配置文件不存在，跳过: {}", path);
            return;
        }
        try {
            byte[] bytes = Files.readAllBytes(Paths.get(path));
            JsonNode node = objectMapper.readTree(bytes);
            if (node.isObject()) {
                target.setAll((ObjectNode) node);
                log.debug("已合并配置文件: {}", path);
            }
        } catch (IOException e) {
            log.warn("读取配置文件失败: {}, 原因: {}", path, e.getMessage());
        }
    }
}
