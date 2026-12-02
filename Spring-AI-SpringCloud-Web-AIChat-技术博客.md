# 基于 Spring AI + Spring Cloud 构建 Web 版 AI Chat：多模型接入、流式对话与全链路验证

> 本文不是「照着文档抄一遍」的示例工程。文中所有 Java 代码、YAML 配置、前端页面都在 **JDK 21 + Spring Boot 3.5.16** 下真实编译、跑过自动化测试，并**真实调用千问大模型**完成了同步、SSE 流式、多轮会话、网关路由、Nacos 服务发现，以及麒麟 Linux 验证服务器上的跨环境部署。所有验证命令与真实响应见第 9 节。
>
> 密钥一律通过环境变量注入，代码、配置、博客、提交内容中均不含任何真实 API Key。
>
> **完整源码已提交至 `https://pa.master336.cn:3080/share/java-demo-ai.git`**。本文第 13 节给出全部核心类的完整源码与逐段解释，可与仓库逐字对照。

---

## 0. 交付物一览

| 内容 | 路径 |
| --- | --- |
| **Git 仓库** | `https://pa.master336.cn:3080/share/java-demo-ai.git`（`main` 分支，含全部源码、本文、README 与验证证据） |
| 可运行的多模块工程 | `ai-chat-platform/`（`ai-chat-common` / `ai-chat-service` / `ai-chat-gateway`） |
| 可执行 fat jar | `ai-chat-service/target/ai-chat-service-1.0.0.jar`、`ai-chat-gateway/target/ai-chat-gateway-1.0.0.jar` |
| 本文 | `Spring-AI-SpringCloud-Web-AIChat-技术博客.md` |
| 验证证据归档 | `docs/verification/`（`e2e-evidence-*.txt`、`server-e2e-evidence.txt`；SSH/上传脚本与服务器连接信息不入库） |
| 验证服务器 | `192.168.1.11`（麒麟 V10 SP3），已部署 `/opt/aichat/`，服务运行中 |

**结论**：用 Spring AI 的 OpenAI 兼容 starter 作为统一协议层，配合一个自定义的多实例注册器，可以用同一套 `ChatClient` 代码接入千问、DeepSeek、智谱、Moonshot、OpenAI、Ollama 等主流模型；Spring Cloud Gateway 承担统一入口，Nacos 承担服务发现，业务服务保持无状态（会话可外置）。整套方案在 Windows 本地与麒麟 Linux 上均验证通过。

---

## 1. 需求与范围

- Web 版 AI Chat：浏览器直接可用，支持**流式打字机效果**与同步调用。
- **多模型可切换**：一套代码接多家大模型，按 `provider` 路由，允许单次请求覆盖模型名。
- **多轮会话**：上下文自动保留，且有边界（条数上限、TTL、会话数上限）。
- **架构为 Spring Cloud**：API 网关 + 注册发现，而不是单体 Spring Boot。
- **所有代码经过验证**：编译、单元测试、集成测试、真实模型调用、跨环境部署。
- 测试模型：千问，走 OpenAI 兼容端点 `https://maas.qianwenaiapi.com/compatible-mode/v1`。

不在本文范围：RAG / 向量库、工具调用（Function Calling）、鉴权登录、计费配额。这些在文末「生产化建议」中给出演进方向。

---

## 2. 版本选型：先查仓库，再写代码

Spring 生态最容易出现的事故是「版本对不上」。本次没有凭印象选版本，而是直接读取 Maven Central 的 `maven-metadata.xml`，并核对 Spring AI README 的兼容表：

| 组件 | 选定版本 | 依据 |
| --- | --- | --- |
| JDK | 21.0.2 | 本机 `JAVA_HOME=D:\Programs\Java\jdk-21`；验证服务器 `/opt/jdk/jdk-21.0.2` |
| Spring Boot | 3.5.16 | Maven Central 上 3.5.x 最新 GA |
| Spring Cloud | 2025.0.3 | 对应 Boot 3.5.x 的 GA 线 |
| Spring Cloud Alibaba | 2025.0.0.0 | 官方对应 Spring Cloud 2025.0.x / Boot 3.5.x |
| **Spring AI** | **1.1.8** | **README 明确：Spring AI 1.1.x ↔ Spring Boot 3.5.x** |
| Nacos | 2.4.3 | 本机 `D:\Programs\nacos2.4.3` |

元数据里当时还存在更新的 Spring AI 2.1.0 / Boot 4.2.0 / Cloud 2026.0.0，但**没有选**，原因是：Spring AI 2.x 对应 Boot 4.x，而 Boot 4 存在 Jackson 3 适配、网关 starter 更名、部分生态组件未跟上等迁移成本；对一个要「跑通并验证」的工程，稳定可验证的 1.1.x + 3.5.x 是更合适的基线。博客中同时给出升级路径的判断信号。

父 POM 用四个 BOM 锁定版本，注意 **Spring AI BOM 只管 Spring AI 自身依赖，Boot 版本仍由 Boot BOM 管理**：

```xml
<properties>
    <java.version>21</java.version>
    <maven.compiler.release>21</maven.compiler.release>
    <spring-boot.version>3.5.16</spring-boot.version>
    <spring-cloud.version>2025.0.3</spring-cloud.version>
    <spring-cloud-alibaba.version>2025.0.0.0</spring-cloud-alibaba.version>
    <spring-ai.version>1.1.8</spring-ai.version>
</properties>

<dependencyManagement>
    <dependencies>
        <dependency><groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-dependencies</artifactId>
            <version>${spring-boot.version}</version><type>pom</type><scope>import</scope></dependency>
        <dependency><groupId>org.springframework.cloud</groupId>
            <artifactId>spring-cloud-dependencies</artifactId>
            <version>${spring-cloud.version}</version><type>pom</type><scope>import</scope></dependency>
        <dependency><groupId>com.alibaba.cloud</groupId>
            <artifactId>spring-cloud-alibaba-dependencies</artifactId>
            <version>${spring-cloud-alibaba.version}</version><type>pom</type><scope>import</scope></dependency>
        <dependency><groupId>org.springframework.ai</groupId>
            <artifactId>spring-ai-bom</artifactId>
            <version>${spring-ai.version}</version><type>pom</type><scope>import</scope></dependency>
        <dependency><groupId>com.example.aichat</groupId>
            <artifactId>ai-chat-common</artifactId><version>${project.version}</version></dependency>
    </dependencies>
</dependencyManagement>
```

> 用 `javap` 核对过 1.1.8 的真实类名：`OpenAiApi` 位于 **`org.springframework.ai.openai.api.OpenAiApi`**（不是旧包名 `org.springframework.ai.openai.OpenAiApi`）。这类细节靠记忆写会直接编译失败。

---

## 3. 架构设计

```mermaid
flowchart LR
    B[浏览器 index.html] -->|HTTP / SSE| G[ai-chat-gateway :9000<br/>Spring Cloud Gateway]
    G -->|Path=/api/**| S[ai-chat-service :8081<br/>Spring Boot + Spring AI]
    G -->|lb://ai-chat-service| S
    S --> R[(Nacos 2.4.3 :8848<br/>注册发现)]
    G --> R
    S -->|OpenAI 兼容协议 HTTPS| Q[千问 / DeepSeek / 智谱<br/>/ Moonshot / OpenAI / Ollama]
```

| 层 | 组件 | 职责 | 关键设计 |
| --- | --- | --- | --- |
| 接入层 | `ai-chat-gateway` | 统一入口、CORS、链路日志、路由 | **不缓冲响应体**，SSE 逐块透传；全局过滤器加 `X-Request-Id` |
| 注册层 | Nacos 2.4.3 | 服务注册发现 | 默认 profile 用静态 URI，无需注册中心即可验证；`nacos` profile 切换 `lb://` |
| 业务层 | `ai-chat-service` | 多模型路由、Prompt 组装、会话、同步/流式 | 无状态设计，会话可外置；每个 provider 一个 `ChatClient` |
| 契约层 | `ai-chat-common` | DTO 与统一响应 | 只依赖 `jakarta.validation-api`，框架中立 |
| 模型层 | 各家 OpenAI 兼容端点 | Chat Completion | 统一 `OpenAiApi` + `OpenAiChatModel` |

**两种运行模式**（同一份代码，靠 profile 切换，便于验证与灰度）：

- 默认：`discovery.enabled=false`，Gateway 用 `uri: http://127.0.0.1:8081` 静态路由。
- `--spring.profiles.active=nacos`：服务注册到 Nacos，Gateway 用 `uri: lb://ai-chat-service` 走负载均衡。

---

## 4. 工程结构

```
ai-chat-platform/
├── pom.xml                          # 父 POM：版本矩阵
├── ai-chat-common/                   # 契约层
│   └── src/main/java/.../common/
│       ├── api/ApiResponse.java
│       └── dto/{ChatRequest,ChatResponse,ModelDescriptor,StreamChunk}.java
├── ai-chat-service/                   # 业务层 :8081
│   └── src/main/
│       ├── java/.../service/
│       │   ├── AiChatServiceApplication.java
│       │   ├── config/{AiChatProperties,MultiModelConfig,WebConfig}.java
│       │   ├── core/{ModelRegistry,ConversationStore,ChatService,
│       │   │        UnknownProviderException,ModelCallException}.java
│       │   └── web/{ChatController,GlobalExceptionHandler}.java
│       └── resources/
│           ├── application.yml        # 全部厂商配置（密钥走环境变量）
│           ├── application-nacos.yml
│           └── static/index.html      # Web 聊天页面
└── ai-chat-gateway/                   # 网关层 :9000
    └── src/main/
        ├── java/.../gateway/{AiChatGatewayApplication,RequestAuditFilter}.java
        └── resources/{application.yml,application-nacos.yml}
```

---

## 5. Spring AI 1.1.8 的核心抽象

一套最小可用的调用链：

```java
OpenAiApi api = OpenAiApi.builder()
        .baseUrl("https://maas.qianwenaiapi.com/compatible-mode/v1")
        .apiKey(System.getenv("QWEN_API_KEY"))
        .completionsPath("/chat/completions")
        .build();

OpenAiChatOptions options = OpenAiChatOptions.builder()
        .model("qwen-plus").temperature(0.7).maxTokens(2048).build();

ChatModel chatModel = OpenAiChatModel.builder()
        .openAiApi(api).defaultOptions(options).build();

String answer = ChatClient.create(chatModel)
        .prompt().user("你好").call().content();
```

