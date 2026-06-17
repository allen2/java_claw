# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## 项目概述

claw-java 是 Claude AI 命令行智能体的 Java 实现，从 `../claw-code`（Rust + Python 参考实现）迁移而来。支持交互式 REPL 对话、工具调用（文件读写、Bash 执行）、JSONL 会话持久化，以及 CI 自动化代理。

参考实现位于 `../claw-code/rust/crates/`，迁移时应以该目录为源头对照逻辑。

## 构建与测试命令

```bash
# 完整构建（含测试）
mvn clean install

# 仅打包（跳过测试）
mvn clean package -DskipTests

# 按依赖顺序单独构建
mvn install -pl claw-core,claw-sandbox,claw-tools -DskipTests
mvn package -pl claw-cli -DskipTests
mvn package -pl claw-analog -DskipTests

# 运行全量测试
mvn test

# 运行单个模块测试
mvn test -pl claw-core
mvn test -pl claw-tools

# 运行单个测试类
mvn test -pl claw-cli -Dtest=PromptCommandTest

# 调试日志
java -Dlogging.level.com.claw=DEBUG -jar claw-cli/target/claw-cli-1.0.0-SNAPSHOT.jar
```

必须设置环境变量 `ANTHROPIC_API_KEY` 才能运行应用。

## 模块架构

模块依赖链：`claw-core` ← `claw-sandbox` ← `claw-tools` ← `claw-cli` / `claw-analog`

### claw-core（核心库）→ 对应 Rust `api` + `runtime` crate

所有其他模块的基础依赖，不依赖任何内部模块。

- `config/ConfigLoader`：三层配置合并（`~/.claw/config.json` → `.claw.json` → `.claw/settings.local.json` → 环境变量），后者优先级更高
- `api/provider/AnthropicProvider`：OkHttp SSE 流式请求，实现 `ProviderClient` 接口；`OpenAiCompatProvider` 是备用实现
- `api/provider/SseStreamParser`：逐帧解析 SSE `data:` 事件行
- `permission/PermissionEnforcer`：统一权限校验网关，三种模式 `READ_ONLY` / `WORKSPACE_WRITE` / `FULL_ACCESS`（对应 Rust `permission_enforcer.rs`）
- `session/SessionStore`：JSONL 格式会话持久化，存储于 `~/.claw/sessions/{sessionId}.jsonl`
- `session/SessionCompactor`：会话 token 超阈值时压缩为摘要，保留最近 N 条；边界保护确保不在 `tool_use`/`tool_result` 配对中间切割

### claw-tools（工具实现）→ 对应 Rust `tools` crate

- `ClawTool` 接口：所有工具必须实现，通过 `@Component` 自动注册到 `ToolRegistry`
- `ToolRegistry`：按名称分发工具调用，持有所有 `ClawTool` 实例列表
- `bash/BashTool`：跨平台命令执行（Windows 用 `cmd.exe /c`，Unix 用 `/bin/bash -c`），双线程读 stdout/stderr 防死锁
- `bash/BashValidator`：危险命令模式检测（触发警告但不阻断）
- `file/ReadFileTool` / `WriteFileTool`：文件读写，有工作目录边界检查

### claw-sandbox（JNI 沙箱）→ 对应 Rust `runtime/src/sandbox.rs`

仅在 Linux 上生效，非 Linux 自动降级为 `NONE` 模式（容器环境检测 `/proc/self/cgroup`）。三种模式：`NONE` / `NETWORK_ONLY` / `FULL`。

### claw-cli（交互式 CLI）→ 对应 Rust `rusty-claude-cli` crate

Spring Boot + Picocli 子命令。

- `AppConfig`：显式注册 `ProviderClient` Bean（指向 `AnthropicProvider`）以避免多实现歧义，同时注册 `SessionStore`、`SessionCompactor`、`workspaceRoot` 字符串 Bean
- `repl/ReplLoop`：JLine 3 终端，最多 `MAX_TOOL_ROUNDS=10` 轮工具调用，超 token 阈值自动触发 `SessionCompactor`
- `repl/SlashCommandHandler`：处理 `/help`、`/exit`、`/session`、`/tokens`、`/resume` 等斜杠命令
- `command/PromptCommand`：单次非交互对话
- `render/StreamRenderer` + `MarkdownAnsiRenderer`：SSE 事件实时渲染为 ANSI 彩色终端输出

