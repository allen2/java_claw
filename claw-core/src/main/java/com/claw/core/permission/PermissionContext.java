package com.claw.core.permission;

/**
 * 权限上下文：持有当前会话的权限模式和工作空间根路径
 */
public class PermissionContext {

    private final PermissionMode mode;
    private final String workspaceRoot;

    public PermissionContext(PermissionMode mode, String workspaceRoot) {
        this.mode = mode;
        this.workspaceRoot = workspaceRoot;
    }

    public PermissionMode getMode() {
        return mode;
    }

    public String getWorkspaceRoot() {
        return workspaceRoot;
    }
}
