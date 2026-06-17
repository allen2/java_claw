package com.claw.core.permission;

/**
 * 权限模式枚举，控制工具可执行的操作范围
 */
public enum PermissionMode {

    /** 只读：仅允许文件读取、搜索类操作，禁止写文件和执行 bash */
    READ_ONLY,

    /** 工作空间写：允许在 workspace root 内写文件，有条件执行 bash */
    WORKSPACE_WRITE,

    /** 完全访问：无路径限制，可执行任意 bash */
    FULL_ACCESS
}
