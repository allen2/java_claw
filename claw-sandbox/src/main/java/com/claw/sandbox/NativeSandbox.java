package com.claw.sandbox;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * JNI 原生沙箱绑定：封装 libsandbox.so 中的 unshare 实现
 * 加载失败时静默降级，由 SandboxService 处理降级逻辑
 */
public class NativeSandbox {

    private static final Logger log = LoggerFactory.getLogger(NativeSandbox.class);

    /** JNI 库是否成功加载 */
    static final boolean NATIVE_AVAILABLE;

    static {
        boolean loaded = false;
        try {
            System.loadLibrary("sandbox");
            loaded = true;
            log.info("libsandbox.so 加载成功，JNI 沙箱可用");
        } catch (UnsatisfiedLinkError e) {
            log.info("libsandbox.so 未找到，沙箱将降级为 NONE 模式: {}", e.getMessage());
        }
        NATIVE_AVAILABLE = loaded;
    }

    /**
     * 在隔离 namespace 中执行命令（JNI 调用）
     *
     * @param command   shell 命令字符串
     * @param mode      隔离级别（0=NONE, 1=NETWORK_ONLY, 2=FULL）
     * @param timeoutMs 超时毫秒
     * @return 执行结果
     */
    public static native SandboxResult execute(String command, int mode, long timeoutMs);
}
