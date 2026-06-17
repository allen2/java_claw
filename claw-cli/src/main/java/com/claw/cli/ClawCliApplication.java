package com.claw.cli;

import com.claw.cli.command.DoctorCommand;
import com.claw.cli.command.InitCommand;
import com.claw.cli.command.PromptCommand;
import com.claw.cli.render.MarkdownAnsiRenderer;
import com.claw.cli.repl.ReplLoop;
import com.claw.cli.repl.SlashCommandHandler;
import com.claw.core.api.provider.AnthropicProvider;
import com.claw.core.api.provider.OpenAiCompatProvider;
import com.claw.core.api.provider.ProviderClient;
import com.claw.core.config.ClawConfig;
import com.claw.core.permission.PermissionEnforcer;
import com.claw.core.session.SessionStore;
import com.claw.tools.ToolRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import picocli.CommandLine;
import picocli.CommandLine.Command;

import java.io.PrintWriter;

/**
 * claw-cli 应用入口
 * 使用 Picocli 解析子命令，Spring Boot 管理依赖
 *
 * <pre>
 *   claw prompt "提示文本"      - 单次对话
 *   claw repl                   - 交互式 REPL
 *   claw doctor                 - 诊断环境
 *   claw init                   - 初始化配置
 * </pre>
 */
@SpringBootApplication(scanBasePackages = {
        "com.claw.core",
        "com.claw.tools",
        "com.claw.sandbox",
        "com.claw.cli"
})
// 排除 ProviderClient 实现类组件扫描，由 AppConfig @Bean 显式注册以避免多实现歧义
@ComponentScan(
        basePackages = {"com.claw.core", "com.claw.tools", "com.claw.sandbox", "com.claw.cli"},
        excludeFilters = {
                @ComponentScan.Filter(
                        type = FilterType.ASSIGNABLE_TYPE,
                        classes = {AnthropicProvider.class, OpenAiCompatProvider.class}
                )
        }
)
@Command(
        name = "claw",
        description = "claw - Claude 命令行智能体",
        mixinStandardHelpOptions = true,
        version = "claw 1.0.0"
)
public class ClawCliApplication implements Runnable {

    private static final Logger log = LoggerFactory.getLogger(ClawCliApplication.class);

    private final ReplLoop replLoop;

    public ClawCliApplication(ReplLoop replLoop) {
        this.replLoop = replLoop;
    }

    public static void main(String[] args) {
        SpringApplication.run(ClawCliApplication.class, args);
    }

    /**
     * 无子命令时启动 REPL
     */
    @Override
    public void run() {
        log.info("启动交互式 REPL");
        replLoop.start();
    }

    /**
     * Spring Boot CommandLineRunner：解析 Picocli 命令
     */
    @Bean
    public CommandLineRunner commandLineRunner(
            ProviderClient providerClient,
            ToolRegistry toolRegistry,
            SessionStore sessionStore,
            PermissionEnforcer permissionEnforcer,
            ClawConfig config,
            ReplLoop replLoop,
            SlashCommandHandler slashCommandHandler) {

        return args -> {
            PrintWriter writer = new PrintWriter(System.out, true);

            CommandLine cmd = new CommandLine(this);

            // 注册子命令（使用 Spring 托管的依赖）
            cmd.addSubcommand("prompt",
                    new PromptCommand(providerClient, toolRegistry, sessionStore,
                            permissionEnforcer, config, writer));
            cmd.addSubcommand("doctor",
                    new DoctorCommand(config, writer));
            cmd.addSubcommand("init",
                    new InitCommand(writer));
            cmd.addSubcommand("repl",
                    new ReplSubCommand(replLoop));

            int exitCode = cmd.execute(args);
            log.debug("命令执行完成: exitCode={}", exitCode);

            // 非交互模式下按退出码结束
            if (args.length > 0) {
                System.exit(exitCode);
            }
        };
    }

    /**
     * repl 子命令：显式启动交互式 REPL
     */
    @Command(name = "repl", description = "启动交互式 REPL", mixinStandardHelpOptions = true)
    static class ReplSubCommand implements Runnable {

        private final ReplLoop replLoop;

        ReplSubCommand(ReplLoop replLoop) {
            this.replLoop = replLoop;
        }

        @Override
        public void run() {
            replLoop.start();
        }
    }

    /**
     * MarkdownAnsiRenderer Bean（供 StreamRenderer 注入）
     */
    @Bean
    public MarkdownAnsiRenderer markdownAnsiRenderer() {
        return new MarkdownAnsiRenderer();
    }
}
