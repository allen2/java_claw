package com.claw.cli.command;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

import java.io.File;
import java.io.IOException;
import java.io.PrintWriter;
import java.util.concurrent.Callable;

/**
 * init 子命令：在当前目录创建 .claw/config.json 配置文件
 *
 * <pre>
 *   claw init
 *   claw init --model claude-opus-4-7 --permission FULL_ACCESS
 * </pre>
 */
@Command(
        name = "init",
        description = "在当前目录初始化 .claw/config.json 配置文件",
        mixinStandardHelpOptions = true
)
public class InitCommand implements Callable<Integer> {

    private static final Logger log = LoggerFactory.getLogger(InitCommand.class);

    // ANSI 颜色
    private static final String RESET = "\u001B[0m";
    private static final String GREEN = "\u001B[32m";
    private static final String YELLOW = "\u001B[33m";

    @Option(names = {"--model", "-m"}, description = "Claude 模型名称", defaultValue = "claude-opus-4-7")
    private String model;

    @Option(names = {"--permission", "-p"},
            description = "权限模式: NONE, WORKSPACE_WRITE, FULL_ACCESS",
            defaultValue = "READ_ONLY")
    private String permission;

    @Option(names = {"--force", "-f"}, description = "强制覆盖已有配置", defaultValue = "false")
    private boolean force;

    private final PrintWriter writer;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public InitCommand(PrintWriter writer) {
        this.writer = writer;
    }

    @Override
    public Integer call() {
        log.info("执行 init 命令: model={}, permission={}", model, permission);

        File clawDir = new File(".claw");
        File configFile = new File(clawDir, "config.json");

        // 检查已有配置
        if (configFile.exists() && !force) {
            writer.println(YELLOW + "⚠ .claw/config.json 已存在，使用 --force 覆盖" + RESET);
            writer.flush();
            return 1;
        }

        // 创建 .claw 目录
        if (!clawDir.exists() && !clawDir.mkdirs()) {
            writer.println("[错误] 无法创建 .claw 目录");
            writer.flush();
            log.error("创建 .claw 目录失败");
            return 1;
        }

        // 构建配置内容
        ObjectNode configNode = objectMapper.createObjectNode();
        configNode.put("model", model);
        configNode.put("permissionMode", permission);
        configNode.put("maxTokens", 8096);

        try {
            objectMapper.writerWithDefaultPrettyPrinter().writeValue(configFile, configNode);
            writer.println(GREEN + "✓ 已创建 .claw/config.json" + RESET);
            writer.println();
            writer.println("配置内容：");
            writer.println("  model       : " + model);
            writer.println("  permission  : " + permission);
            writer.println("  maxTokens   : 8096");
            writer.println();
            writer.println("提示：设置 ANTHROPIC_API_KEY 环境变量以使用 API");
            writer.flush();
            log.info("配置文件已创建: {}", configFile.getAbsolutePath());
            return 0;
        } catch (IOException e) {
            writer.println("[错误] 写入配置文件失败: " + e.getMessage());
            writer.flush();
            log.error("写入配置文件失败", e);
            return 1;
        }
    }
}
