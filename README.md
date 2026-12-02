# java-demo-ai · Spring AI + Spring Cloud Web 版 AI Chat

> 一个**经过真实编译、自动化测试、真实大模型调用与跨环境部署验证**的 Spring Cloud 多模块示例工程。
> 完整技术博客见仓库根目录 [`Spring-AI-SpringCloud-Web-AIChat-技术博客.md`](./Spring-AI-SpringCloud-Web-AIChat-技术博客.md)（第 13 节为全部核心源码的逐段讲解）。

仓库地址：`https://pa.master336.cn:3080/share/java-demo-ai.git`

---

## 1. 它解决什么问题

- 用 **Spring AI 的 OpenAI 兼容协议**把「接入多家大模型」退化成「改一段 YAML」：千问 / DeepSeek / 智谱 / Moonshot / OpenAI / 本地 Ollama 共用同一套 `ChatClient` 代码。
- 用 **Spring Cloud Gateway + Nacos** 组成微服务架构，而不是单体 Spring Boot；默认 profile 用静态路由，`nacos` profile 切 `lb://` 服务发现，两种模式都实测通过。
- 提供浏览器可直接使用的 Web 聊天页，支持 **同步 JSON** 与 **SSE 流式打字机**、多轮会话记忆、按请求覆盖模型名。
- 所有密钥走环境变量，源码 / 配置 / 文档 / 仓库中均不含任何真实 API Key。

## 2. 架构

```mermaid
flowchart LR
    B[浏览器 index.html] -->|HTTP / SSE| G[ai-chat-gateway :9000]
    G -->|Path=/api/**| S[ai-chat-service :8081]
    G -.->|nacos profile: lb://ai-chat-service| S
    S --> N[(Nacos 2.4.3 :8848)]
    G --> N
    S -->|OpenAI 兼容协议 HTTPS| M[千问 / DeepSeek / 智谱<br/>Moonshot / OpenAI / Ollama]
```

| 模块 | 端口 | 职责 |
| --- | --- | --- |
| `ai-chat-common` | — | 契约层：DTO 与统一响应，框架中立 |
| `ai-chat-service` | 8081 | 多模型路由、Prompt 组装、会话、同步/流式、Web 页面 |
| `ai-chat-gateway` | 9000 | 统一入口、CORS、`X-Request-Id` 链路日志、路由 |

## 3. 版本矩阵（来自 Maven Central 元数据 + Spring AI 官方兼容表）

| 组件 | 版本 |
| --- | --- |
| JDK | 21 |
| Spring Boot | 3.5.16 |
| Spring Cloud | 2025.0.3 |
| Spring Cloud Alibaba | 2025.0.0.0 |
| Spring AI | 1.1.8 |
| Nacos | 2.4.3 |

> 刻意不选 Spring AI 2.x / Boot 4.x：Boot 4 的 Jackson 3 适配、网关 starter 更名等迁移成本会破坏「可验证」这一前提。详见博客第 2 节。

## 4. 目录结构

```
.
├── README.md
├── Spring-AI-SpringCloud-Web-AIChat-技术博客.md   # 完整技术博客（含第 13 节核心源码全解）
├── docs/verification/                          # 端到端验证原始响应
├── ai-chat-platform/
│   ├── pom.xml                                  # 父 POM：四 BOM 版本矩阵
│   ├── ai-chat-common/                           # DTO / ApiResponse
│   ├── ai-chat-service/
│   │   ├── pom.xml
│   │   └── src/main/
│   │       ├── java/.../service/
│   │       │   ├── config/{AiChatProperties,MultiModelConfig,WebConfig}.java
│   │       │   ├── core/{ModelRegistry,ConversationStore,ChatService,...}.java
│   │       │   └── web/{ChatController,GlobalExceptionHandler}.java
│   │       └── resources/{application.yml,application-nacos.yml,static/index.html}
│   └── ai-chat-gateway/
│       └── src/main/
│           ├── java/.../gateway/{AiChatGatewayApplication,RequestAuditFilter}.java
│           └── resources/{application.yml,application-nacos.yml}
└── .gitignore
```

## 5. 快速开始

### 5.1 构建与测试

```bash
git clone https://pa.master336.cn:3080/share/java-demo-ai.git
cd java-demo-ai/ai-chat-platform

mvn -B clean test          # 24 个测试（service 22 + gateway 2）
mvn -B -DskipTests package # 生成两个可执行 fat jar
```

