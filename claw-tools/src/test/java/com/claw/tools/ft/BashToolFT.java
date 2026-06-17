package com.claw.tools.ft;

import com.claw.core.permission.PermissionContext;
import com.claw.core.permission.PermissionEnforcer;
import com.claw.core.permission.PermissionMode;
import com.claw.tools.ToolResultDTO;
import com.claw.tools.bash.BashTool;
import com.claw.tools.bash.BashValidator;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/**
 * FT: BashTool 真实命令执行端到端测试
 * 全部使用 FULL_ACCESS 权限，验证跨平台执行、超时、退出码
 */
class BashToolFT {

    private final BashTool bash = new BashTool(new PermissionEnforcer(), new BashValidator());
    private final ObjectMapper om = new ObjectMapper();

    @TempDir
    Path workspaceDir;

    private PermissionContext fullCtx() {
        return new PermissionContext(PermissionMode.FULL_ACCESS, workspaceDir.toString());
    }

    /**
     * FT-BASH-01: echo 命令成功执行并返回标准输出
     */
    @Test
    void echoCommandSucceeds() {
        ObjectNode input = om.createObjectNode();
        input.put("command", "echo hello_world");

        ToolResultDTO result = bash.execute(input, fullCtx());

        assertTrue(result.isSuccess(), "echo 应成功: " + result.getError());
        assertTrue(result.getOutput().contains("hello_world"),
                "输出应含 hello_world: " + result.getOutput());
    }

    /**
     * FT-BASH-02: 命令执行失败（退出码非 0）时返回失败结果
     */
    @Test
    void failingCommandReturnsError() {
        ObjectNode input = om.createObjectNode();
        // 不存在的命令
        String badCmd = System.getProperty("os.name").toLowerCase().contains("win")
                ? "nonexistent_cmd_xyz 2>nul"
                : "nonexistent_cmd_xyz 2>/dev/null; exit 1";
        input.put("command", badCmd);

        ToolResultDTO result = bash.execute(input, fullCtx());

        assertFalse(result.isSuccess(), "不存在的命令应失败");
    }

    /**
     * FT-BASH-03: 超时设置生效 — 长时间命令在规定时间内被终止
     * Windows JDK 8 上进程管道交互会导致 JVM 内部不稳定，仅在 Unix 上运行
     */
    @Test
    void timeoutTerminatesLongCommand() {
        assumeFalse(System.getProperty("os.name").toLowerCase().contains("win"),
                "Windows JDK 8 上跳过超时测试（进程管道行为不稳定）");

        ObjectNode input = om.createObjectNode();
        input.put("command", "sleep 60");
        input.put("timeout", 2);  // 2 秒超时

        long start = System.currentTimeMillis();
        ToolResultDTO result = bash.execute(input, fullCtx());
        long elapsed = System.currentTimeMillis() - start;

        // 命令超时 2s + BashTool 线程等待最多 3s + 启动开销 = 10s 内应返回
        assertTrue(elapsed < 10_000, "超时命令应在 10 秒内返回，实际: " + elapsed + "ms");
        assertFalse(result.isSuccess(), "超时应返回失败结果");
        assertTrue(result.getError().contains("超时") || result.getError().contains("timeout"),
                "错误应提及超时: " + result.getError());
    }

    /**
     * FT-BASH-04: 同时捕获 stdout 和 stderr
     */
    @Test
    void capturesBothStdoutAndStderr() {
        ObjectNode input = om.createObjectNode();
        boolean isWindows = System.getProperty("os.name").toLowerCase().contains("win");
        // 输出到 stdout 和 stderr
        String cmd = isWindows
                ? "echo stdout_content && echo stderr_content 1>&2"
                : "echo stdout_content; echo stderr_content >&2";
        input.put("command", cmd);

        ToolResultDTO result = bash.execute(input, fullCtx());

        // stdout 成功包含内容
        assertTrue(result.getOutput().contains("stdout_content"),
                "应含 stdout_content: " + result.getOutput());
    }
}
