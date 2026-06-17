package com.claw.core.exception;

/**
 * 权限拒绝异常：工具执行被权限策略阻止时抛出
 */
public class PermissionDeniedException extends ClawException {

    public PermissionDeniedException(String message) {
        super("PERMISSION_DENIED", message);
    }
}
