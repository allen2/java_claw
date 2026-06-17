package com.claw.cli.command;

import com.claw.core.api.provider.ProviderClient;
import com.claw.core.config.ClawConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import picocli.CommandLine.Command;

import java.io.PrintWriter;
import java.util.concurrent.Callable;

/**
 * doctor 子命令：诊断环境配置，输出各组件状态
 *
 * <pre>
 *   claw doctor
 * </pre>
 */
@Command(
        name = "doctor",
        description = "诊断 claw 运行环境，检查 API Key、工具、沙箱状态",
        mixinStandardHelpOptions = true
)
public class DoctorCommand implements Callable<Integer> {

    private static final Logger log = LoggerFactory.getLogger(DoctorCommand.class);

    // ANSI 颜色
    private static final String RESET = "\u001B[0m";
    private static final String GREEN = "\u001B[32m";
    private static final String RED   = "\u001B[31m";
    private static final String YELLOW = "\u001B[33m";

    private final ClawConfig config;
    private final PrintWriter writer;

    public DoctorCommand(ClawConfig config, PrintWriter writer) {
        this.config = config;
        this.writer = writer;
    }

    @Override
    public Integer call() {
        log.info("执行 doctor 命令");
        writer.println("=== claw doctor ===");
        writer.println();

        // 检查 API Key
        boolean apiKeyOk = config.getApiKey() != null && !config.getApiKey().isEmpty();
        printCheck("Anthropic API Key", apiKeyOk,
                apiKeyOk ? "已配置" : "未配置（请设置 ANTHROPIC_API_KEY 环境变量）");

        // 检查 API Base URL
        String baseUrl = config.getBaseUrl() != null ? config.getBaseUrl() : "(默认)";
        printCheck("API Base URL", true, baseUrl);

        // 检查模型
        String model = config.getModel() != null ? config.getModel() : "(未设置)";
        printCheck("模型", config.getModel() != null, model);

        // 检查权限模式
        String permMode = config.getPermissionMode() != null
                ? config.getPermissionMode().name() : "NONE";
        printCheck("权限模式", true, permMode);

        // 检查工作目录
        String workspaceRoot = config.getWorkspaceRoot() != null
                ? config.getWorkspaceRoot() : "(当前目录)";
        printCheck("工作目录", true, workspaceRoot);

        // 检查沙箱可用性
        boolean sandboxAvailable = checkSandboxAvailable();
        printCheck("JNI 沙箱", sandboxAvailable,
                sandboxAvailable ? "libsandbox.so 已加载" : "未加载（非 Linux 或 JNI 库缺失）");

        // 检查 Java 版本
        String javaVersion = System.getProperty("java.version", "未知");
        printCheck("Java 版本", true, javaVersion);

        writer.println();
        writer.println(apiKeyOk ? GREEN + "✓ 基本配置正常" + RESET : YELLOW + "⚠ 请配置 API Key" + RESET);
        writer.flush();

        return apiKeyOk ? 0 : 1;
    }

    // -------------------------------------------------------------------------
    // 私有方法
    // -------------------------------------------------------------------------

    private void printCheck(String label, boolean ok, String detail) {
        String icon = ok ? GREEN + "✓" + RESET : RED + "✗" + RESET;
        writer.printf("  %s %-20s %s%n", icon, label, detail);
        writer.flush();
    }

    private boolean checkSandboxAvailable() {
        try {
            Class<?> nativeSandboxClass = Class.forName("com.claw.sandbox.NativeSandbox");
            Object available = nativeSandboxClass.getField("NATIVE_AVAILABLE").get(null);
            return Boolean.TRUE.equals(available);
        } catch (ClassNotFoundException e) {
            log.debug("claw-sandbox 模块未在 classpath 中");
            return false;
        } catch (Exception e) {
            log.debug("检查沙箱可用性异常: {}", e.getMessage());
            return false;
        }
    }
}
