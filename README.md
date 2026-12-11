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

---

# 关于作者

> 源码猿（master336）—— 一个把「踩过的坑」写成「别人脚下的路」的技术作者。

## 一句话介绍

**源码猿（master336）**，现就职于**某公司**，担任**高级技术架构师 / 产品售前专家**（腾讯云开发者社区认证）。长期深耕 Java 后端与分布式架构，近年将主要精力投向 **AI Agent、大模型私有化部署与工程化落地**，坚持用「能跑通、可复现、讲原理」的标准写每一篇文章。

## 身份与平台

| 平台 | 主页 | 身份 / 荣誉 |
| --- | --- | --- |
| CSDN 博客 | [master336.blog.csdn.net](https://master336.blog.csdn.net) | 人工智能领域**新星创作者**，原力等级 **298**，累计获赞 **461** 次、评论 **86** 条 |
| 腾讯云开发者社区 | [cloud.tencent.com/developer/user/1558800](https://cloud.tencent.com/developer/user/1558800) | 认证作者 · 某公司｜高级技术架构师、产品售前专家 |

## 技术视野

作者的写作版图横跨「从底层到应用、从传统工程到 AI 原生」的完整链路：

- **后端与架构**：Java、Spring / SpringBoot / SpringCloud、微服务架构、Maven
- **数据与存储**：MySQL、Redis、PostgreSQL、Greenplum、GaussDB、ETL 与大数据处理
- **运维与基础设施**：Linux、Nginx、操作系统、网络协议（TCP/UDP、HTTP/HTTPS、OSI 七层模型）、RabbitMQ
- **前端与客户端**：JavaScript、CSS、Vue.js、HTML、Android、微信小程序
- **AI 与智能化**：机器学习、NLP、图像处理、数据分析、AIGC
- **AI 工程化（近期主线）**：AI Agent 架构与多智能体协同、Ollama / ComfyUI 私有大模型部署、MCP 协议、Skill 资产化、大模型评测与上下文召回

## 写作风格

不同于「Hello World 式」的速食教程，作者的文章有三个鲜明特点：

1. **讲透原理** —— 不满足于告诉你「怎么做」，更在意解释「为什么这么做」；
2. **给出可落地的工程** —— 完整目录结构、核心代码、硬件选型、避坑清单，拿来就能改；
3. **有数据、有出处** —— 明确区分哪些是实测、哪些是预测、哪些不可横向比较，拒绝拍脑袋结论。

近期在腾讯云开发者社区连续产出《用 CodeArts 把一个自托管云相册真正做完》《Ollama 私有大模型部署与生态配置完全指南》《从零构建 AI Agent：一份写给工程师的深度开发指南》《一次讲透 HTTP 与 HTTPS》等长文，几乎保持日更节奏。

## 联系方式

- CSDN：[https://master336.blog.csdn.net](https://master336.blog.csdn.net)
- 腾讯云开发者社区：[https://cloud.tencent.com/developer/user/1558800](https://cloud.tencent.com/developer/user/1558800)

---

## ☕ 支持作者

看到这里，说明你已经陪我读到了文章的最后。

如果这些文字曾经帮你**少踩一个坑、少熬一个夜、少走一次弯路**，那它就是有价值的。写作这件事，靠的不只是兴趣，还有一台够用的机器、几个付费的实验环境、以及愿意花在查证与实测上的时间。

**你的每一份支持，都会变成下一篇文章里的一个真实实验、一次更深入的拆解。**

> 不用有压力 —— 一杯咖啡的钱，就足够让我开心很久。
> 当然，一个点赞、一条评论、一次转发，同样是最好的鼓励。

### 打赏渠道

<div align="center">

| 微信支付 | 支付宝 |
| :---: | :---: |
| ![微信支付二维码](images/wx.png) | ![支付宝二维码](images/zfb.jpg) |
| *推荐使用微信支付* | *支持信用卡 / 花呗付款* |

</div>

### 不打烊的支持方式

如果不方便打赏，下面这些同样珍贵：

- 👍 **点赞** —— 让更多人看到这篇内容
- ⭐ **收藏** —— 下次要用时能第一时间找到
- 💬 **评论** —— 你的问题常常是下一篇选题的起点
- 🔗 **转发** —— 把有用的东西分享给需要的朋友

感谢每一位读到这里的人。我们下篇文章见。

---

*Made with ❤️ by 源码猿（master336）*