| 抽象 | 作用 |
| --- | --- |
| `OpenAiApi` | 底层 HTTP 客户端，负责 `/chat/completions` 同步与 SSE 流式请求 |
| `OpenAiChatModel` | `ChatModel` 实现，把 `Prompt` 转成厂商请求、把响应转成 `ChatResponse` |
| `ChatClient` | 流式 Fluent API：`prompt().messages(...).options(...).call()/stream()` |
| `Prompt` / `Message` | 消息列表（`SystemMessage` / `UserMessage` / `AssistantMessage`） |
| `OpenAiChatOptions` | 模型名、temperature、maxTokens 等，可按请求覆盖 |

**关键限制**：Spring Boot 的 OpenAI starter 自动配置只会根据 `spring.ai.openai.*` 创建**一个** `ChatModel`。多模型网关需要多个实例，因此本文显式 `exclude` 掉相关自动配置，改为自己注册（见下一节）。

另有两个工程决策：

- **不做静默自动重试**：Chat Completion 非幂等，自动重试可能重复计费、重复输出。构造 `ChatModel` 时传入 `NeverRetryPolicy`，重试策略交给调用方按错误类型决定。
- **显式超时**：`RestClient` 设 connect 10s / read `request-timeout`；`WebClient`（流式）设 `responseTimeout`。避免上游挂起拖死线程或连接。

---

## 6. 各类大模型的接入配置（重点）

### 6.1 为什么一套代码能接多家

国内主流厂商基本都提供 **OpenAI 兼容模式**，即 `POST {base-url}/chat/completions` + `Authorization: Bearer {key}` + 标准请求/响应体。Spring AI 的 `spring-ai-starter-model-openai` 允许自定义 `baseUrl`、`apiKey`、`completionsPath`，于是「换厂商」退化成「换一段 YAML」，不需要改 Java 代码，也不需要为每家引入一个 starter。

> 例外：Anthropic Claude、Google Gemini 等原生协议不兼容 OpenAI 格式，需要 `spring-ai-starter-model-anthropic` / `...vertex-ai-gemini` 等专用 starter。本文的 `ModelRegistry` 已按 `provider -> ChatClient` 解耦，接入时新增一种构造分支即可。

### 6.2 接入配置表

| provider | base-url | 默认 model | completionsPath | 备注 |
| --- | --- | --- | --- | --- |
| **qwen（本次实测）** | `https://maas.qianwenaiapi.com/compatible-mode/v1` | `qwen-plus` | `/chat/completions` | 千问 OpenAI 兼容端点，已验证同步 + SSE |
| 千问官方 DashScope | `https://dashscope.aliyuncs.com/compatible-mode/v1` | `qwen-plus` | `/chat/completions` | 官方兼容模式，改 base-url 即可切换 |
| DeepSeek | `https://api.deepseek.com/v1` | `deepseek-chat` | `/chat/completions` | 环境变量 `DEEPSEEK_API_KEY` |
| 智谱 GLM | `https://open.bigmodel.cn/api/paas/v4` | `glm-4.6` | `/chat/completions` | 环境变量 `ZHIPU_API_KEY` |
| Moonshot | `https://api.moonshot.cn/v1` | `moonshot-v1-8k` | `/chat/completions` | 环境变量 `MOONSHOT_API_KEY` |
| OpenAI | `https://api.openai.com/v1` | `gpt-4o-mini` | `/chat/completions` | 环境变量 `OPENAI_API_KEY` |
| Ollama（本地） | `http://127.0.0.1:11434/v1` | `qwen2.5:7b` | `/chat/completions` | 无需真实密钥，填占位值即可 |

### 6.3 完整配置（`application.yml` 节选）

```yaml
spring:
  autoconfigure:
    # 单模型自动配置会与我们的多实例冲突，必须关闭
    exclude:
      - org.springframework.ai.model.openai.autoconfigure.OpenAiChatAutoConfiguration
      - org.springframework.ai.model.openai.autoconfigure.OpenAiEmbeddingAutoConfiguration
      - org.springframework.ai.model.openai.autoconfigure.OpenAiImageAutoConfiguration
      - org.springframework.ai.model.openai.autoconfigure.OpenAiAudioSpeechAutoConfiguration
      - org.springframework.ai.model.openai.autoconfigure.OpenAiAudioTranscriptionAutoConfiguration
      - org.springframework.ai.model.openai.autoconfigure.OpenAiModerationAutoConfiguration
      - org.springframework.ai.model.chat.client.autoconfigure.ChatClientAutoConfiguration

app:
  ai:
    default-provider: qwen
    request-timeout: 90s
    max-history-messages: 20
    conversation-ttl: 2h
    max-conversations: 1000
    providers:
      qwen:
        base-url: ${QWEN_BASE_URL:https://maas.qianwenaiapi.com/compatible-mode/v1}
        api-key: ${QWEN_API_KEY:}          # 仅环境变量，绝不写死
        model: ${QWEN_MODEL:qwen-plus}
        completions-path: /chat/completions
        enabled: true
        streaming: true
        temperature: 0.7
        max-tokens: 2048
      deepseek:
        base-url: https://api.deepseek.com/v1
        api-key: ${DEEPSEEK_API_KEY:}
        model: deepseek-chat
        enabled: false                      # 设置环境变量并改为 true 即启用
      # zhipu / moonshot / openai / ollama 同理，见工程内 application.yml
```

**安全约定**：`api-key: ${XXX_API_KEY:}` 空默认值。启动时若某 provider 没有密钥，会跳过注册并在 `/api/models` 里显示 `enabled=false`，**不会因为缺一个厂商的密钥导致整个服务起不来**。启动命令示例（本地）：

```bash
export QWEN_API_KEY='<你的 API Key>'
java -jar ai-chat-service/target/ai-chat-service-1.0.0.jar
```

### 6.4 多模型注册器（核心代码）

`MultiModelConfig` 把 YAML 中的 provider 定义逐个转成 `ChatClient`，放进不可变的 `ModelRegistry`：

```java
@Bean
public ModelRegistry modelRegistry(AiChatProperties props) {
    Duration timeout = props.getRequestTimeout();
    Map<String, ProviderRuntime> runtimes = new LinkedHashMap<>();

    for (var entry : props.getProviders().entrySet()) {
        String id = entry.getKey();
        AiChatProperties.Provider p = entry.getValue();
        if (!p.isEnabled() || !StringUtils.hasText(p.getBaseUrl())
                || !StringUtils.hasText(p.getApiKey()) || !StringUtils.hasText(p.getModel())) {
            log.info("Provider [{}] disabled or missing credentials, skipping", id);
            continue;                       // 降级而非启动失败
        }
        try {
            OpenAiApi api = OpenAiApi.builder()
                    .baseUrl(stripTrailingSlash(p.getBaseUrl()))
                    .apiKey(p.getApiKey())
                    .completionsPath(p.getCompletionsPath())
                    .restClientBuilder(restClientBuilder(timeout))   // 同步超时
                    .webClientBuilder(webClientBuilder(timeout))    // 流式超时
                    .build();

            OpenAiChatModel chatModel = OpenAiChatModel.builder()
                    .openAiApi(api)
                    .defaultOptions(defaultOptions(p))
                    .retryTemplate(noRetryTemplate())               // 不重试非幂等调用
                    .observationRegistry(ObservationRegistry.NOOP)
                    .build();

            runtimes.put(id, new ProviderRuntime(id, p, ChatClient.create(chatModel)));
            log.info("Registered provider [{}]: model={}, baseUrl={}", id, p.getModel(), p.getBaseUrl());
        } catch (RuntimeException ex) {
            log.error("Failed to register provider [{}], it will be unavailable: {}", id, ex.toString());
        }
    }
    return new ModelRegistry(props, runtimes);
}
```

`ModelRegistry.require(provider)` 做路由与校验；`descriptors()` 返回**不含密钥**的公开视图供前端下拉框使用。请求里的 `model` 字段允许单次覆盖模型名（如临时切 `qwen-max`），由 `ChatService` 构造完整 `OpenAiChatOptions`，不依赖框架内部的 options 合并行为。

---

## 7. 业务实现要点

### 7.1 同步 + 流式共用一套策略

```java
public ChatResponse chat(ChatRequest request) {
    var runtime = resolve(request);
    String conversationId = conversations.resolve(request.conversationId());
    List<Message> messages = buildPrompt(conversationId, request);   // system + 历史 + 当前 user
    long start = System.nanoTime();
    var upstream = runtime.chatClient().prompt()
            .messages(messages).options(requestOptions(runtime, request))
            .call().chatResponse();
    String content = extractContent(upstream);
    conversations.appendTurn(conversationId, request.message(), content);
    return new ChatResponse(runtime.id(), resolveModel(runtime, request),
            conversationId, content, elapsedMs, extractTotalTokens(upstream));
}

public Flux<StreamChunk> stream(ChatRequest request) {
    // 与同步路径共享 resolve / buildPrompt / options / 超时 / 错误策略
    StringBuilder answer = new StringBuilder();
    return runtime.chatClient().prompt()
            .messages(messages).options(options)
            .stream().content()
            .map(delta -> { answer.append(delta); return StreamChunk.delta(delta); })
            .concatWith(Flux.defer(() -> {
                conversations.appendTurn(...);          // 只有整段成功才落会话
                return Flux.just(StreamChunk.finish(...));
            }))
            .timeout(properties.getRequestTimeout())
            .onErrorResume(ex -> Flux.just(StreamChunk.failure(safeError(ex))));
}
```

三个容易踩的点：

1. **历史里不含当前消息**：`snapshot()` 只返回已完成的轮次，必须显式 `messages.add(new UserMessage(request.message()))`，否则模型只看到 system 和历史，收不到这次提问（本次测试真的抓到了这个 bug，见第 8 节）。
2. **失败不落库**：只有 `call()` 成功或流完整结束才 `appendTurn`，异常路径不污染上下文。
3. **SSE 错误也要成帧**：`onErrorResume` 把异常转成 `{"done":true,"error":"..."}` 事件，前端才能显示错误而不是一直转圈。

### 7.2 会话记忆：有界、线程安全、可替换

`ConversationStore` 用 `ConcurrentHashMap` + 每个会话内 `synchronized` 保证 happens-before；消息数按「用户/助手成对」截断；TTL 与会话总数上限防止内存泄漏；客户端传入的 `conversationId` 用正则 `^[A-Za-z0-9_-]{1,128}$` 校验，不合法则生成 UUID，避免外部输入直接当 key。

> 集群部署时把这一个组件换成 Redis 实现即可，`ChatService` 不需要改动——这是保持业务层无状态的关键。

### 7.3 SSE 接口与前端

