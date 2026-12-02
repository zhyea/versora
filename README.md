# Versora

AI 图书编辑工作台：书稿 import（TXT/Markdown 自动拆章）、逐章编辑、可切换模型供应商的流式编辑助手。

## 技术栈

| 层 | 选型 |
|---|---|
| 后端 | Spring Boot 4.2.0 · Java 25 · Spring MVC |
| AI | Ollama 原生 `/api/chat` + OpenAI 兼容 `/chat/completions`（JDK HttpClient 直读流） |
| 持久化 | H2 文件库 + MyBatis（XML Mapper） |
| 前端 | Vite 8 · Tailwind CSS 4 · Alpine.js 3（无框架组件） |
| 流式 | SSE（`SseEmitter`）+ fetch 流式读取 |

## 目录结构

```
versora/
├── pom.xml
├── frontend/                        # Vite 工程，产物输出到 Spring Boot static
│   ├── index.html
│   ├── vite.config.js
│   └── src/{main.js, app.js, api.js, style.css}
├── src/main/java/com/versora/
│   ├── ai/                          # 供应商配置 / 双协议流式客户端 / PromptFactory
│   ├── book/                        # 书籍与章节：实体、Mapper、Service、Controller
│   ├── chat/                        # 会话与消息、SSE 流式入口
│   ├── importing/                   # 书稿解码、拆章、预览与导入
│   └── common/                      # 统一响应、异常、字数统计、meta
├── src/main/resources/
│   ├── application.yml
│   ├── schema.sql / data.sql        # 幂等建表 + 空库示例数据
│   └── mapper/*.xml
└── src/main/resources/static/       # Vite 构建输出（已 gitignore）
```

## 启动

前置：JDK 25、Maven 3.9+、Node 20.19+、本机 Ollama 已启动并拉取模型。

```bash
# 1. 构建前端（产出到 src/main/resources/static）
cd frontend
npm install
npm run build

# 2. 启动后端
mvn spring-boot:run

# 3. 打开
# http://localhost:8081
```

> 默认端口 8081：8080 常被本机其他项目（IDEA 里的 vela-web）占用。
> 需要改端口时用 `--server.port=xxxx`，同时同步 `frontend/vite.config.js` 里的代理目标。

前端热更开发：

```bash
cd frontend && npm run dev     # http://localhost:5173，/api 已代理到 8081
```

## 模型配置

点顶栏右侧的供应商徽标（齿轮）打开**模型设置抽屉**，保存后立即用于下一轮编辑，无需重启。

| 供应商 | 协议 | 服务地址示例 |
|---|---|---|
| Ollama | 原生 `/api/chat`，支持 `think` 思考流 | `http://localhost:11434` |
| OpenAI 兼容 | `/v1/chat/completions`（SSE），支持 `reasoning_content` | `https://api.openai.com/v1`、`https://api.deepseek.com/v1`、`https://dashscope.aliyuncs.com/compatible-mode/v1`、`https://open.bigmodel.cn/api/paas/v4` 等 |

抽屉里可以改：服务地址、API Key（OpenAI 兼容）、模型（可一键拉取 `/models` 或 `/api/tags`）、温度、Ollama 上下文长度、是否显示思考过程。
服务地址只填域名时会自动补 `/v1`；已带路径（`/v1`、`/api/paas/v4`、`/compatible-mode/v1`）时只补端点。

配置存在 H2 的 `ai_setting` 单行表（id=1），`application.yml` 里的值只在**首次启动**用于播种：

```yaml
spring:
  ai:
    ollama:
      base-url: http://localhost:11434
      chat:
        model: "qwen3.8:27b"
        temperature: 0.7
        num-ctx: 32768
```

> API Key 仅用于请求头，接口返回只给 `hasApiKey`，不回传明文。

