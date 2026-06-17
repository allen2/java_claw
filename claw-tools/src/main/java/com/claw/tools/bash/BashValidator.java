package com.claw.tools.bash;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Bash 命令验证器：检测潜在破坏性命令，生成警告
 * 不阻止执行（由 PermissionEnforcer 控制），只提供风险提示
 */
@Component
public class BashValidator {

    private static final Logger log = LoggerFactory.getLogger(BashValidator.class);

    /** 破坏性命令模式列表（正则） */
    private static final List<DestructivePattern> PATTERNS = Arrays.asList(
        new DestructivePattern(
            Pattern.compile("rm\\s+-[rf]{1,2}\\s+/"),
            "rm -rf / 可能删除系统根目录"),
        new DestructivePattern(
            Pattern.compile("rm\\s+.*-[rf]{1,2}"),
            "rm -rf 递归删除，请确认目标路径"),
        new DestructivePattern(
            Pattern.compile("DROP\\s+TABLE", Pattern.CASE_INSENSITIVE),
            "DROP TABLE 将永久删除数据库表"),
        new DestructivePattern(
            Pattern.compile("DROP\\s+DATABASE", Pattern.CASE_INSENSITIVE),
            "DROP DATABASE 将永久删除整个数据库"),
        new DestructivePattern(
            Pattern.compile("git\\s+reset\\s+--hard"),
            "git reset --hard 将丢弃未提交的更改"),
        new DestructivePattern(
            Pattern.compile("git\\s+clean\\s+-[fd]{1,2}"),
            "git clean 将删除未跟踪文件"),
        new DestructivePattern(
            Pattern.compile("chmod\\s+-R\\s+777"),
            "chmod -R 777 存在安全风险"),
        new DestructivePattern(
            Pattern.compile(":\\(\\)\\{\\s*:\\|:&\\s*\\};:"),
            "Fork bomb 检测"),
        new DestructivePattern(
            Pattern.compile("dd\\s+if="),
            "dd 命令可能覆盖磁盘数据")
    );

    /**
     * 验证 bash 命令，返回验证结果和警告列表
     *
     * @param command 待验证的 bash 命令
     * @return 验证结果（isAllowed 恒为 true，警告通过 getWarnings 获取）
     */
    public ValidationResult validate(String command) {
        log.debug("验证 bash 命令: {}", command);
        List<String> warnings = new ArrayList<>();

        for (DestructivePattern pattern : PATTERNS) {
            if (pattern.getPattern().matcher(command).find()) {
                warnings.add(pattern.getDescription());
                log.warn("检测到潜在破坏性命令: command={}, warning={}", command,
                    pattern.getDescription());
            }
        }

        return new ValidationResult(true, warnings);
    }

    /** 验证结果 */
    public static class ValidationResult {
        private final boolean allowed;
        private final List<String> warnings;

        public ValidationResult(boolean allowed, List<String> warnings) {
            this.allowed = allowed;
            this.warnings = warnings;
        }

        public boolean isAllowed() { return allowed; }
        public List<String> getWarnings() { return warnings; }
    }

    /** 破坏性命令模式定义 */
    private static class DestructivePattern {
        private final Pattern pattern;
        private final String description;

        DestructivePattern(Pattern pattern, String description) {
            this.pattern = pattern;
            this.description = description;
        }

        public Pattern getPattern() { return pattern; }
        public String getDescription() { return description; }
    }
}