后端用 Spring MVC 的响应式返回类型，无需手写 `SseEmitter` 与线程管理：

```java
@PostMapping(value = "/chat/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
public Flux<StreamChunk> stream(@Valid @RequestBody ChatRequest request) {
    return chatService.stream(request);
}
```

前端用 `fetch` + `ReadableStream` 手动解析 SSE（`EventSource` 不支持 POST），按 `\n\n` 切帧、取 `data:` 行、`JSON.parse` 后逐块 `textContent +=`（不用 `innerHTML`，避免 XSS）。完整页面见 `static/index.html`。

### 7.4 网关：只加头，不碰 body

```java
public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
    String requestId = ...;                        // X-Request-Id
    ServerHttpRequest request = exchange.getRequest().mutate()
            .header(REQUEST_ID, requestId).build();
    exchange.getResponse().getHeaders().set(REQUEST_ID, requestId);
    long start = System.nanoTime();
    return chain.filter(exchange.mutate().request(request).build())
            .doFinally(s -> log.info("gateway method={} path={} status={} elapsedMs={} requestId={}",
                    ...));
}
```

绝不在过滤器里读取/缓存响应体，否则 SSE 会被攒成一大块，「打字机」效果消失。

### 7.5 接口契约

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| POST | `/api/chat` | 同步，返回 `ApiResponse<ChatResponse>` |
| POST | `/api/chat/stream` | SSE，逐块 `data: {...}` |
| GET | `/api/models` | 可用厂商列表（不含密钥） |
| GET | `/api/health` | 状态 / 默认 provider / 活跃会话数 |
| DELETE | `/api/conversations/{id}` | 清空会话 |

错误码：`40001` 未知 provider、`40002` 参数校验失败、`50201` 上游模型调用失败、`50000` 内部错误；上游原始异常只进日志，不回传浏览器。

---

## 8. 测试设计，以及测试真的抓到的两个 Bug

测试共 **24 个**（service 22 + gateway 2），全部通过：

| 测试类 | 覆盖 |
| --- | --- |
| `ConversationStoreTest` | 不安全 ID、有界窗口、成对截断、TTL 淘汰、8 线程并发 |
| `MultiModelConfigTest` | 缺密钥/禁用跳过、注册不发网络请求、descriptor 不泄露密钥 |
| `ChatServiceTest` | 同步返回、多轮历史、模型覆盖、异常包装、流式逐块、流式错误降级 |
| `AiChatServiceApplicationTests` | 完整 Spring 上下文启动、`/api/health`、`/api/models`、400 错误、静态页、actuator |
| `AiChatGatewayApplicationTests` | 网关上下文启动、`RouteLocator` 路由定义 |

**Bug 1（严重）**：`ChatService` 最初直接把 `snapshot()` 的结果传给 `.messages(...)`，导致模型**收不到当前用户消息**。测试 `secondTurnCarriesPriorHistoryInThePrompt` 期望第二次调用 4 条消息（system + 历史 2 条 + 当前 user），实际只有 3 条，暴露了问题。修复方式是抽出 `buildPrompt()` 显式追加 `UserMessage`。

**Bug 2**：`ConversationStore.appendTurn()` 原先用 `get()`，会话不存在时静默丢弃，组件语义与 `snapshot()` 不一致。改为 `computeIfAbsent()`。

这两处如果不写测试、只看「接口返回 200」，很容易被当成正常——因为上游模型会基于一个只有 system prompt 的请求「自由发挥」，看起来也有回答。这也是本文坚持「行为测试 + 真实调用双重验证」的原因。

---

## 9. 全链路验证记录（真实命令与输出）

### 9.1 版本与环境侦察

- Maven Central 元数据拉取成功：Spring AI BOM 最新 `2.1.0`，Boot 最新 `4.2.0`，Cloud 最新 `2026.0.0`；选定组合见第 2 节。
- 本机：`java version "21.0.2"`、`Apache Maven 3.6.3`。
- 千问端点连通性：`GET /v1/models` → `HTTP 200`，返回 `qwen-plus`、`qwen3-coder-flash-2025-07-28` 等模型；裸 `POST /chat/completions` → `HTTP 200`，`content: "收到"`。

### 9.2 编译与测试

```bash
cd ai-chat-platform
mvn -B -DskipTests clean package     # BUILD SUCCESS（4 个模块）
mvn -B clean test                    # BUILD SUCCESS
```

实际结果：

```
Tests run: 22, Failures: 0, Errors: 0, Skipped: 0   -- ai-chat-service
Tests run:  2, Failures: 0, Errors: 0, Skipped: 0   -- ai-chat-gateway
BUILD SUCCESS
```

### 9.3 本地端到端（默认 profile，Windows）

启动：

```bash
QWEN_API_KEY='<你的 API Key>' java -jar ai-chat-service/target/ai-chat-service-1.0.0.jar
java -jar ai-chat-gateway/target/ai-chat-gateway-1.0.0.jar
```

| # | 验证项 | 真实结果 |
| --- | --- | --- |
| 1 | `/api/health` | `{"status":"UP","defaultProvider":"qwen","availableProviders":["qwen"]}` |
| 2 | `/api/models` | 返回 6 个 provider，仅 `qwen` 为 `enabled:true`，无任何 apiKey 字段 |
| 3 | 同步 `/api/chat` | `"Spring AI 是一个由 Spring 官方推出的开源框架…"`，`elapsedMs:3103`，`totalTokens:130` |
| 4 | 未知 provider | `HTTP 400`，`{"code":40001,"message":"… available=[qwen]"}` |
| 5 | 空消息 | `HTTP 400`，`{"code":40002,"message":"message: message must not be blank"}` |
| 6 | SSE `/api/chat/stream` | 5 个事件：4 个 `delta`（`"1"`、`" 2 "`、`"3 4"`、`" 5"`）+ 1 个 `done`，`HTTP 200` |
| 7 | 多轮会话 | 第 1 轮告知「代号 Alpha-7」，第 2 轮同 `conversationId` 回答 **`Alpha-7`** |
| 8 | 经网关 `:9000` | `/api/models`、`/api/chat`（`"网关"`）、`/` 静态页（`10086` 字节）全部 200 |

原始响应见 `docs/verification/e2e-evidence-part1.txt`、`e2e-evidence-stream.txt`、`e2e-evidence-memory.txt`、`e2e-evidence-gateway.txt`。

### 9.4 Nacos 注册发现模式

启动本地 Nacos 2.4.3（`-m standalone`，JDK 21 正常），再以 `--spring.profiles.active=nacos` 重启两个服务：

```
GET /nacos/v1/ns/service/list  ->  {"count":2,"doms":["ai-chat-service","ai-chat-gateway"]}
GET /nacos/v1/ns/instance/list?serviceName=ai-chat-service
  -> hosts: [{"ip":"192.168.243.1","port":8081,"healthy":true,"enabled":true,
              "metadata":{"preserved.register.source":"SPRING_CLOUD"}}]
POST http://127.0.0.1:9000/api/chat (经 lb://ai-chat-service)
  -> {"content":"注册中心","elapsedMs":1349,"totalTokens":43}
GET http://127.0.0.1:9000/  -> HTTP 200，静态页面
```

证据：`docs/verification/e2e-evidence-nacos.txt`。

### 9.5 麒麟 Linux 验证服务器跨环境验证

服务器：`Linux nas.kylinv10sp3.server01 4.19.90-52.70.v2207.ky10.x86_64`，Kylin V10 SP3，`/opt/jdk/jdk-21.0.2`，10 GB 内存，无 Maven（直接跑 fat jar），网络可达 Maven Central 与千问端点。

- 上传两个 jar，`SFTP` 分块上传后核对字节数：`58,310,082` / `55,585,057`，与本地完全一致。
- 启动后服务与网关均 `UP`，`8081/9000` 正常监听。

```
=== A) /api/health ===   {"status":"UP","availableProviders":["qwen"]}
=== B) /api/models ===   6 个 provider
=== C) 真实千问同步调用 === {"content":"麒麟验证","elapsedMs":974,"totalTokens":43}
=== D) SSE 流式 ===      3 个 delta("1"," 2 ","3") + 1 个 done 事件
=== E) 经网关调用 ===    {"content":"路由","elapsedMs":279,"totalTokens":41}
```

证据：`docs/verification/server-e2e-evidence.txt`。验证结束后已清理远端进程列表中出现过的明文密钥 shell，并确认无残留。

---

## 10. 踩坑记录

| 现象 | 根因 | 修复 |
| --- | --- | --- |
| `OpenAiApi` 编译报找不到类 | 1.1.8 中包名改为 `org.springframework.ai.openai.api.OpenAiApi` | 用 `javap` 核对真实签名后再写代码 |
| 多个 `ChatModel` 导致上下文冲突 / 自动配置抢占 | Boot 自动配置只支持单模型 | `spring.autoconfigure.exclude` 关闭 7 个自动配置类，自己注册 |
| 模型收不到用户提问 | `snapshot()` 只含历史，未追加当前 `UserMessage` | 抽 `buildPrompt()` 显式追加，并加回归测试 |
| 某些会话历史丢失 | `appendTurn` 用 `get()` 静默跳过 | 改 `computeIfAbsent` |
| `/actuator/gateway/routes` 被代理到后端返回 500 | `Path=/**` catch-all 把 actuator 也吞了 | UI 路由收窄为 `Path=/,/index.html,/favicon.ico` |
| Gateway actuator 端点 404 | 新版端点默认未暴露 | 测试改用 `RouteLocator` 直接断言路由定义 |
| 大文件 SFTP `put` 报 `No such file` | 远端 SFTP 对默认 `put` 确认行为异常 | 改为 `sftp.file()` 分块写 + `stat` 校验字节数 |
| SSH 后台启动命令一直不返回 | 后台进程持有 SSH channel，stdout 不 EOF | 增加即发即返回的会话模式，配合 `nohup` |

---

## 11. 生产化建议

