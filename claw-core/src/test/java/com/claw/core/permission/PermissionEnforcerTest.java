package com.claw.core.permission;

import com.claw.core.exception.PermissionDeniedException;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/**
 * PermissionEnforcer 单元测试：验证各权限模式对工具的拦截逻辑
 */
class PermissionEnforcerTest {

    private final PermissionEnforcer enforcer = new PermissionEnforcer();

    @Test
    void readOnly_allowsFileRead() {
        PermissionContext ctx = new PermissionContext(PermissionMode.READ_ONLY, "/workspace");
        assertDoesNotThrow(() -> enforcer.checkFileRead(ctx, "/workspace/file.txt"));
    }

    @Test
    void readOnly_blocksFileWrite() {
        PermissionContext ctx = new PermissionContext(PermissionMode.READ_ONLY, "/workspace");
        assertThrows(PermissionDeniedException.class,
            () -> enforcer.checkFileWrite(ctx, "/workspace/file.txt"));
    }

    @Test
    void readOnly_blocksBash() {
        PermissionContext ctx = new PermissionContext(PermissionMode.READ_ONLY, "/workspace");
        assertThrows(PermissionDeniedException.class,
            () -> enforcer.checkBash(ctx));
    }

    @Test
    void workspaceWrite_allowsFileWrite() {
        PermissionContext ctx = new PermissionContext(PermissionMode.WORKSPACE_WRITE, "/workspace");
        assertDoesNotThrow(() -> enforcer.checkFileWrite(ctx, "/workspace/file.txt"));
    }

    @Test
    void workspaceWrite_blocksFileWriteOutsideWorkspace() {
        PermissionContext ctx = new PermissionContext(PermissionMode.WORKSPACE_WRITE, "/workspace");
        assertThrows(PermissionDeniedException.class,
            () -> enforcer.checkFileWrite(ctx, "/etc/passwd"));
    }

    @Test
    void fullAccess_allowsAll() {
        PermissionContext ctx = new PermissionContext(PermissionMode.FULL_ACCESS, "/workspace");
        assertDoesNotThrow(() -> enforcer.checkFileWrite(ctx, "/etc/passwd"));
        assertDoesNotThrow(() -> enforcer.checkBash(ctx));
    }
}