要求：JDK 21、Maven 3.6.3+。

### 5.2 注入密钥并启动

```bash
export QWEN_API_KEY='<你的 API Key>'      # Windows: set QWEN_API_KEY=...
java -jar ai-chat-service/target/ai-chat-service-1.0.0.jar
java -jar ai-chat-gateway/target/ai-chat-gateway-1.0.0.jar
```

浏览器打开 <http://localhost:9000/>。

> 不设置任何密钥也能正常启动：`/api/models` 会把所有 provider 标记为不可用，健康检查返回 `DEGRADED`，不会因缺一个厂商的密钥导致服务起不来。

### 5.3 可选：Nacos 注册发现模式

先启动 Nacos 2.4.3 standalone，然后两个服务都加 `--spring.profiles.active=nacos`，Gateway 走 `lb://ai-chat-service`。

### 5.4 快速自测

```bash
curl -X POST http://localhost:9000/api/chat \
  -H 'Content-Type: application/json' \
  -d '{"provider":"qwen","message":"用一句话介绍 Spring AI"}'

curl -N -X POST http://localhost:9000/api/chat/stream \
  -H 'Content-Type: application/json' \
  -d '{"provider":"qwen","message":"数到 5"}'
```

## 6. 接入新的大模型

编辑 `ai-chat-service/src/main/resources/application.yml`，在 `app.ai.providers` 下新增一段即可，**无需改 Java 代码**：

```yaml
      deepseek:
        base-url: https://api.deepseek.com/v1
        api-key: ${DEEPSEEK_API_KEY:}
        model: deepseek-chat
        completions-path: /chat/completions
        enabled: true
        streaming: true
```

| provider | base-url | 默认 model |
| --- | --- | --- |
| qwen（实测） | `https://maas.qianwenaiapi.com/compatible-mode/v1` | `qwen-plus` |
| 千问官方 DashScope | `https://dashscope.aliyuncs.com/compatible-mode/v1` | `qwen-plus` |
| DeepSeek | `https://api.deepseek.com/v1` | `deepseek-chat` |
| 智谱 GLM | `https://open.bigmodel.cn/api/paas/v4` | `glm-4.6` |
| Moonshot | `https://api.moonshot.cn/v1` | `moonshot-v1-8k` |
| OpenAI | `https://api.openai.com/v1` | `gpt-4o-mini` |
| Ollama（本地） | `http://127.0.0.1:11434/v1` | `qwen2.5:7b` |

> Anthropic Claude / Gemini 等非 OpenAI 兼容协议需要专用 starter，见博客 6.1 节。

## 7. HTTP 接口

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| POST | `/api/chat` | 同步，返回 `ApiResponse<ChatResponse>` |
| POST | `/api/chat/stream` | SSE，逐块 `data: {...}` |
| GET | `/api/models` | 可用厂商列表（**不含密钥**） |
| GET | `/api/health` | 状态 / 默认 provider / 活跃会话数 |
| DELETE | `/api/conversations/{id}` | 清空会话 |

错误码：`40001` 未知 provider、`40002` 参数校验失败、`40003` 请求体非法、`50201` 上游模型调用失败、`50000` 内部错误。上游原始异常只进日志，不回传浏览器。

## 8. 验证结论

- `mvn -B clean test` → **24 个测试全绿**；`mvn -B -DskipTests package` → BUILD SUCCESS。
- 本地端到端：真实千问同步调用、SSE 流式、多轮会话记忆（正确回忆代号 `Alpha-7`）、错误码、网关静态页全部通过。
- Nacos 模式：服务注册 `healthy:true`，经 `lb://` 真实调用成功。
- 麒麟 V10 SP3 验证服务器：真实千问调用、SSE、经网关路由全部通过。原始响应见 `docs/verification/`。
- 测试过程中发现并修复两个真实缺陷：Prompt 漏掉当前 `UserMessage`、`appendTurn` 静默丢弃会话；均已补回归测试。

## 9. 安全约定

- 密钥使用 `${ENV_VAR:}` 占位注入，禁止写入源码、YAML 字面量、日志与异常响应。
- `.gitignore` 排除 `target/`、`_verify/`、`.workbuddy/`、`.env` 等；SSH/上传脚本与服务器连接信息不入库。
- 本次验证使用的密钥已在验证环境实际调用，建议轮换。