1. **密钥管理**：环境变量只是最低要求；生产用密钥管理系统 / K8s Secret，启动时注入，禁止进镜像、配置仓库、日志与异常响应。本文验证用的密钥建议在验证结束后轮换。
2. **会话外置**：单机 `ConcurrentHashMap` 只适合验证；多实例部署换 Redis（设置 TTL），或引入 Spring AI 的 `ChatMemory` 抽象并做持久化。
3. **超时与重试**：本文显式关闭了对非幂等 LLM 调用的自动重试；如确需重试，只对连接超时/429/5xx 且带退避与幂等键，避免重复计费。
4. **限流与配额**：在 Gateway 层按用户/API Key 做令牌桶，记录 token 用量（`ChatResponse.getMetadata().getUsage().getTotalTokens()` 已可取得），防止单个用户打爆额度。
5. **可观测性**：`X-Request-Id` 贯穿网关与服务；接入 Micrometer / OpenTelemetry，记录 provider、model、首 token 延迟、总耗时、token 数、错误率。
6. **输入与输出安全**：外部输入做长度与字符校验（已做），前端用 `textContent` 渲染（已做），生产环境把 CORS 的 `*` 换成明确白名单，并补认证鉴权。
7. **优雅停机**：`server.shutdown=graceful` + `timeout-per-shutdown-phase`，避免正在进行的 SSE 流被硬切断。
8. **何时升级到 Spring AI 2.x / Boot 4.x**：当依赖的生态组件（网关、持久化、监控）都完成 Boot 4 适配，且需要 2.x 的新特性时再评估；届时先做依赖树与 Jackson 3 兼容性验证。

---

## 12. 一键复现

源码仓库：`https://pa.master336.cn:3080/share/java-demo-ai.git`（`main` 分支）。

```bash
# 0) 获取源码
git clone https://pa.master336.cn:3080/share/java-demo-ai.git
cd java-demo-ai

# 1) 构建 + 测试（JDK 21 + Maven 3.6.3+）
cd ai-chat-platform
mvn -B clean test
mvn -B -DskipTests package

# 2) 启动（默认 profile，静态路由）
export QWEN_API_KEY='<你的 API Key>'
java -jar ai-chat-service/target/ai-chat-service-1.0.0.jar
java -jar ai-chat-gateway/target/ai-chat-gateway-1.0.0.jar
# 浏览器打开 http://localhost:9000/

# 3) 可选：Nacos 注册发现模式
# 先启动 Nacos 2.4.3 standalone，然后两个服务都加 --spring.profiles.active=nacos

# 4) 快速自测
curl -X POST http://localhost:9000/api/chat \
  -H 'Content-Type: application/json' \
  -d '{"provider":"qwen","message":"用一句话介绍 Spring AI"}'

curl -N -X POST http://localhost:9000/api/chat/stream \
  -H 'Content-Type: application/json' \
  -d '{"provider":"qwen","message":"数到 5"}'
```

验证服务器 `192.168.1.11` 上服务已部署在 `/opt/aichat/` 并保持运行，可直接访问 `http://192.168.1.11:9000/`。

---

## 13. 核心代码全解（完整源码 + 逐段讲解）

> 本节所有代码块**与仓库中对应文件逐字一致**；仅 `AiChatProperties`、前端页面、POM 与测试类做了标注清楚的节选，其余均为完整文件。路径相对仓库根目录，建议配合 `git clone` 后的源码对照阅读。前文第 5～7 节讲「为什么这样设计」，本节讲「代码到底长什么样、每一行在解决什么」。

阅读顺序：配置绑定 → 多模型注册 → 业务层 → Web 层 → 网关 → 前端 → 测试。

### 13.1 启动类与配置绑定

`ai-chat-platform/ai-chat-service/src/main/java/com/example/aichat/service/AiChatServiceApplication.java`（完整）：

```java
package com.example.aichat.service;

import com.example.aichat.service.config.AiChatProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication
@EnableConfigurationProperties(AiChatProperties.class)
public class AiChatServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(AiChatServiceApplication.class, args);
    }
}
```

**为什么**：`@ConfigurationProperties` 标注的类默认不是 Spring Bean，必须靠 `@EnableConfigurationProperties` 显式注册。若漏掉这一行，`MultiModelConfig` 注入 `AiChatProperties` 时会在启动期直接报 `NoSuchBeanDefinitionException`——这是「配置类写了但没生效」最常见的翻车点。

`.../config/AiChatProperties.java`（节选，省略纯 getter/setter，完整文件见仓库）：

```java
@ConfigurationProperties(prefix = "app.ai")
public class AiChatProperties {

    /** Provider used when the request does not specify one. */
    private String defaultProvider = "qwen";

    /** Per-request wall-clock budget for both blocking and streaming calls. */
    private Duration requestTimeout = Duration.ofSeconds(90);

    /** Max messages kept per conversation (protects the prompt budget). */
    private int maxHistoryMessages = 20;

    /** Idle conversations older than this are evicted. */
    private Duration conversationTtl = Duration.ofHours(2);

    /** Hard cap on in-memory conversations. */
    private int maxConversations = 1000;

    /** Logical provider id -> provider settings. LinkedHashMap keeps YAML order. */
    private Map<String, Provider> providers = new LinkedHashMap<>();

    // ... 其余为常规 JavaBean getter/setter，已省略 ...

    /** One OpenAI-compatible endpoint. */
    public static class Provider {
        private String baseUrl;
        private String apiKey;
        private String model;
        private String completionsPath = "/chat/completions";
        private boolean enabled = true;
        private boolean streaming = true;
        private Double temperature;
        private Integer maxTokens;

        // ... 常规 getter/setter，已省略 ...
    }
}
```

逐点解释：

1. **Relaxed Binding**：YAML 里的 `request-timeout: 90s` 会自动绑定到 `requestTimeout`；`90s` / `2h` 由 Spring Boot 的 `Duration` 转换器解析，无需手写 `@DurationUnit`。
2. **`Map<String, Provider>` 而不是 `List`**：provider 的 id 就是路由键（`qwen`、`deepseek`…），Map 让 `registry.require(id)` 成为 O(1) 查找；用 `LinkedHashMap` 保证 `/api/models` 返回顺序与 YAML 一致，前端下拉框顺序稳定。
3. **`Double` / `Integer` 而非 `double` / `int`**：可空才能区分「没配」与「显式配成 0」。`defaultOptions()` 里用 `!= null` 判断后才设值，避免把厂商未提供的参数硬塞成 `0.0`。
4. **密钥不进类型定义之外的任何地方**：`apiKey` 只是一个字段，值由 YAML 的 `${QWEN_API_KEY:}` 注入；空默认值让「没配密钥」成为一种合法的、可降级的启动状态。

`ai-chat-platform/ai-chat-service/src/main/resources/application.yml`（完整，本文 6.3 节只给了节选）：

```yaml
server:
  port: ${SERVER_PORT:8081}
  shutdown: graceful

spring:
  application:
    name: ai-chat-service
  main:
    web-application-type: servlet
  lifecycle:
    timeout-per-shutdown-phase: 15s
  # We build one ChatClient per provider ourselves, so Spring AI's single-model
  # auto-configuration must not run (it would also create an ambiguous ChatModel bean).
  autoconfigure:
    exclude:
      - org.springframework.ai.model.openai.autoconfigure.OpenAiChatAutoConfiguration
      - org.springframework.ai.model.openai.autoconfigure.OpenAiEmbeddingAutoConfiguration
      - org.springframework.ai.model.openai.autoconfigure.OpenAiImageAutoConfiguration
      - org.springframework.ai.model.openai.autoconfigure.OpenAiAudioSpeechAutoConfiguration
      - org.springframework.ai.model.openai.autoconfigure.OpenAiAudioTranscriptionAutoConfiguration
      - org.springframework.ai.model.openai.autoconfigure.OpenAiModerationAutoConfiguration
      - org.springframework.ai.model.chat.client.autoconfigure.ChatClientAutoConfiguration
  cloud:
    nacos:
      discovery:
        enabled: false      # enabled in the "nacos" profile

management:
  endpoints:
    web:
      exposure:
        include: health,info,metrics

app:
  ai:
    default-provider: qwen
    request-timeout: 90s
    max-history-messages: 20
    conversation-ttl: 2h
    max-conversations: 1000
    providers:
      # ---- Test provider used for the verified demo (OpenAI-compatible Qwen) ----
      qwen:
        base-url: ${QWEN_BASE_URL:https://maas.qianwenaiapi.com/compatible-mode/v1}
        api-key: ${QWEN_API_KEY:}
        model: ${QWEN_MODEL:qwen-plus}
        completions-path: /chat/completions
        enabled: true
        streaming: true
        temperature: 0.7
        max-tokens: 2048

      # ---- Additional vendors: all OpenAI-compatible, flip enabled or set the
      #      matching environment variable to activate. No code change needed. ----
      deepseek:
        base-url: https://api.deepseek.com/v1
        api-key: ${DEEPSEEK_API_KEY:}
        model: deepseek-chat
        completions-path: /chat/completions
        enabled: false
        streaming: true
        temperature: 0.7

      zhipu:
        base-url: https://open.bigmodel.cn/api/paas/v4
        api-key: ${ZHIPU_API_KEY:}
        model: glm-4.6
        completions-path: /chat/completions
        enabled: false
        streaming: true

      moonshot:
        base-url: https://api.moonshot.cn/v1
        api-key: ${MOONSHOT_API_KEY:}
        model: moonshot-v1-8k
        completions-path: /chat/completions
        enabled: false
        streaming: true

      openai:
        base-url: https://api.openai.com/v1
        api-key: ${OPENAI_API_KEY:}
        model: gpt-4o-mini
        completions-path: /chat/completions
        enabled: false
        streaming: true

      # Local model, no real key needed by Ollama but the field is required by the client.
      ollama:
        base-url: http://127.0.0.1:11434/v1
        api-key: ${OLLAMA_API_KEY:ollama}
        model: qwen2.5:7b
        completions-path: /chat/completions
        enabled: false
        streaming: true
```

逐点解释：

1. **为什么要 `exclude` 七个自动配置类**：Spring Boot 的 OpenAI starter 会按 `spring.ai.openai.*` 创建**唯一一个** `ChatModel`，而本工程要为每个 provider 各建一个。不排除的话，一是会出现多个 `ChatModel` Bean 导致按类型注入歧义，二是自动配置在没有 `spring.ai.openai.api-key` 时可能直接让上下文启动失败。`exclude` 把模型创建权完整收归 `MultiModelConfig`。
2. **`web-application-type: servlet` 却能返回 `Flux`**：Spring MVC 从 5.x 起支持响应式返回值，返回 `Flux<T>` 且 `produces=text/event-stream` 时由 Reactor 适配逐块写出，不需要把整个应用切成 WebFlux。这样 `spring-boot-starter-web` 的同步接口与 SSE 接口可以共存。
3. **`graceful` + `timeout-per-shutdown-phase: 15s`**：SSE 是长连接，硬停机把正在生成的回答拦腰截断；优雅停机给在途流一个收尾窗口。
4. **`enabled: false` 配合空密钥**：新增厂商不需要改 Java 代码，只要注入对应环境变量并把 `enabled` 改 `true`；未启用的 provider 依旧出现在 `/api/models` 中，方便前端展示「已配置但未启用」。

