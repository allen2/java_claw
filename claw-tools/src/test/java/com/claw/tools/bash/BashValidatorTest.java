package com.claw.tools.bash;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/**
 * BashValidator 单元测试：验证破坏性命令检测逻辑
 */
class BashValidatorTest {

    private final BashValidator validator = new BashValidator();

    @Test
    void safeCommandPassesValidation() {
        BashValidator.ValidationResult result = validator.validate("ls -la");
        assertTrue(result.isAllowed());
        assertTrue(result.getWarnings().isEmpty());
    }

    @Test
    void rmRfRootFlagged() {
        BashValidator.ValidationResult result = validator.validate("rm -rf /");
        assertTrue(result.isAllowed()); // 警告但不阻止（由权限模式控制）
        assertFalse(result.getWarnings().isEmpty());
        assertTrue(result.getWarnings().get(0).contains("rm -rf"));
    }

    @Test
    void dropTableFlagged() {
        BashValidator.ValidationResult result = validator.validate("mysql -e 'DROP TABLE users'");
        assertFalse(result.getWarnings().isEmpty());
    }

    @Test
    void gitResetHardFlagged() {
        BashValidator.ValidationResult result = validator.validate("git reset --hard HEAD~1");
        assertFalse(result.getWarnings().isEmpty());
    }

    @Test
    void catCommandIsSafe() {
        BashValidator.ValidationResult result = validator.validate("cat README.md");
        assertTrue(result.isAllowed());
        assertTrue(result.getWarnings().isEmpty());
    }

    @Test
    void multipleWarningsForDangerousCommand() {
        BashValidator.ValidationResult result = validator.validate("rm -rf / && DROP TABLE");
        assertFalse(result.getWarnings().isEmpty());
    }
}
