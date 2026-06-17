# claw-java

Claude AI 命令行智能体的 Java 实现，支持交互式 REPL 对话、工具调用（文件读写、Bash 执行）、JSONL 会话持久化，以及 CI 自动化代理。

## 目录

- [项目结构](#项目结构)
- [依赖要求](#依赖要求)
- [快速开始](#快速开始)
- [构建指南](#构建指南)
- [配置说明](#配置说明)
- [claw-cli 使用说明](#claw-cli-使用说明)
- [claw-analog 使用说明](#claw-analog-使用说明)
- [权限模式](#权限模式)
- [工具列表](#工具列表)
- [沙箱隔离](#沙箱隔离)
- [模块说明](#模块说明)
- [开发指南](#开发指南)

---

## 项目结构

```
claw-java/
├── claw-core/       核心库：API 客户端、配置、权限、会话持久化
├── claw-tools/      工具实现：文件读写、Bash 执行
├── claw-sandbox/    Linux 命名空间沙箱（JNI + C，非 Linux 自动降级）
├── claw-cli/        交互式命令行工具（REPL + 子命令）
└── claw-analog/     CI 自动化代理（非交互，NDJSON 事件日志）
```

## 依赖要求

| 依赖 | 版本 |
|------|------|
| JDK  | 8+ |
| Maven | 3.6+ |
| （可选）GCC | 编译 Linux 沙箱 JNI 库 |

> **注意**：运行需要设置 `ANTHROPIC_API_KEY` 环境变量。

## 快速开始

```bash
# 1. 克隆并构建
git clone <repo-url>
cd claw-java
mvn package -DskipTests

# 2. 设置 API Key
export ANTHROPIC_API_KEY=sk-ant-...

# 3. 启动交互式 REPL
java -jar claw-cli/target/claw-cli-1.0.0-SNAPSHOT.jar

# 或发送单次提示
java -jar claw-cli/target/claw-cli-1.0.0-SNAPSHOT.jar prompt "列出当前目录的文件"
```

## 构建指南

### 完整构建（含测试）

```bash
mvn clean install
```

### 仅打包（跳过测试）

```bash
mvn clean package -DskipTests
```

### 单独构建某模块

```bash
# 先安装依赖模块到本地仓库
mvn install -pl claw-core,claw-sandbox,claw-tools -DskipTests

# 再构建目标模块
mvn package -pl claw-cli -DskipTests
mvn package -pl claw-analog -DskipTests
```

### 运行测试

```bash
# 全量测试
mvn test

# 单个模块
mvn test -pl claw-core
mvn test -pl claw-tools

# 单个测试类
mvn test -pl claw-cli -Dtest=PromptCommandTest
```

### 构建 Linux 沙箱 JNI 库（可选）

仅在 Linux 上执行，需要 GCC 和 JDK headers：

```bash
cd claw-sandbox/src/main/c

# 替换 JAVA_HOME 为实际路径
gcc -shared -fPIC \
  -I"$JAVA_HOME/include" \
  -I"$JAVA_HOME/include/linux" \
  -o libsandbox.so sandbox.c

# 将库文件放到 Java 库路径
cp libsandbox.so /usr/local/lib/
ldconfig
```

非 Linux 平台（Windows、macOS）无需此步骤，沙箱自动降级为 NONE 模式。

---

## 配置说明

claw-java 支持三层配置合并（后者优先级更高）：

| 层级 | 文件路径 | 说明 |
|------|---------|------|
| 用户级 | `~/.claw/config.json` | 全局默认配置 |
| 项目级 | `.claw.json`（当前目录） | 项目专属配置 |
| 本地级 | `.claw/settings.local.json` | 本地覆盖（不提交 git） |

环境变量优先级最高，覆盖所有配置文件：

```bash
export ANTHROPIC_API_KEY=sk-ant-...      # API 密钥（必填）
export ANTHROPIC_BASE_URL=https://...    # 自定义代理地址（可选）
```

### 配置文件格式

```json
{
  "model": "claude-opus-4-7",
  "permissionMode": "WORKSPACE_WRITE",
  "maxTokens": 8096,
  "workspaceRoot": "/path/to/project"
}
```

### 初始化配置

```bash
# 在当前目录创建 .claw/config.json
java -jar claw-cli.jar init

# 指定模型和权限
java -jar claw-cli.jar init --model claude-opus-4-7 --permission WORKSPACE_WRITE
```

---

## claw-cli 使用说明

### 启动交互式 REPL

```bash
java -jar claw-cli/target/claw-cli-1.0.0-SNAPSHOT.jar
```

REPL 支持：
- JLine 行编辑（方向键、历史记录 `~/.claw_history`）
- 斜杠命令（见下表）
- 工具调用循环（Claude 自动调用 bash/文件工具）

### REPL 斜杠命令

| 命令 | 说明 |
|------|------|
| `/help` | 显示帮助 |
| `/exit` | 退出 REPL |
| `/session` | 显示当前会话 ID 和消息数 |
| `/tokens` | 显示 token 使用统计 |

### 子命令

#### `prompt` — 单次对话

```bash
java -jar claw-cli.jar prompt "帮我写一个冒泡排序的 Java 实现"
java -jar claw-cli.jar prompt "读取 src/main/java 目录下的所有 Java 文件并统计行数"
```

支持工具调用循环：Claude 可以自动调用 `read_file`、`write_file`、`bash` 完成任务，结果流式输出到终端。

#### `doctor` — 环境诊断

```bash
java -jar claw-cli.jar doctor
```

输出示例：
```
=== claw doctor ===

  ✓ Anthropic API Key    已配置
  ✓ API Base URL         https://api.anthropic.com
  ✓ 模型                 claude-opus-4-7
  ✓ 权限模式             READ_ONLY
  ✓ 工作目录             /home/user/project
  ✗ JNI 沙箱             未加载（非 Linux 或 JNI 库缺失）
  ✓ Java 版本            1.8.0_xxx
```

#### `init` — 初始化配置

```bash
# 默认配置
java -jar claw-cli.jar init

# 自定义配置
java -jar claw-cli.jar init --model claude-opus-4-7 --permission FULL_ACCESS

# 强制覆盖已有配置
java -jar claw-cli.jar init --force
```

#### `repl` — 显式启动 REPL

```bash
java -jar claw-cli.jar repl
```

与直接运行 JAR 效果相同。

---

## claw-analog 使用说明

claw-analog 是非交互式 CI 代理，适用于流水线自动化任务。

```bash
java -jar claw-analog/target/claw-analog-1.0.0-SNAPSHOT.jar [选项] <提示>
```

### 选项

| 选项 | 说明 |
|------|------|
| `<提示>` | 任务描述文本（必填） |
| `-o, --output <文件>` | NDJSON 事件日志输出路径 |
| `--task-id <ID>` | 自定义任务 ID（默认自动生成 UUID） |

### 示例

```bash
# 基本使用
java -jar claw-analog.jar "检查 target/ 目录下的构建产物并输出文件列表"

# 输出事件日志
java -jar claw-analog.jar \
  --output /tmp/ci-events.ndjson \
  --task-id build-20260605-001 \
  "运行 mvn test 并汇总测试结果，如有失败给出修复建议"
```

### NDJSON 事件格式

每行一个 JSON 对象：

```json
{"type":"task_start","taskId":"build-001","message":"开始执行任务: ...","timestamp":"2026-06-05T10:00:00Z"}
{"type":"tool_call","taskId":"build-001","message":"调用工具: bash 参数: ...","timestamp":"2026-06-05T10:00:01Z"}
{"type":"tool_result","taskId":"build-001","message":"工具结果 bash: ...","timestamp":"2026-06-05T10:00:02Z"}
{"type":"assistant_text","taskId":"build-001","message":"构建成功，共 42 个测试通过...","timestamp":"2026-06-05T10:00:05Z"}
{"type":"task_end","taskId":"build-001","message":"任务完成: ...","timestamp":"2026-06-05T10:00:05Z"}
```

事件类型：

| type | 说明 |
|------|------|
| `task_start` | 任务开始 |
| `task_end` | 任务完成（成功） |
| `task_error` | 任务失败 |
| `assistant_text` | 助手文本输出 |
| `tool_call` | 工具调用 |
| `tool_result` | 工具执行结果 |

### 在 CI/CD 中使用

```yaml
# GitHub Actions 示例
- name: AI 代码审查
  run: |
    java -jar claw-analog.jar \
      --output review-events.ndjson \
      --task-id "review-${{ github.run_id }}" \
      "审查本次 PR 修改的代码，指出潜在 bug 和安全问题"
  env:
    ANTHROPIC_API_KEY: ${{ secrets.ANTHROPIC_API_KEY }}
```

---

## 权限模式

通过 `permissionMode` 配置项或 `init --permission` 指定：

| 模式 | 说明 |
|------|------|
| `READ_ONLY` | 仅允许读文件，禁止写文件和执行 bash（默认） |
| `WORKSPACE_WRITE` | 允许读写 `workspaceRoot` 目录内的文件，允许执行 bash |
| `FULL_ACCESS` | 允许读写任意路径，允许执行 bash |

> claw-analog 内部使用 `FULL_ACCESS` 模式以完成自动化任务。

---

## 工具列表

Claude 可在对话中自动调用以下工具：

### `read_file`

读取指定路径文件内容。

| 参数 | 类型 | 说明 |
|------|------|------|
| `path` | string | 文件路径（绝对或相对） |

限制：文件大小 ≤ 10MB，不支持二进制文件。

### `write_file`

将内容写入指定路径文件（自动创建父目录）。

| 参数 | 类型 | 说明 |
|------|------|------|
| `path` | string | 目标文件路径 |
| `content` | string | 写入内容 |

需要 `WORKSPACE_WRITE` 或 `FULL_ACCESS` 权限。

### `bash`

执行 shell 命令并返回 stdout/stderr。

| 参数 | 类型 | 说明 |
|------|------|------|
| `command` | string | shell 命令 |
| `timeout` | number | 超时秒数（默认 30） |

- Windows 使用 `cmd.exe /c`，Unix 使用 `/bin/bash -c`
- 输出截断上限：100,000 字符
- 内置危险命令检测（`rm -rf /`、`DROP TABLE` 等），触发警告但不阻断

需要 `WORKSPACE_WRITE` 或 `FULL_ACCESS` 权限。

---

## 沙箱隔离

`claw-sandbox` 模块提供基于 Linux 命名空间的进程隔离：

| 模式 | 隔离内容 | 适用场景 |
|------|---------|---------|
| `NONE` | 无隔离（自动降级） | Windows/macOS/容器环境 |
| `NETWORK_ONLY` | 仅隔离网络命名空间 | 防止网络访问 |
| `FULL` | user + net + ipc + mount 命名空间 | 最强隔离 |

**自动降级规则**（满足任一则降级为 NONE）：
- 非 Linux 平台
- 在 Docker/containerd/Kubernetes 容器内（检测 `/proc/self/cgroup`）
- `libsandbox.so` 未加载

---

## 模块说明

### claw-core

核心基础库，被其他模块依赖。

- **配置加载**：`ConfigLoader` 三层合并（user → project → local → 环境变量）
- **API 客户端**：`AnthropicProvider` OkHttp SSE 流式请求
- **SSE 解析**：`SseStreamParser` 解析 `data:` 事件行
- **权限模型**：`PermissionEnforcer` 统一权限校验网关
- **会话持久化**：`SessionStore` JSONL 格式，支持 resume

主要依赖：`spring-boot-autoconfigure`、`okhttp3`、`jackson-databind`

### claw-tools

工具实现，依赖 claw-core + claw-sandbox。

- `ReadFileTool` / `WriteFileTool`：文件操作，工作目录边界检查
- `BashTool`：命令执行，跨平台，防死锁双线程读 stdout/stderr
- `BashValidator`：危险命令模式检测
- `ToolRegistry`：工具注册表，按名称分发调用

### claw-sandbox

Linux JNI 沙箱，非 Linux 自动降级。

- `NativeSandbox`：JNI 绑定，加载 `libsandbox.so`
- `SandboxService`：平台检测 + 模式降级策略
- `sandbox.c`：`unshare()` + `fork()` + `execv()` 实现

### claw-cli

交互式命令行工具。

- `ClawCliApplication`：Spring Boot 入口，Picocli 子命令注册
- `ReplLoop`：JLine 3 终端，支持历史记录和行编辑
- `PromptCommand`：单次对话，工具调用循环
- `StreamRenderer`：SSE 事件实时渲染
- `MarkdownAnsiRenderer`：Markdown → ANSI 颜色

主要依赖：`spring-boot-starter`、`picocli`、`jline`

### claw-analog

CI 自动化代理。

- `AnalogAgent`：任务执行核心，`FULL_ACCESS` 模式，最多 20 轮工具调用
- `NdjsonWriter`：追加模式 NDJSON 事件写入器
- `ClawAnalogApplication`：Picocli 入口

---

## 开发指南

### 添加新工具

1. 实现 `ClawTool` 接口：

```java
@Component
public class MyTool implements ClawTool {

    @Override
    public String getName() { return "my_tool"; }

    @Override
    public ToolDefinitionDTO getSchema() {
        // 定义 JSON Schema
    }

    @Override
    public ToolResultDTO execute(JsonNode input, PermissionContext ctx) {
        // 实现工具逻辑
        return ToolResultDTO.ok("结果");
    }
}
```

2. 加上 `@Component`，Spring 自动注册到 `ToolRegistry`。

3. 补充单元测试。

### 配置日志级别

```bash
# 开启 claw 详细调试日志
java -Dlogging.level.com.claw=DEBUG -jar claw-cli.jar

# 静默模式（仅 ERROR）
java -Dlogging.level.com.claw=ERROR -jar claw-cli.jar
```

### 技术栈

| 组件 | 选型 |
|------|------|
| 语言 | Java 8 |
| 框架 | Spring Boot 2.7.18 |
| 构建 | Maven 多模块 |
| CLI 解析 | Picocli 4.7.5 |
| 终端交互 | JLine 3.23.0 |
| HTTP 客户端 | OkHttp3 4.12.0 |
| JSON | Jackson 2.15.4 |
| 测试 | JUnit 5.9.3 + Mockito 4.11.0 |
| 日志 | SLF4J + Logback |

---

## 联系方式

- 微信：allenu
- 邮箱：3433256865@qq.com