### 13.2 多模型注册器：整个方案的心脏

`ai-chat-platform/ai-chat-service/src/main/java/com/example/aichat/service/config/MultiModelConfig.java`（完整）：

```java
package com.example.aichat.service.config;

import com.example.aichat.service.core.ModelRegistry;
import com.example.aichat.service.core.ModelRegistry.ProviderRuntime;
import io.micrometer.observation.ObservationRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.api.OpenAiApi;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import org.springframework.retry.policy.NeverRetryPolicy;
import org.springframework.retry.support.RetryTemplate;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.netty.http.client.HttpClient;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Turns YAML provider definitions into real Spring AI {@link ChatClient} instances.
 *
 * <p>Why not rely on Spring Boot's OpenAI auto-configuration? It creates exactly ONE
 * ChatModel from {@code spring.ai.openai.*}. A multi-vendor gateway needs one client per
 * endpoint, so we build them explicitly and disable the auto-configuration in
 * application.yml. Every provider uses the same OpenAI-compatible protocol, which is
 * why a single {@link OpenAiChatModel} type covers Qwen, DeepSeek, Zhipu, Moonshot,
 * OpenAI and a local Ollama server.</p>
 */
@Configuration(proxyBeanMethods = false)
public class MultiModelConfig {

    private static final Logger log = LoggerFactory.getLogger(MultiModelConfig.class);

    @Bean
    public ModelRegistry modelRegistry(AiChatProperties props) {
        Duration timeout = props.getRequestTimeout();
        Map<String, ProviderRuntime> runtimes = new LinkedHashMap<>();

        for (Map.Entry<String, AiChatProperties.Provider> entry : props.getProviders().entrySet()) {
            String id = entry.getKey();
            AiChatProperties.Provider p = entry.getValue();

            if (!p.isEnabled()) {
                log.info("Provider [{}] disabled by configuration, skipping", id);
                continue;
            }
            if (!StringUtils.hasText(p.getBaseUrl())
                    || !StringUtils.hasText(p.getApiKey())
                    || !StringUtils.hasText(p.getModel())) {
                log.info("Provider [{}] has no baseUrl/apiKey/model, skipping (set the matching env var to enable)", id);
                continue;
            }

            try {
                OpenAiApi api = OpenAiApi.builder()
                        .baseUrl(stripTrailingSlash(p.getBaseUrl()))
                        .apiKey(p.getApiKey())
                        .completionsPath(p.getCompletionsPath())
                        .restClientBuilder(restClientBuilder(timeout))
                        .webClientBuilder(webClientBuilder(timeout))
                        .build();

                OpenAiChatModel chatModel = OpenAiChatModel.builder()
                        .openAiApi(api)
                        .defaultOptions(defaultOptions(p))
                        .retryTemplate(noRetryTemplate())
                        .observationRegistry(ObservationRegistry.NOOP)
                        .build();

                runtimes.put(id, new ProviderRuntime(id, p, ChatClient.create(chatModel)));
                log.info("Registered provider [{}]: model={}, baseUrl={}", id, p.getModel(), p.getBaseUrl());
            } catch (RuntimeException ex) {
                // A broken vendor config must not take down the whole service, but it must be loud.
                log.error("Failed to register provider [{}], it will be reported as unavailable: {}",
                        id, ex.toString());
            }
        }

        if (runtimes.isEmpty()) {
            log.warn("No usable model provider registered. Set QWEN_API_KEY (or another provider key) before starting.");
        }
        return new ModelRegistry(props, runtimes);
    }

    private static OpenAiChatOptions defaultOptions(AiChatProperties.Provider p) {
        OpenAiChatOptions.Builder builder = OpenAiChatOptions.builder().model(p.getModel());
        if (p.getTemperature() != null) {
            builder.temperature(p.getTemperature());
        }
        if (p.getMaxTokens() != null) {
            builder.maxTokens(p.getMaxTokens());
        }
        return builder.build();
    }

    private static RestClient.Builder restClientBuilder(Duration timeout) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(10));
        factory.setReadTimeout(timeout);
        return RestClient.builder().requestFactory(factory);
    }

    private static WebClient.Builder webClientBuilder(Duration timeout) {
        HttpClient httpClient = HttpClient.create().responseTimeout(timeout);
        return WebClient.builder().clientConnector(new ReactorClientHttpConnector(httpClient));
    }

    /**
     * Chat completions are NOT idempotent: an automatic retry can double-charge and
     * duplicate a user-visible answer. Retry policy therefore belongs to the caller,
     * not silently inside the model client.
     */
    private static RetryTemplate noRetryTemplate() {
        RetryTemplate template = new RetryTemplate();
        template.setRetryPolicy(new NeverRetryPolicy());
        return template;
    }

    private static String stripTrailingSlash(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }
}
```

逐段解释（按代码中出现顺序）：

| # | 代码 | 解决的问题 |
| --- | --- | --- |
| ① | `@Configuration(proxyBeanMethods = false)` | 配置类里 `@Bean` 方法之间不互相调用，关掉 CGLIB 代理可少一层运行时代理，启动更快。 |
| ② | 两道 `continue`（`!enabled` / 缺 `baseUrl·apiKey·model`） | **降级而非启动失败**：只要有一个可用 provider，服务就能起来；缺密钥的厂商只是「不可用」，不会影响其它厂商。这对多厂商网关是刚需。 |
| ③ | `OpenAiApi.builder()...completionsPath(...)` | 这套代码能接六家厂商的关键：`baseUrl` 与 `apiKey` 全部参数化，`completionsPath` 允许个别厂商路径不是 `/chat/completions`。注意 `OpenAiApi` 在 1.1.8 的包名是 `org.springframework.ai.openai.api.OpenAiApi`（本文第 2 节用 `javap` 核实过）。 |
| ④ | `restClientBuilder` / `webClientBuilder` | 同步调用走 `RestClient`（connect 10s、read = request-timeout），流式走 `WebClient`（`responseTimeout`）。**两条链路都要设超时**，否则上游挂起会拖死 Servlet 线程或长期占用 Netty 连接；`reactor-netty-http` 必须显式引入，否则流式 `WebClient` 没有可用连接器。 |
| ⑤ | `noRetryTemplate()` | Chat Completion **非幂等**：自动重试可能重复计费、重复输出。`NeverRetryPolicy` 把重试决策交还调用方（按 429/5xx 分类处理），而不是默默藏在模型客户端里。 |
| ⑥ | `ObservationRegistry.NOOP` | 示例工程不接监控系统，显式传 `NOOP` 避免自动查找 observation 相关 Bean 时产生歧义；生产环境换成真实 registry 即可打通链路追踪。 |
| ⑦ | `try/catch (RuntimeException)` + 末尾 `runtimes.isEmpty()` 告警 | 单个厂商配置写错（例如 base-url 格式非法）只让该厂商不可用，**不能拖垮整个服务**；但必须打 `error` 日志「响」，否则问题会被静默吞掉。 |

### 13.3 路由表：不可变、不泄密

`ai-chat-platform/ai-chat-service/src/main/java/com/example/aichat/service/core/ModelRegistry.java`（完整）：

```java
package com.example.aichat.service.core;

import com.example.aichat.common.dto.ModelDescriptor;
import com.example.aichat.service.config.AiChatProperties;
import org.springframework.ai.chat.client.ChatClient;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Immutable registry holding one {@link ChatClient} per usable provider.
 *
 * <p>Providers that are disabled or have no API key are intentionally absent from
 * {@code runtimes}; they are still listed by {@link #descriptors()} so the UI can show
 * what is configured. This is what makes a single codebase work with any subset of
 * model vendors.</p>
 */
public class ModelRegistry {

    public record ProviderRuntime(String id, AiChatProperties.Provider config, ChatClient chatClient) {
    }

    private final AiChatProperties properties;
    private final Map<String, ProviderRuntime> runtimes;

    public ModelRegistry(AiChatProperties properties, Map<String, ProviderRuntime> runtimes) {
        this.properties = properties;
        this.runtimes = Collections.unmodifiableMap(new LinkedHashMap<>(runtimes));
    }

    public ProviderRuntime require(String providerId) {
        ProviderRuntime runtime = runtimes.get(providerId);
        if (runtime == null) {
            throw new UnknownProviderException(providerId, runtimes.keySet());
        }
        return runtime;
    }

    public boolean isAvailable(String providerId) {
        return runtimes.containsKey(providerId);
    }

    public Set<String> availableIds() {
        return runtimes.keySet();
    }

    public AiChatProperties properties() {
        return properties;
    }

    /** Public, key-free view for GET /api/models. */
    public List<ModelDescriptor> descriptors() {
        return properties.getProviders().entrySet().stream()
                .map(entry -> {
                    String id = entry.getKey();
                    AiChatProperties.Provider p = entry.getValue();
                    return new ModelDescriptor(id, p.getModel(), p.getBaseUrl(),
                            p.isStreaming(), runtimes.containsKey(id));
                })
                .toList();
    }
}
```

**为什么**：`ProviderRuntime` 用 `record` 把「provider id + 配置 + 客户端」绑成一个不可变三元组；构造时 `unmodifiableMap(new LinkedHashMap<>(...))` 做**防御性拷贝**，注册完成后路由表不可被外部改写。`descriptors()` 是给前端的公开视图，只暴露 `id / model / baseUrl / streaming / enabled` 五个字段，**刻意不把 `apiKey` 放进 DTO**——这是「`/api/models` 可以直接暴露到网关之外」的前提。

### 13.4 业务层：同步与流式共用同一套策略

`ai-chat-platform/ai-chat-service/src/main/java/com/example/aichat/service/core/ChatService.java`（完整）：

