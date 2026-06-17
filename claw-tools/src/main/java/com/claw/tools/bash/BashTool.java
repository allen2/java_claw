package com.claw.tools.bash;

import com.claw.core.api.dto.ToolDefinitionDTO;
import com.claw.core.permission.PermissionContext;
import com.claw.core.permission.PermissionEnforcer;
import com.claw.tools.ClawTool;
import com.claw.tools.ToolResultDTO;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.*;

/**
 * Bash 命令执行工具：在受控环境中执行 shell 命令
 * 执行流程：权限检查 → 破坏性命令验证 → ProcessBuilder 执行
 */
@Component
public class BashTool implements ClawTool {

    private static final Logger log = LoggerFactory.getLogger(BashTool.class);
    private static final int DEFAULT_TIMEOUT_SECONDS = 30;
    private static final int MAX_OUTPUT_CHARS = 100_000; // 输出截断限制

    private final PermissionEnforcer enforcer;
    private final BashValidator validator;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public BashTool(PermissionEnforcer enforcer, BashValidator validator) {
        this.enforcer = enforcer;
        this.validator = validator;
    }

    @Override
    public String getName() {
        return "bash";
    }

    @Override
    public ToolDefinitionDTO getSchema() {
        try {
            JsonNode schema = objectMapper.readTree(
                "{\"type\":\"object\",\"properties\":{" +
                "\"command\":{\"type\":\"string\",\"description\":\"要执行的 shell 命令\"}," +
                "\"timeout\":{\"type\":\"integer\"," +
                "\"description\":\"超时秒数，默认 30\"}}" +
                ",\"required\":[\"command\"]}");
            return new ToolDefinitionDTO("bash", "在工作空间中执行 shell 命令", schema);
        } catch (Exception e) {
            throw new RuntimeException("Schema 解析失败", e);
        }
    }

    @Override
    public ToolResultDTO execute(JsonNode input, PermissionContext ctx) {
        String command = input.path("command").asText();
        int timeoutSeconds = input.has("timeout")
            ? input.path("timeout").asInt() : DEFAULT_TIMEOUT_SECONDS;

        log.info("执行 bash 命令: command={}, timeout={}s", command, timeoutSeconds);

        // Step 1: 权限检查
        try {
            enforcer.checkBash(ctx);
        } catch (com.claw.core.exception.PermissionDeniedException e) {
            return ToolResultDTO.fail(e.getMessage());
        }

        // Step 2: 破坏性命令验证（记录警告，不阻止）
        BashValidator.ValidationResult validation = validator.validate(command);
        List<String> warnings = validation.getWarnings();
        if (!warnings.isEmpty()) {
            log.warn("bash 命令有风险警告: {}", warnings);
        }

        // Step 3: 执行命令
        return runCommand(command, timeoutSeconds, ctx.getWorkspaceRoot());
    }

    /**
     * 使用 ProcessBuilder 执行命令，stdout/stderr 分线程读取防死锁
     */
    private ToolResultDTO runCommand(String command, int timeoutSeconds, String workingDir) {
        // 根据平台选择 shell
        String shell = System.getProperty("os.name").toLowerCase().contains("win")
            ? "cmd.exe" : "/bin/bash";
        String shellFlag = shell.contains("cmd") ? "/c" : "-c";

        ProcessBuilder pb = new ProcessBuilder(shell, shellFlag, command);
        pb.directory(new File(workingDir));
        pb.redirectErrorStream(false);

        Process process;
        try {
            process = pb.start();
        } catch (IOException e) {
            return ToolResultDTO.fail("无法启动进程: " + e.getMessage());
        }

        // 分线程读取 stdout 和 stderr，避免缓冲区满导致死锁
        ExecutorService executor = Executors.newFixedThreadPool(2);
        Future<String> stdoutFuture = executor.submit(
            () -> readStream(process.getInputStream()));
        Future<String> stderrFuture = executor.submit(
            () -> readStream(process.getErrorStream()));

        boolean finished;
        try {
            finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            process.destroyForcibly();
            executor.shutdownNow();
            return ToolResultDTO.fail("命令执行被中断");
        }

        if (!finished) {
            log.warn("bash 命令超时（{}s），强制终止: {}", timeoutSeconds, command);
            process.destroyForcibly();
            executor.shutdownNow();
            return ToolResultDTO.fail("命令执行超时（" + timeoutSeconds + "s）");
        }

        String stdout = "";
        String stderr = "";
        try {
            stdout = stdoutFuture.get(5, TimeUnit.SECONDS);
            stderr = stderrFuture.get(5, TimeUnit.SECONDS);
        } catch (Exception e) {
            log.warn("读取命令输出失败: {}", e.getMessage());
        }
        executor.shutdown();

        int exitCode = process.exitValue();
        log.info("bash 命令完成: exitCode={}, stdoutLen={}", exitCode, stdout.length());

        // 组合输出
        StringBuilder output = new StringBuilder();
        if (!stdout.isEmpty()) {
            output.append(stdout);
        }
        if (!stderr.isEmpty()) {
            if (output.length() > 0) {
                output.append("\n[stderr]\n");
            }
            output.append(stderr);
        }

        String result = output.toString();
        if (result.length() > MAX_OUTPUT_CHARS) {
            result = result.substring(0, MAX_OUTPUT_CHARS) + "\n[输出已截断...]";
        }

        if (exitCode == 0) {
            return ToolResultDTO.ok(result);
        } else {
            return ToolResultDTO.fail("命令退出码 " + exitCode + ":\n" + result);
        }
    }

    private String readStream(InputStream stream) {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String line;
            // 检查线程中断标志，响应 shutdownNow()
            while (!Thread.currentThread().isInterrupted()
                    && (line = reader.readLine()) != null) {
                sb.append(line).append("\n");
            }
        } catch (IOException e) {
            log.debug("读取流时出现 IO 异常（进程已终止或被中断）: {}", e.getMessage());
        }
        return sb.toString();
    }
}
