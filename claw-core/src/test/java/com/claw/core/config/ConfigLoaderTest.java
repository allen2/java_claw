package com.claw.core.config;

import com.claw.core.permission.PermissionMode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

/**
 * ConfigLoader 单元测试：验证三层配置加载与合并逻辑
 */
class ConfigLoaderTest {

    @Test
    void loadsDefaultsWhenNoConfigFile() {
        ConfigLoader loader = new ConfigLoader(null, null, null);
        ClawConfig config = loader.load();
        assertEquals("claude-opus-4-7", config.getModel());
        assertEquals(PermissionMode.READ_ONLY, config.getPermissionMode());
        assertEquals(8096, config.getMaxTokens());
    }

    @Test
    void projectConfigOverridesDefaults(@TempDir Path tempDir) throws IOException {
        Path projectConfig = tempDir.resolve(".claw.json");
        Files.write(projectConfig, ("{\"model\":\"claude-sonnet-4-6\"," +
            "\"permissionMode\":\"WORKSPACE_WRITE\",\"maxTokens\":4096}").getBytes());

        ConfigLoader loader = new ConfigLoader(null, projectConfig.toString(), null);
        ClawConfig config = loader.load();

        assertEquals("claude-sonnet-4-6", config.getModel());
        assertEquals(PermissionMode.WORKSPACE_WRITE, config.getPermissionMode());
        assertEquals(4096, config.getMaxTokens());
    }

    @Test
    void localConfigOverridesProjectConfig(@TempDir Path tempDir) throws IOException {
        Path projectConfig = tempDir.resolve(".claw.json");
        Files.write(projectConfig, "{\"model\":\"claude-sonnet-4-6\"}".getBytes());

        Path localConfig = tempDir.resolve("settings.local.json");
        Files.write(localConfig, "{\"model\":\"claude-haiku-4-5\"}".getBytes());

        ConfigLoader loader = new ConfigLoader(null, projectConfig.toString(),
            localConfig.toString());
        ClawConfig config = loader.load();

        assertEquals("claude-haiku-4-5", config.getModel());
    }

    @Test
    void apiKeyFromEnvVariable(@TempDir Path tempDir) throws IOException {
        // 当配置文件中有 apiKey 时正确读取
        Path projectConfig = tempDir.resolve(".claw.json");
        Files.write(projectConfig, "{\"apiKey\":\"sk-ant-test\"}".getBytes());

        ConfigLoader loader = new ConfigLoader(null, projectConfig.toString(), null);
        ClawConfig config = loader.load();

        assertEquals("sk-ant-test", config.getApiKey());
    }
}