```java
package com.example.aichat.service.core;

import com.example.aichat.common.dto.ChatRequest;
import com.example.aichat.common.dto.ChatResponse;
import com.example.aichat.common.dto.StreamChunk;
import com.example.aichat.service.config.AiChatProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import reactor.core.publisher.Flux;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Application layer: thin controller, all business decisions live here.
 *
 * <p>Both blocking and streaming paths share the same prompt assembly, per-request
 * option resolution, timeout and error policy, so behaviour cannot drift between
 * the two endpoints.</p>
 */
@Service
public class ChatService {

    private static final Logger log = LoggerFactory.getLogger(ChatService.class);

    private final ModelRegistry registry;
    private final ConversationStore conversations;
    private final AiChatProperties properties;

    public ChatService(ModelRegistry registry, ConversationStore conversations, AiChatProperties properties) {
        this.registry = registry;
        this.conversations = conversations;
        this.properties = properties;
    }

    /** Blocking call, used by POST /api/chat. */
    public ChatResponse chat(ChatRequest request) {
        ModelRegistry.ProviderRuntime runtime = resolve(request);
        String conversationId = conversations.resolve(request.conversationId());
        String model = resolveModel(runtime, request);
        List<Message> messages = buildPrompt(conversationId, request);

        long start = System.nanoTime();
        org.springframework.ai.chat.model.ChatResponse upstream;
        try {
            upstream = runtime.chatClient().prompt()
                    .messages(messages)
                    .options(requestOptions(runtime, request))
                    .call()
                    .chatResponse();
        } catch (RuntimeException ex) {
            log.warn("Blocking model call failed for provider={} model={}: {}", runtime.id(), model, ex.toString());
            throw new ModelCallException(runtime.id(), ex);
        }

        String content = extractContent(upstream);
        conversations.appendTurn(conversationId, request.message(), content);
        long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        log.info("chat done provider={} model={} elapsedMs={} tokens={}",
                runtime.id(), model, elapsedMs, extractTotalTokens(upstream));
        return new ChatResponse(runtime.id(), model, conversationId, content,
                elapsedMs, extractTotalTokens(upstream));
    }

    /** Streaming call, used by POST /api/chat/stream (text/event-stream). */
    public Flux<StreamChunk> stream(ChatRequest request) {
        ModelRegistry.ProviderRuntime runtime = resolve(request);
        String conversationId = conversations.resolve(request.conversationId());
        String model = resolveModel(runtime, request);

        if (!runtime.config().isStreaming()) {
            return Flux.just(StreamChunk.failure("Provider " + runtime.id() + " has streaming disabled"));
        }

        List<Message> messages = buildPrompt(conversationId, request);
        StringBuilder answer = new StringBuilder();

        return runtime.chatClient().prompt()
                .messages(messages)
                .options(requestOptions(runtime, request))
                .stream()
                .content()
                .map(delta -> {
                    if (delta != null) {
                        answer.append(delta);
                    }
                    return StreamChunk.delta(delta == null ? "" : delta);
                })
                // Only persist the turn after the whole stream succeeded.
                .concatWith(Flux.defer(() -> {
                    conversations.appendTurn(conversationId, request.message(), answer.toString());
                    log.info("stream done provider={} model={} chars={}", runtime.id(), model, answer.length());
                    return Flux.just(StreamChunk.finish(runtime.id(), model, conversationId));
                }))
                .timeout(properties.getRequestTimeout())
                .onErrorResume(ex -> {
                    log.warn("Streaming model call failed provider={} model={}: {}", runtime.id(), model, ex.toString());
                    return Flux.just(StreamChunk.failure(safeError(ex)));
                });
    }

    private ModelRegistry.ProviderRuntime resolve(ChatRequest request) {
        return registry.require(request.effectiveProvider(properties.getDefaultProvider()));
    }

    /**
     * The history contains only COMPLETED turns. The current user message must be
     * appended explicitly, otherwise the model is called with a system prompt and past
     * answers but never sees what was just asked.
     */
    private List<Message> buildPrompt(String conversationId, ChatRequest request) {
        List<Message> messages = new ArrayList<>(
                conversations.snapshot(conversationId, request.systemPrompt()));
        messages.add(new UserMessage(request.message()));
        return List.copyOf(messages);
    }

    private static String resolveModel(ModelRegistry.ProviderRuntime runtime, ChatRequest request) {
        return StringUtils.hasText(request.model())
                ? request.model().trim()
                : runtime.config().getModel();
    }

    /** Always pass a complete options object; do not depend on provider-side merging. */
    private static OpenAiChatOptions requestOptions(ModelRegistry.ProviderRuntime runtime, ChatRequest request) {
        AiChatProperties.Provider config = runtime.config();
        OpenAiChatOptions.Builder builder = OpenAiChatOptions.builder().model(resolveModel(runtime, request));
        if (config.getTemperature() != null) {
            builder.temperature(config.getTemperature());
        }
        if (config.getMaxTokens() != null) {
            builder.maxTokens(config.getMaxTokens());
        }
        return builder.build();
    }

    private static String extractContent(org.springframework.ai.chat.model.ChatResponse response) {
        if (response == null || response.getResult() == null || response.getResult().getOutput() == null) {
            return "";
        }
        String text = response.getResult().getOutput().getText();
        return text == null ? "" : text;
    }

    private static Integer extractTotalTokens(org.springframework.ai.chat.model.ChatResponse response) {
        if (response == null || response.getMetadata() == null || response.getMetadata().getUsage() == null) {
            return null;
        }
        return response.getMetadata().getUsage().getTotalTokens();
    }

    /** Never echo raw upstream text (may contain URLs or provider internals) to the browser. */
    private static String safeError(Throwable ex) {
        return "上游模型调用失败（" + ex.getClass().getSimpleName() + "），请稍后重试或切换模型";
    }
}
```

逐段解释：

1. **两个全限定名 `org.springframework.ai.chat.model.ChatResponse`**：因为契约层已有一个同名 DTO `com.example.aichat.common.dto.ChatResponse`，这里不 import 框架的 `ChatResponse`，而是写全限定名，避免命名冲突——这也是「契约层独立成模块」带来的典型小代价。
2. **`buildPrompt()` 是本次测试抓到的 Bug 1 的修复点**：`snapshot()` 只返回 **已完成** 的历史轮次，必须显式 `messages.add(new UserMessage(request.message()))`。否则模型只看到 system prompt 和历史回答，收不到本次提问，却仍会「自由发挥」给出一个看似正常的回答——只看 HTTP 200 根本发现不了。
3. **`requestOptions()` 每次构造完整 options**：不依赖框架内部的 `defaultOptions` 合并逻辑，请求里的 `model` 覆盖（如临时切 `qwen-max`）一定生效，行为可预测、可测试。
4. **同步路径**：`try/catch` 只包住 `call()`，把上游任意 `RuntimeException` 统一包装为 `ModelCallException`，再由异常处理器映射成 `50201`；`appendTurn` 在成功之后才执行，**失败不污染上下文**。
5. **流式路径**：`map` 逐块累积答案并发出 `delta` 事件；`concatWith(Flux.defer(...))` 保证只有上游 `Flux` **正常完成**才落会话并发出 `done` 事件。`defer` 很关键——它让「落库」发生在订阅/完成时刻，而不是组装流的时候。
6. **`.timeout(...)` + `.onErrorResume(...)`**：为整条流加墙钟预算；任何异常（含超时）都被转成**一条 `done=true, error=...` 的 SSE 帧**。如果不在服务端成帧，前端会一直等不到结束事件、转圈到天荒地老。
7. **`safeError()` 只回传异常类名**：上游报错体可能含厂商内部 URL、请求 ID 甚至回显了提示词，直接透传给浏览器是信息泄漏。

### 13.5 会话记忆：有界、线程安全、可替换

`ai-chat-platform/ai-chat-service/src/main/java/com/example/aichat/service/core/ConversationStore.java`（完整）：

```java
package com.example.aichat.service.core;

import com.example.aichat.service.config.AiChatProperties;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

/**
 * Bounded, in-memory multi-turn conversation memory.
 *
 * <p>Deliberately simple and testable: no framework ChatMemory dependency, explicit
 * happens-before via per-conversation synchronization, bounded history and TTL so a
 * chat service cannot be used as an unbounded memory leak. For a clustered Spring
 * Cloud deployment, replace this component with a Redis-backed implementation —
 * the interface used by {@link ChatService} stays the same.</p>
 */
@Component
public class ConversationStore {

    public static final String DEFAULT_SYSTEM_PROMPT =
            "你是一个专业、简洁的 AI 助手。请基于事实回答，不确定时明确说明。";

    private static final Pattern SAFE_ID = Pattern.compile("^[A-Za-z0-9_\\-]{1,128}$");
    private static final int CLEANUP_EVERY_N_ACCESS = 64;

    private final ConcurrentHashMap<String, Conversation> conversations = new ConcurrentHashMap<>();
    private final AtomicInteger accessCounter = new AtomicInteger();
    private final int maxMessages;
    private final Duration ttl;
    private final int maxConversations;

    public ConversationStore(AiChatProperties props) {
        // Keep user/assistant pairs intact.
        this.maxMessages = Math.max(2, (props.getMaxHistoryMessages() / 2) * 2);
        this.ttl = props.getConversationTtl();
        this.maxConversations = props.getMaxConversations();
    }

    /** Never trust a client-supplied id as a map key verbatim. */
    public String resolve(String requestedId) {
        return (requestedId != null && SAFE_ID.matcher(requestedId).matches())
                ? requestedId
                : UUID.randomUUID().toString();
    }

    /** Full prompt for a new turn: system message + bounded history. */
    public List<Message> snapshot(String conversationId, String systemPrompt) {
        maybeCleanup();
        Conversation conversation = conversations.computeIfAbsent(conversationId,
                id -> new Conversation(maxMessages));
        return conversation.snapshot(StringUtils.hasText(systemPrompt)
                ? systemPrompt : DEFAULT_SYSTEM_PROMPT);
    }

    /** Record a completed turn (used after both blocking and streaming calls finish). */
    public void appendTurn(String conversationId, String userText, String assistantText) {
        // Create on demand: a caller must never be able to silently drop a turn just
        // because snapshot() was not invoked first.
        Conversation conversation = conversations.computeIfAbsent(conversationId,
                id -> new Conversation(maxMessages));
        conversation.append(userText, assistantText);
    }

    public void clear(String conversationId) {
        conversations.remove(conversationId);
    }

    public int size() {
        return conversations.size();
    }

    private void maybeCleanup() {
        if (accessCounter.incrementAndGet() % CLEANUP_EVERY_N_ACCESS != 0) {
            return;
        }
        long now = System.currentTimeMillis();
        long ttlMillis = ttl.toMillis();
        conversations.entrySet().removeIf(e -> now - e.getValue().lastAccess() > ttlMillis);

        while (conversations.size() > maxConversations) {
            String oldest = null;
            long oldestAccess = Long.MAX_VALUE;
            for (var entry : conversations.entrySet()) {
                long access = entry.getValue().lastAccess();
                if (access < oldestAccess) {
                    oldestAccess = access;
                    oldest = entry.getKey();
                }
            }
            if (oldest == null) {
                break;
            }
            conversations.remove(oldest);
        }
    }

    private static final class Conversation {
        private final int maxMessages;
        private final List<Message> history = new ArrayList<>();
        private volatile long lastAccess = System.currentTimeMillis();

        private Conversation(int maxMessages) {
            this.maxMessages = maxMessages;
        }

        long lastAccess() {
            return lastAccess;
        }

        synchronized List<Message> snapshot(String systemPrompt) {
            lastAccess = System.currentTimeMillis();
            List<Message> messages = new ArrayList<>(history.size() + 1);
            messages.add(new SystemMessage(systemPrompt));
            messages.addAll(history);
            return List.copyOf(messages);
        }

        synchronized void append(String userText, String assistantText) {
            lastAccess = System.currentTimeMillis();
            history.add(new UserMessage(userText));
            history.add(new AssistantMessage(assistantText));
            while (history.size() > maxMessages) {
                history.remove(0);
            }
        }
    }
}
```

