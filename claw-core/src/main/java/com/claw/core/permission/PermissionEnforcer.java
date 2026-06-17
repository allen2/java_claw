package com.claw.core.permission;

import com.claw.core.exception.PermissionDeniedException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 权限执行器：工具执行前的统一权限网关，所有工具调用必须先经过此类检查
 */
@Component
public class PermissionEnforcer {

    private static final Logger log = LoggerFactory.getLogger(PermissionEnforcer.class);

    /**
     * 检查文件读取权限（所有模式均允许）
     *
     * @param ctx  当前权限上下文
     * @param path 目标文件路径
     */
    public void checkFileRead(PermissionContext ctx, String path) {
        log.debug("checkFileRead: mode={}, path={}", ctx.getMode(), path);
        // 所有模式均允许读取
    }

    /**
     * 检查文件写入权限
     * - READ_ONLY：拒绝
     * - WORKSPACE_WRITE：仅允许 workspace root 内的路径
     * - FULL_ACCESS：允许任意路径
     *
     * @param ctx  当前权限上下文
     * @param path 目标文件路径（需已规范化为绝对路径）
     */
    public void checkFileWrite(PermissionContext ctx, String path) {
        log.debug("checkFileWrite: mode={}, path={}", ctx.getMode(), path);

        if (ctx.getMode() == PermissionMode.READ_ONLY) {
            throw new PermissionDeniedException(
                "READ_ONLY 模式下不允许写文件: " + path);
        }

        if (ctx.getMode() == PermissionMode.WORKSPACE_WRITE) {
            String root = ctx.getWorkspaceRoot();
            if (!path.startsWith(root)) {
                throw new PermissionDeniedException(
                    "WORKSPACE_WRITE 模式下只允许写工作空间内文件，路径超出范围: " + path);
            }
        }
    }

    /**
     * 检查 bash 执行权限
     * - READ_ONLY：拒绝
     * - WORKSPACE_WRITE / FULL_ACCESS：允许
     *
     * @param ctx 当前权限上下文
     */
    public void checkBash(PermissionContext ctx) {
        log.debug("checkBash: mode={}", ctx.getMode());

        if (ctx.getMode() == PermissionMode.READ_ONLY) {
            throw new PermissionDeniedException("READ_ONLY 模式下不允许执行 bash 命令");
        }
    }
}
