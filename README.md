# Versora

AI 图书编辑工作台：书稿 import（TXT/Markdown 自动拆章）、逐章编辑、基于本机 Ollama 的流式编辑助手。

## 技术栈

| 层 | 选型 |
|---|---|
| 后端 | Spring Boot 4.2.0 · Java 25 · Spring MVC |
| AI | Spring AI 2.1.0 · `spring-ai-starter-model-ollama` |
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
│   ├── ai/                          # EditMode / PromptFactory / AiEditingService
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
cd frontend && npm run dev     # http://localhost:5173，/api 已代理到 8080
```

## 模型配置

`src/main/resources/application.yml`：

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

> Spring AI 2.x 把 Ollama 参数从 `chat.options.*` 迁到了 `chat.*`，旧路径只是兼容映射，新项目直接用新路径。

临时切换不改文件：

```bash
mvn spring-boot:run -Dspring-boot.run.arguments=--spring.ai.ollama.chat.model=gemma4:26b
```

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
| POST | `/api/chat/stream` | SSE 流式编辑（`delta` / `done` / `error`） |
| GET | `/api/meta` | 当前模型与版本 |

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

## 数据

- H2 文件库：`./data/versora.mv.db`（首次启动自动建表）
- 表结构变更走 `schema.sql` 里的 `ALTER TABLE ... ADD COLUMN IF NOT EXISTS`，重启幂等
- 示例书稿仅在空库时写入一次
- H2 控制台：`/h2-console`（JDBC URL 同上，用户 `sa`，空密码）

## 门禁

```bash
cd frontend && npm run build          # 前端构建
mvn -B test                           # 后端编译 + 拆章单测 + 上下文加载测试
```

## 当前边界

- 单用户、无鉴权
- 导入只支持纯文本类格式，不支持 docx / epub
- 预览不允许逐条改章节标题或手动合并章节，参数可调但边界不可编辑
- 单轮章节上下文，超长正文按 `versora.ai.max-chapter-chars` 截断
- 会话按章节复用最近一条，不做多会话管理
- 「替换正文」为整体覆盖，无版本历史 / 撤销