逐段解释：

1. **`resolve()` 的正则 `^[A-Za-z0-9_\-]{1,128}$`**：客户端传来的 `conversationId` **绝不直接当 Map key**。不合法（含路径分隔符、超长、控制字符）就生成 UUID，既防脏 key，也避免外部猜测他人会话 id 时命中奇怪的结构。
2. **`maxMessages = (n/2)*2`**：强制为偶数，保证窗口按「user + assistant 成对」截断，不会出现「只有用户问、没有助手答」的半截上下文。
3. **Bug 2 的修复点**：`appendTurn` 用 `computeIfAbsent` 而不是 `get()`。原实现里若调用方没先调 `snapshot()`，这一轮会被**静默丢弃**，语义与 `snapshot()` 不一致。
4. **`synchronized` 的粒度**：外层用 `ConcurrentHashMap` 保证不同会话并发；单个 `Conversation` 的 `snapshot` / `append` 用 `synchronized` 保证同一会话内读改的 happens-before，且返回 `List.copyOf` 不可变副本，避免调用方拿到内部可变 list。
5. **双重有界**：TTL 淘汰（每 64 次访问抽查一次，避免每次请求都全表扫描）+ 会话总数硬上限（超出按最久未访问淘汰）。聊天服务天然是「无限增长」的输入，不设上限就是内存泄漏。
6. **可替换性**：集群部署时只需换掉这一个 `@Component`（Redis 实现），`ChatService` 一行不用改——这是业务层保持无状态的关键。

### 13.6 Web 层：薄控制器、稳定错误码、不可变契约

`.../web/ChatController.java`（完整）：

```java
package com.example.aichat.service.web;

import com.example.aichat.common.api.ApiResponse;
import com.example.aichat.common.dto.ChatRequest;
import com.example.aichat.common.dto.ChatResponse;
import com.example.aichat.common.dto.ModelDescriptor;
import com.example.aichat.common.dto.StreamChunk;
import com.example.aichat.service.core.ChatService;
import com.example.aichat.service.core.ConversationStore;
import com.example.aichat.service.core.ModelRegistry;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Thin HTTP adapter. No model logic here. */
@RestController
@RequestMapping("/api")
public class ChatController {

    private final ChatService chatService;
    private final ModelRegistry registry;
    private final ConversationStore conversations;

    public ChatController(ChatService chatService, ModelRegistry registry, ConversationStore conversations) {
        this.chatService = chatService;
        this.registry = registry;
        this.conversations = conversations;
    }

    /** Blocking JSON call. */
    @PostMapping("/chat")
    public ApiResponse<ChatResponse> chat(@Valid @RequestBody ChatRequest request) {
        return ApiResponse.ok(chatService.chat(request));
    }

    /**
     * SSE streaming. Spring MVC serializes each {@link StreamChunk} as one
     * {@code data: {...}} event — no manual SseEmitter/thread plumbing required.
     */
    @PostMapping(value = "/chat/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<StreamChunk> stream(@Valid @RequestBody ChatRequest request) {
        return chatService.stream(request);
    }

    /** Provider catalogue, safe to expose: no API keys. */
    @GetMapping("/models")
    public ApiResponse<List<ModelDescriptor>> models() {
        return ApiResponse.ok(registry.descriptors());
    }

    @GetMapping("/health")
    public ApiResponse<Map<String, Object>> health() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("status", registry.availableIds().isEmpty() ? "DEGRADED" : "UP");
        data.put("defaultProvider", registry.properties().getDefaultProvider());
        data.put("availableProviders", List.copyOf(registry.availableIds()));
        data.put("activeConversations", conversations.size());
        return ApiResponse.ok(data);
    }

    @DeleteMapping("/conversations/{id}")
    public ApiResponse<Void> clearConversation(@PathVariable String id) {
        conversations.clear(id);
        return ApiResponse.ok(null);
    }
}
```

`.../web/GlobalExceptionHandler.java`（完整）：

```java
package com.example.aichat.service.web;

import com.example.aichat.common.api.ApiResponse;
import com.example.aichat.service.core.ModelCallException;
import com.example.aichat.service.core.UnknownProviderException;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.stream.Collectors;

/** Errors are mapped to stable codes; stack traces and upstream bodies stay in logs only. */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(UnknownProviderException.class)
    public ResponseEntity<ApiResponse<Void>> unknownProvider(UnknownProviderException ex) {
        String message = ex.getMessage() + "; available=" + ex.getAvailable();
        return ResponseEntity.badRequest().body(ApiResponse.fail(40001, message));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiResponse<Void>> invalidBody(MethodArgumentNotValidException ex) {
        String message = ex.getBindingResult().getFieldErrors().stream()
                .map(e -> e.getField() + ": " + e.getDefaultMessage())
                .collect(Collectors.joining("; "));
        return ResponseEntity.badRequest().body(ApiResponse.fail(40002, message));
    }

    @ExceptionHandler({ConstraintViolationException.class, HttpMessageNotReadableException.class})
    public ResponseEntity<ApiResponse<Void>> badRequest(Exception ex) {
        return ResponseEntity.badRequest().body(ApiResponse.fail(40003, "Invalid request body"));
    }

    @ExceptionHandler(ModelCallException.class)
    public ResponseEntity<ApiResponse<Void>> modelCall(ModelCallException ex) {
        log.error("Upstream model failure provider={}", ex.getProvider(), ex);
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                .body(ApiResponse.fail(50201, "上游大模型调用失败，请稍后重试"));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> unexpected(Exception ex) {
        log.error("Unexpected error", ex);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(ApiResponse.fail(50000, "服务器内部错误"));
    }
}
```

契约层三个 `record`（`ai-chat-common`，完整）：

```java
// api/ApiResponse.java
public record ApiResponse<T>(int code, String message, T data, long timestamp) {

    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>(0, "ok", data, System.currentTimeMillis());
    }

    public static <T> ApiResponse<T> fail(int code, String message) {
        return new ApiResponse<>(code, message, null, System.currentTimeMillis());
    }
}
```

```java
// dto/ChatRequest.java
public record ChatRequest(
        String provider,
        String model,
        @NotBlank(message = "message must not be blank")
        @Size(max = 8000, message = "message must not exceed 8000 characters") String message,
        String conversationId,
        @Size(max = 2000, message = "systemPrompt must not exceed 2000 characters") String systemPrompt
) {
    public String effectiveProvider(String defaultProvider) {
        return (provider == null || provider.isBlank()) ? defaultProvider : provider.trim();
    }
}
```

```java
// dto/StreamChunk.java
public record StreamChunk(
        String delta,
        boolean done,
        String provider,
        String model,
        String conversationId,
        String error
) {
    public static StreamChunk delta(String text) {
        return new StreamChunk(text, false, null, null, null, null);
    }

    public static StreamChunk finish(String provider, String model, String conversationId) {
        return new StreamChunk("", true, provider, model, conversationId, null);
    }

    public static StreamChunk failure(String message) {
        return new StreamChunk("", true, null, null, null, message);
    }
}
```

**为什么**：

- `produces = TEXT_EVENT_STREAM_VALUE` + 返回 `Flux<StreamChunk>`：Spring MVC 把每个元素序列化成一条 `data: {...}` 帧，**不需要手写 `SseEmitter`、线程池或心跳**。
- `@Valid` + Bean Validation 直接挡住空消息与超长输入（`@Size(max=8000)` 同时保护 token 预算）；错误由 `GlobalExceptionHandler` 映射为稳定业务码，前端只需判断 `code !== 0`。
- 所有 DTO 用 `record`：不可变、天然线程安全、序列化无歧义；`StreamChunk` 的三个静态工厂把「增量 / 正常结束 / 异常结束」三类事件固化下来，前端解析逻辑只需看 `done` 和 `error` 两个字段。
- `ApiResponse` 放在 `ai-chat-common`：网关与服务共用同一份契约，避免两边各自定义造成字段漂移。
- 异常处理里只有 `unknownProvider` 回传了 `available=[...]`（帮助调用方纠错），其余上游异常**只进日志**，响应体是固定文案。

### 13.7 网关：只加头，绝不碰 body

`ai-chat-platform/ai-chat-gateway/src/main/java/com/example/aichat/gateway/RequestAuditFilter.java`（完整）：

```java
package com.example.aichat.gateway;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * Edge observability: correlation id + access log.
 *
 * <p>Critically, this filter never touches the response body, so SSE streams are
 * passed through chunk-by-chunk without buffering (buffering would destroy the
 * "typing" effect of a streaming chat).</p>
 */
@Component
public class RequestAuditFilter implements GlobalFilter, Ordered {

    private static final Logger log = LoggerFactory.getLogger(RequestAuditFilter.class);
    private static final String REQUEST_ID = "X-Request-Id";

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        String incoming = exchange.getRequest().getHeaders().getFirst(REQUEST_ID);
        String requestId = StringUtils.hasText(incoming) ? incoming : UUID.randomUUID().toString();

        ServerHttpRequest request = exchange.getRequest().mutate()
                .header(REQUEST_ID, requestId)
                .build();
        ServerHttpResponse response = exchange.getResponse();
        response.getHeaders().set(REQUEST_ID, requestId);

        long start = System.nanoTime();
        String method = request.getMethod().name();
        String path = request.getPath().value();

        return chain.filter(exchange.mutate().request(request).build())
                .doFinally(signal -> log.info("gateway method={} path={} status={} elapsedMs={} requestId={}",
                        method, path, response.getStatusCode(),
                        TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start), requestId));
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }
}
```

`ai-chat-gateway/src/main/resources/application.yml`（完整）：