## API

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/books` | 书籍列表（含章节数） |
| POST | `/api/books` | 新建书籍 |
| PUT | `/api/books/{id}` | 更新书籍 |
| DELETE | `/api/books/{id}` | 删除书籍（级联章节） |
| GET | `/api/books/{id}/chapters` | 章节列表（不含正文） |
| POST | `/api/books/{id}/chapters` | 新增章节 |
| GET | `/api/chapters/{id}` | 章节详情（含正文） |
| PUT | `/api/chapters/{id}` | 保存正文 / 标题 / 状态（`DRAFT`/`DONE`） |
| DELETE | `/api/chapters/{id}` | 删除章节 |
| POST | `/api/import/preview` | 上传书稿，返回拆章预览（不落库） |
| POST | `/api/import/commit` | 确认导入，建书并批量建章 |
| GET | `/api/chat/history?chapterId=` | 该章节最近会话与消息 |
| POST | `/api/chat/stream` | SSE 流式编辑（`thinking` / `delta` / `done` / `error`） |
| POST | `/api/chapters/{id}/proofread` | SSE 结构化校对（`thinking` / `progress` / `done` / `error`） |
| GET | `/api/chapters/{id}/issues` | 校对意见列表、待处理/已处理数与撤销可用性 |
| POST | `/api/chapter-issues/{id}/apply` | 采纳一条意见，替换正文并保存 |
| PUT | `/api/chapter-issues/{id}/status` | 忽略 / 恢复意见（`IGNORED` / `OPEN`） |
| POST | `/api/chapters/{id}/undo` | 撤销上一次采纳，恢复正文快照 |
| GET | `/api/ai/settings` | 当前模型配置（API Key 只回 `hasApiKey`） |
| PUT | `/api/ai/settings` | 保存供应商 / 地址 / Key / 模型 / 温度 / 思考开关 |
| POST | `/api/ai/models` | 按供应商拉取可用模型列表 |
| GET | `/api/meta` | 当前供应商、模型与版本 |

响应统一为 `{ code, message, data }`，`code = 0` 表示成功。

## 书稿导入与拆章

支持 `.txt` / `.md` / `.markdown`，单文件上限 32MB（`spring.servlet.multipart` 可调）。

**流程**：上传 → 预览（标题 / 字数 / 首行）→ 可调参数重新解析 → 确认导入。预览与导入由同一套规则计算，结果一致。

**拆章规则**（`ChapterSplitter`）：

1. 标题行识别：`第X章/节/回/卷/篇/部/集`、`Chapter N`、`序章/序言/楔子/引子/前言/后记/尾声/终章/结局/番外/附录`，整行长度 ≤ 60 字；Markdown 的 `#` 前缀会被剥离。
2. 首个标题之前的内容 ≥ 30 字时记为「前言」，不足则视为书名页跳过并给出提示。
3. 单章超过上限（默认 12000 字，可调 500–100000）按行二次切分，标题追加「（2）（3）」，不丢内容。
4. 全文没有识别到标题时，按字数兜底切分，标题自动生成「第 N 节」，并在预览里明确提示。
5. 自定义正则可通过预览参数 `pattern` 覆盖默认标题规则。

**编码**：BOM → UTF-8 → GB18030 依次探测，非 UTF-8 会在预览里提示。

## 思考过程（thinking）

逐章校对时，27B 模型往往要先思考几十秒才吐正文，期间前端完全空白。为此把模型的思考过程也透传出来：

- **链路**：`AiEditingService` 按当前配置分发。Ollama 走原生 `/api/chat`（`message.thinking`），OpenAI 兼容走 `/chat/completions`（`delta.reasoning_content` / `delta.reasoning`）；两条都直读原始流，不经 `ChatClient` 封装。
- **请求**：Ollama 请求体带 `"think": true`；OpenAI 兼容链路由前端开关控制是否转发 reasoning 片段。
- **事件**：SSE 先流若干条 `thinking`，再流 `delta`，最后 `done`。思考内容**不落库**，只保留在当次会话的页面上。
- **开关**：设置抽屉里的「显示思考过程」（首次启动默认取 `versora.ai.thinking`）。不支持思考的模型（如 `gemma4`）建议关闭。
- **前端**：思考区默认展开、限高 240px 并自动跟随最新一行，结束后可折叠；首字到达前显示「模型正在思考… 已等待 N 秒」。

## 校对与高亮

中栏顶部「编辑 / 审阅」切换。审阅视图把正文切成普通片段与意见片段：意见按严重程度着色，悬停出修改卡，卡片里可直接「采纳 / 忽略」。

- **结构化输出**：`/api/chapters/{id}/proofread` 用固定块格式（`#ISSUE` / `QUOTE` / `SUGGESTION` / `CATEGORY` / `SEVERITY` / `REASON` / `#END`），避免中文引号破坏 JSON；解析在 `ProofreadPayloadParser`。
- **定位**：先逐字匹配，失败后退化为忽略空白、再折叠中英文引号/破折号；命中后存正文真实区间，`start/end` 是 UTF-16 下标，与前端 `slice` 一致。
- **去重**：同一片段只留一条，区间重叠保留靠前那条；已采纳 / 已忽略的片段再次校对不会重复报。
- **采纳**：替换正文并写 `chapter_revision` 快照，同时重新定位其余待处理意见；找不到原文的标 `STALE`，接口返回 409 并提示重新校对。
- **撤销**：按快照回滚最近一次采纳；若采纳后正文被手动改过，拒绝撤销，避免覆盖作者改动。
- **落库**：`chapter_issue`（意见与状态）+ `chapter_revision`（正文快照），删除章节时级联清理。

## 数据

- H2 文件库：`./data/versora.mv.db`（首次启动自动建表）
- 表结构变更走 `schema.sql` 里的 `ALTER TABLE ... ADD COLUMN IF NOT EXISTS`，重启幂等
- 示例书稿仅在空库时写入一次
- H2 控制台：`/h2-console`（JDBC URL 同上，用户 `sa`，空密码）

## 门禁

```bash
cd frontend && npm run build          # 前端构建
mvn -B test                           # 后端编译 + 拆章 / 校对定位 / 采纳撤销测试
```

## 当前边界

- 单用户、无鉴权
- API Key 以明文存在本机 H2 的 `ai_setting` 表（只用于服务端请求头，接口不回传明文）
- 导入只支持纯文本类格式，不支持 docx / epub
- 预览不允许逐条改章节标题或手动合并章节，参数可调但边界不可编辑
- 单轮章节上下文，超长正文按 `versora.ai.max-chapter-chars` 截断
- 会话按章节复用最近一条，不做多会话管理
- 「替换正文」为整体覆盖，无版本历史；仅校对采纳有正文快照可逐次撤销
