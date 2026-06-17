package com.claw.sandbox;

/**
 * 沙箱隔离模式枚举
 */
public enum SandboxMode {
    /** 不隔离，直接执行（容器/非 Linux 环境自动降级到此模式） */
    NONE,
    /** 仅隔离网络 namespace */
    NETWORK_ONLY,
    /** 完整隔离：user + net + ipc + mount namespace */
    FULL
}