```yaml
server:
  port: ${GATEWAY_PORT:9000}

spring:
  application:
    name: ai-chat-gateway
  cloud:
    nacos:
      discovery:
        enabled: false      # enabled in the "nacos" profile
    gateway:
      # Default profile uses a static URI so the whole system can be verified
      # without a registry. The "nacos" profile replaces it with lb:// service id.
      routes:
        - id: ai-chat-api
          uri: http://127.0.0.1:8081
          predicates:
            - Path=/api/**
          order: 0
        # Only the bundled static UI. A Path=/** catch-all would also swallow
        # /actuator/** and proxy it to the backend, breaking gateway management endpoints.
        - id: ai-chat-ui
          uri: http://127.0.0.1:8081
          predicates:
            - Path=/,/index.html,/favicon.ico
          order: 10
      default-filters:
        - DedupeResponseHeader=Access-Control-Allow-Origin Access-Control-Allow-Credentials
      globalcors:
        cors-configurations:
          '[/**]':
            allowedOriginPatterns: "*"
            allowedMethods: GET,POST,DELETE,OPTIONS
            allowedHeaders: "*"

management:
  endpoints:
    web:
      exposure:
        include: health,info,gateway
```

`application-nacos.yml`（完整）只替换路由目标：

```yaml
# Activate with: --spring.profiles.active=nacos
spring:
  cloud:
    nacos:
      server-addr: ${NACOS_ADDR:127.0.0.1:8848}
      discovery:
        enabled: true
        server-addr: ${NACOS_ADDR:127.0.0.1:8848}
    gateway:
      routes:
        - id: ai-chat-api
          uri: lb://ai-chat-service
          predicates:
            - Path=/api/**
          order: 0
        - id: ai-chat-ui
          uri: lb://ai-chat-service
          predicates:
            - Path=/,/index.html,/favicon.ico
          order: 10
```

**为什么**：过滤器只做三件事——透传/生成 `X-Request-Id`、把带 id 的 request 交给链、在 `doFinally` 打一条访问日志。**绝不读取或缓存响应体**，否则 SSE 会被攒成一大块再吐给浏览器，「打字机」效果直接消失。另外 `Path=/**` 这个看似省事的 catch-all 会把 `/actuator/**` 也转发到后端（本文踩坑记录里的真实问题），所以 UI 路由必须收窄成三个精确路径。`DedupeResponseHeader` 避免 CORS 头被下游重复添加。

### 13.8 前端：手写 SSE 解析（`EventSource` 不支持 POST）

`ai-chat-service/src/main/resources/static/index.html`（节选，`sendStream` 函数）：

```javascript
async function sendStream(p, bubble) {
  const res = await fetch('/api/chat/stream', {
    method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(p)
  });
  const ctype = res.headers.get('content-type') || '';
  if (!res.ok || !ctype.includes('text/event-stream')) {
    const text = await res.text();
    let msg = text;
    try { msg = (JSON.parse(text).message) || text; } catch (_) {}
    throw new Error(msg);
  }
  const reader = res.body.getReader();
  const decoder = new TextDecoder();
  let buffer = '';
  let answer = '';
  let finish = null;
  while (true) {
    const { value, done } = await reader.read();
    if (done) break;
    buffer += decoder.decode(value, { stream: true });
    const events = buffer.split('\n\n');
    buffer = events.pop();
    for (const event of events) {
      const line = event.split('\n').find(l => l.startsWith('data:'));
      if (!line) continue;
      const raw = line.slice(5).trim();
      if (!raw || raw === '[DONE]') continue;
      let chunk;
      try { chunk = JSON.parse(raw); } catch (_) { continue; }
      if (chunk.delta) { answer += chunk.delta; bubble.textContent = answer; $('chat').scrollTop = $('chat').scrollHeight; }
      if (chunk.done) finish = chunk;
    }
  }
  if (finish && finish.error) throw new Error(finish.error);
  return finish || { conversationId: null };
}
```

逐点解释：

- **不用 `EventSource`**：浏览器原生 `EventSource` 只能发 GET，而聊天请求是 POST 带 JSON body，因此用 `fetch` + `ReadableStream.getReader()` 自己读字节流。
- **`buffer.split('\n\n')` + `events.pop()`**：SSE 以空行分帧，但一个网络 chunk 不保证刚好是一帧；把最后一段（可能不完整的帧）留在 buffer 里等下一次拼接，这是手写解析器最容易漏的一步。
- **`decoder.decode(value, { stream: true })`**：中文是多字节 UTF-8，一个 chunk 可能把一个汉字劈成两半，`stream: true` 让 `TextDecoder` 保留未完成字节。
- **`bubble.textContent = answer`**：用 `textContent` 而不是 `innerHTML`，模型输出不可信，直接避免 XSS。
- **`raw === '[DONE]'` 与 `chunk.error`**：兼容 OpenAI 风格的结束标记，并把服务端 `onErrorResume` 生成的错误帧转成可显示的异常，而不是无限等待。

### 13.9 依赖坐标：为什么多一个 `reactor-netty-http`

`ai-chat-platform/ai-chat-service/pom.xml`（完整）：

```xml
<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0"
         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd">
    <modelVersion>4.0.0</modelVersion>

    <parent>
        <groupId>com.example.aichat</groupId>
        <artifactId>ai-chat-platform</artifactId>
        <version>1.0.0</version>
    </parent>

    <artifactId>ai-chat-service</artifactId>
    <name>ai-chat-service</name>
    <description>Spring AI chat service: multi-provider routing, SSE streaming, web UI</description>

    <dependencies>
        <dependency>
            <groupId>com.example.aichat</groupId>
            <artifactId>ai-chat-common</artifactId>
        </dependency>

        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-web</artifactId>
        </dependency>
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-validation</artifactId>
        </dependency>
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-actuator</artifactId>
        </dependency>

        <!--
          Brings OpenAiApi / OpenAiChatModel / ChatClient and Reactor onto the classpath.
          Its single-model auto-configuration is disabled in application.yml because this
          service registers one ChatModel per provider programmatically.
        -->
        <dependency>
            <groupId>org.springframework.ai</groupId>
            <artifactId>spring-ai-starter-model-openai</artifactId>
        </dependency>
        <!-- WebClient used by OpenAiApi for streaming needs a reactive connector. -->
        <dependency>
            <groupId>io.projectreactor.netty</groupId>
            <artifactId>reactor-netty-http</artifactId>
        </dependency>

        <!-- Spring Cloud service registration (optional profile "nacos"). -->
        <dependency>
            <groupId>com.alibaba.cloud</groupId>
            <artifactId>spring-cloud-starter-alibaba-nacos-discovery</artifactId>
        </dependency>

        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-test</artifactId>
            <scope>test</scope>
        </dependency>
        <dependency>
            <groupId>io.projectreactor</groupId>
            <artifactId>reactor-test</artifactId>
            <scope>test</scope>
        </dependency>
    </dependencies>

    <build>
        <plugins>
            <plugin>
                <groupId>org.springframework.boot</groupId>
                <artifactId>spring-boot-maven-plugin</artifactId>
            </plugin>
        </plugins>
    </build>
</project>
```

关键点：`spring-ai-starter-model-openai` 带来 `OpenAiApi/OpenAiChatModel/ChatClient` 与 Reactor 核心，但**流式请求用的 `WebClient` 需要一个响应式 HTTP 连接器**；service 是 Servlet 应用，不会自动带上 `reactor-netty-http`，必须显式声明，否则运行期才会在第一次 SSE 调用时抛 `NoClassDefFoundError` / 找不到 `ReactorClientHttpConnector`。这类问题编译期不报错，只能靠真实端到端调用暴露——这也是本文坚持跑 SSE 实测的原因之一。

### 13.10 测试：把两个 Bug 钉死

`ai-chat-service/src/test/java/.../ChatServiceTest.java`（节选，两个回归测试）：

```java
    @Test
    void secondTurnCarriesPriorHistoryInThePrompt() {
        when(callSpec.chatResponse()).thenReturn(response("ok"));
        String conversationId = service.chat(new ChatRequest("qwen", null, "第一句", null, null))
                .conversationId();

        service.chat(new ChatRequest("qwen", null, "第二句", conversationId, null));

        // 1 system + 2 (user+assistant) from turn 1 + 1 new user = 4 messages
        verify(requestSpec, times(2)).messages(anyList());
        verify(requestSpec).messages(argThat(
                (List<org.springframework.ai.chat.messages.Message> messages) -> messages.size() == 4));
    }
```

```java
    @Test
    void streamFailureBecomesAnErrorChunkInsteadOfAnUnmappedException() {
        when(streamSpec.content()).thenReturn(Flux.error(new IllegalStateException("stream broke")));

        StepVerifier.create(service.stream(new ChatRequest("qwen", null, "hi", null, null)))
                .expectNextMatches(c -> c.done() && c.error() != null && !c.error().isBlank())
                .verifyComplete();
    }
```

**为什么**：第一个测试用 `argThat` 断言**传给模型的消息列表长度**——正是它抓到了「Prompt 漏掉当前 `UserMessage`」；第二个用 `StepVerifier` 断言**流失败时仍会发出一条 `done=true` 的错误帧**，保证前端不会卡死。两者都是「行为断言」而非「HTTP 200 断言」，这也是本文第 8 节强调的验证思路：只测接口能不能通，是测不出 LLM 应用里的逻辑缺陷的。

### 13.11 代码地图速查

| 想改什么 | 改哪个文件 |
| --- | --- |
| 新增/切换大模型、改密钥变量名 | `ai-chat-service/src/main/resources/application.yml` |
| 改超时、重试、默认 options | `config/MultiModelConfig.java` |
| 改 provider 路由与公开字段 | `core/ModelRegistry.java` |
| 改 Prompt 组装、流式事件、错误降级 | `core/ChatService.java` |
| 改会话容量 / TTL / 换成 Redis | `core/ConversationStore.java` |
| 改接口路径、请求校验、错误码 | `web/ChatController.java` + `web/GlobalExceptionHandler.java` + `ai-chat-common/dto/` |
| 改网关路由、CORS、链路日志 | `ai-chat-gateway/src/main/resources/application*.yml` + `RequestAuditFilter.java` |
| 改前端渲染与 SSE 解析 | `ai-chat-service/src/main/resources/static/index.html` |
| 升级版本 | `ai-chat-platform/pom.xml`（四个 BOM） |

---

## 附：为什么强调「经过验证」

技术博客里最容易失真的是「这段代码应该能跑」。本文的做法是：版本来自 Maven 元数据而非记忆，API 签名来自 `javap` 而非印象，业务逻辑由 24 个测试守护，最终再用真实大模型响应和两台环境（Windows 本机 + 麒麟 Linux）收口。测试过程中发现的两个真实缺陷也如实保留在第 8 节——它们比一段「完美」的示例代码更值得记录。
