package com.claw.analog;

import com.claw.core.api.provider.AnthropicProvider;
import com.claw.core.api.provider.OpenAiCompatProvider;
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
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

import java.util.UUID;
import java.util.concurrent.Callable;

/**
 * claw-analog CI 代理应用入口
 * 非交互式，从命令行接收任务提示，执行并输出 NDJSON 事件日志
 * Bean 配置由 {@link com.claw.analog.config.AnalogAppConfig} 提供
 *
 * <pre>
 *   claw-analog "请检查 build 目录的编译产物并生成报告"
 *   claw-analog --output events.ndjson "运行测试并汇总结果"
 *   claw-analog --task-id ci-build-123 "..."
 * </pre>
 */
@SpringBootApplication(scanBasePackages = {
        "com.claw.core",
        "com.claw.tools",
        "com.claw.sandbox",
        "com.claw.analog"
})
@ComponentScan(
        basePackages = {"com.claw.core", "com.claw.tools", "com.claw.sandbox", "com.claw.analog"},
        excludeFilters = {
                @ComponentScan.Filter(
                        type = FilterType.ASSIGNABLE_TYPE,
                        classes = {AnthropicProvider.class, OpenAiCompatProvider.class}
                )
        }
)
@Command(
        name = "claw-analog",
        description = "claw-analog - CI 自动化代理，非交互执行 Claude 任务",
        mixinStandardHelpOptions = true,
        version = "claw-analog 1.0.0"
)
public class ClawAnalogApplication implements Callable<Integer> {

    private static final Logger log = LoggerFactory.getLogger(ClawAnalogApplication.class);

    @Parameters(index = "0", description = "任务提示文本", defaultValue = "")
    private String prompt;

    @Option(names = {"--output", "-o"}, description = "NDJSON 事件输出文件路径（默认: 仅日志）")
    private String outputPath;

    @Option(names = {"--task-id"}, description = "任务 ID（默认: 自动生成 UUID）")
    private String taskId;

    private final AnalogAgent analogAgent;

    public ClawAnalogApplication(AnalogAgent analogAgent) {
        this.analogAgent = analogAgent;
    }

    public static void main(String[] args) {
        SpringApplication.run(ClawAnalogApplication.class, args);
    }

    @Override
    public Integer call() {
        String resolvedTaskId = taskId != null ? taskId : UUID.randomUUID().toString();
        log.info("CI 代理启动: taskId={}, outputPath={}", resolvedTaskId, outputPath);

        NdjsonWriter ndjsonWriter = null;
        try {
            if (outputPath != null && !outputPath.isEmpty()) {
                ndjsonWriter = new NdjsonWriter(outputPath);
                log.info("NDJSON 事件将写入: {}", outputPath);
            }

            int exitCode = analogAgent.runTask(resolvedTaskId, prompt, ndjsonWriter);
            log.info("CI 代理完成: taskId={}, exitCode={}", resolvedTaskId, exitCode);
            return exitCode;

        } catch (Exception e) {
            log.error("CI 代理异常: taskId={}", resolvedTaskId, e);
            return 1;
        } finally {
            if (ndjsonWriter != null) {
                try {
                    ndjsonWriter.close();
                } catch (Exception e) {
                    log.warn("关闭 NdjsonWriter 失败: {}", e.getMessage());
                }
            }
        }
    }

    /**
     * Spring Boot CommandLineRunner：将启动参数转发给 Picocli
     */
    @Bean
    public CommandLineRunner commandLineRunner() {
        return args -> {
            int exitCode = new CommandLine(this).execute(args);
            if (args.length > 0) {
                System.exit(exitCode);
            }
        };
    }
}
