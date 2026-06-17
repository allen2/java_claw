package com.claw.sandbox;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Paths;

/**
 * 沙箱服务：对外唯一入口，自动处理平台检测和模式降级
 *
 * 降级策略：
 * - 非 Linux 平台 → NONE
 * - Docker/containerd 容器内 → NONE
 * - libsandbox.so 未加载 → NONE
 * - NONE 模式下 wrapCommand 返回原始命令，由 BashTool 直接用 ProcessBuilder 执行
 */
@Component
public class SandboxService {

    private static final Logger log = LoggerFactory.getLogger(SandboxService.class);

    private static final boolean IS_LINUX =
        System.getProperty("os.name", "").toLowerCase().contains("linux");

    /** 是否在容器环境中（检测 /proc/self/cgroup） */
    private static final boolean IN_CONTAINER = detectContainer();

    /**
     * 根据请求模式和当前环境确定实际使用的隔离模式
     *
     * @param requested 请求的隔离模式
     * @return 实际生效的隔离模式
     */
    public SandboxMode getEffectiveMode(SandboxMode requested) {
        if (!IS_LINUX) {
            log.debug("非 Linux 平台，沙箱降级为 NONE");
            return SandboxMode.NONE;
        }
        if (IN_CONTAINER) {
            log.debug("容器环境检测，沙箱降级为 NONE");
            return SandboxMode.NONE;
        }
        if (!NativeSandbox.NATIVE_AVAILABLE) {
            log.debug("JNI 库未加载，沙箱降级为 NONE");
            return SandboxMode.NONE;
        }
        return requested;
    }

    /**
     * 封装命令：根据有效模式决定是否添加 unshare 前缀
     *
     * @param command 原始 shell 命令
     * @param mode    请求的隔离模式
     * @return 封装后的命令字符串（供 ProcessBuilder 执行）
     */
    public String wrapCommand(String command, SandboxMode mode) {
        SandboxMode effective = getEffectiveMode(mode);
        log.debug("wrapCommand: requested={}, effective={}", mode, effective);

        if (effective == SandboxMode.NONE) {
            return command;
        }

        // 通过 shell wrapper 调用 unshare（JNI 直接调用在 sandbox.c 中实现）
        if (effective == SandboxMode.FULL) {
            return "unshare -U -N -i -m -- bash -c " + escapeForShell(command);
        }
        if (effective == SandboxMode.NETWORK_ONLY) {
            return "unshare -N -- bash -c " + escapeForShell(command);
        }
        return command;
    }

    /**
     * 使用 JNI 在完整隔离 namespace 中执行命令（仅 Linux + JNI 可用时）
     *
     * @param command   shell 命令
     * @param timeoutMs 超时毫秒
     * @return 执行结果，降级时返回 null（调用方使用 ProcessBuilder）
     */
    public SandboxResult executeInSandbox(String command, long timeoutMs) {
        SandboxMode effective = getEffectiveMode(SandboxMode.FULL);
        if (effective == SandboxMode.NONE || !NativeSandbox.NATIVE_AVAILABLE) {
            log.debug("降级执行，不使用 JNI 沙箱");
            return null;
        }
        log.info("使用 JNI 沙箱执行命令: timeoutMs={}", timeoutMs);
        return NativeSandbox.execute(command, 2, timeoutMs);
    }

    private String escapeForShell(String command) {
        return "'" + command.replace("'", "'\\''") + "'";
    }

    private static boolean detectContainer() {
        if (!IS_LINUX) {
            return false;
        }
        try {
            String cgroup = new String(Files.readAllBytes(Paths.get("/proc/self/cgroup")));
            boolean inContainer = cgroup.contains("docker") || cgroup.contains("containerd")
                || cgroup.contains("kubepods");
            if (inContainer) {
                log.info("检测到容器环境（/proc/self/cgroup）");
            }
            return inContainer;
        } catch (IOException e) {
            log.debug("无法读取 /proc/self/cgroup: {}", e.getMessage());
            return false;
        }
    }
}