### claw-analog（CI 自动化代理）→ 对应 Rust `claw-analog` crate

非交互模式，内部固定使用 `FULL_ACCESS` 权限，最多 20 轮工具调用循环，输出 NDJSON 事件日志。`AnalogAppConfig` 同 `AppConfig` 显式注册 Bean。

## 迁移状态（claw-code → claw-java）

| 功能 | claw-code 参考文件 | Java 状态 |
|------|-------------------|-----------|
| Anthropic SSE 流 | `api/src/providers/anthropic.rs` | ✅ 已完成 |
| OpenAI 兼容提供商 | `api/src/providers/openai_compat.rs` | ✅ 已完成 |
| 配置加载（三层合并） | `runtime/src/config.rs` | ✅ 已完成 |
| 权限策略 | `runtime/src/permission_enforcer.rs` | ✅ 已完成 |
| 会话 JSONL 持久化 | `runtime/src/session.rs` | ✅ 已完成 |
| 会话压缩 | `runtime/src/compact.rs` | ✅ 已完成 |
| BashTool | `runtime/src/bash.rs` | ✅ 已完成 |
| ReadFileTool / WriteFileTool | `runtime/src/file_ops.rs` | ✅ 已完成 |
| Linux JNI 沙箱 | `runtime/src/sandbox.rs` | ✅ 已完成 |
| 交互式 REPL | `rusty-claude-cli/src/main.rs` | ✅ 已完成 |
| CI 代理（analog） | `claw-analog/src/agents.rs` | ✅ 已完成 |
| GlobTool（文件模式匹配） | `tools/src/lib.rs` | ⬜ 待迁移 |
| GrepTool（内容搜索） | `tools/src/lib.rs` | ⬜ 待迁移 |
| EditFileTool（精准替换） | `tools/src/lib.rs` | ⬜ 待迁移 |
| WebFetchTool | `tools/src/lib.rs` | ⬜ 待迁移 |
| Plugin 插件系统 | `plugins/src/lib.rs` | ⬜ 待迁移 |
| MCP 协议支持 | `runtime/src/mcp_tool_bridge.rs` | ⬜ 待迁移 |
| 遥测/使用统计 | `telemetry/` | ⬜ 待迁移 |
| RAG 服务 | `claw-rag-service/src/` | ⬜ 待迁移（需新建模块） |
| Git 上下文注入 | `runtime/src/git_context.rs` | ⬜ 待迁移 |
| Hooks 钩子系统 | `plugins/src/hooks.rs` | ⬜ 待迁移 |

## 关键设计约束

1. **新增工具**：实现 `ClawTool` 接口并加 `@Component`，Spring 自动注入 `ToolRegistry`，无需手动注册。

2. **Spring Bean 歧义**：`AnthropicProvider` 和 `OpenAiCompatProvider` 都实现 `ProviderClient`，必须在各模块的 `AppConfig` / `AnalogAppConfig` 中显式声明 `@Primary` Bean，否则 Spring 启动时报歧义错误。

3. **`workspaceRoot` 字符串 Bean**：`ReadFileTool` 和 `WriteFileTool` 依赖名为 `workspaceRoot` 的 `String` Bean 进行路径边界检查，各应用模块的 `AppConfig` 必须注册它。

4. **会话消息类型**：内部用 `user_message` / `assistant_message` / `system` / `session_start`，转换为 API 请求时才映射为 `user` / `assistant`。`session_start` 类型记录在 JSONL 文件首行作为会话头。

5. **SSE 流处理**：`AnthropicProvider` 按空行组装 SSE 帧后交给 `SseStreamParser`；工具调用的 JSON 通过 `input_json_delta` 事件增量拼接，需要在 `ToolCallInfo.jsonAccumulator` 中累积完整后再解析执行。

6. **迁移参考规则**：对照 Rust 实现时，看 `claw-code/rust/crates/<crate>/src/` 下的 `.rs` 文件；逻辑保持对等，不直译 Rust idiom，用 Java/Spring 惯用写法实现等效行为。
