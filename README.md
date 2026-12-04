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
        # 16GB 显存的安全选择：6.6GB 权重 + 128K 训练上下文，可全量 GPU
        model: "gemma4:latest"
        temperature: 0.7
        num-ctx: 65536
```

> 已播种过的库不会自动跟随 yml 变化，要在设置抽屉里改一次，或删掉 `data/versora.mv.db` 重新播种。
> 本机 16GB 显存跑不了 ≥17GB 的模型（qwen3.8:27b / gemma4:26b / qwen3.6:latest）：32768 上下文会在
> llama-server 启动阶段 `cudaMalloc failed`，实测 24576 可起、32768 必崩。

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
| POST | `/api/chapter-issues/{id}/apply` | 采纳一条意见，替换正文并保存（可选 `{suggestion}` 用人工改过的文本） |
| PUT | `/api/chapter-issues/{id}/status` | 忽略 / 恢复意见（`IGNORED` / `OPEN`） |
| POST | `/api/chapters/{id}/undo` | 撤销上一次采纳，恢复正文快照 |
| GET | `/api/books/{id}/glossary` | 图书词典（词条 + 别名） |
| POST | `/api/books/{id}/glossary` | 新增词条（标准名 + 别名，别名整体提交） |
| PUT | `/api/glossary/{id}` | 覆盖保存词条与别名 |
| DELETE | `/api/glossary/{id}` | 删除词条（级联别名） |
| POST | `/api/chapters/{id}/glossary-check` | 词典扫描，命中的错写别名为 `TERM` 意见（界面已并入校对，端点保留供脚本调用） |
| GET | `/api/books/{id}/whitelist` | 合法用词白名单（含全局词条） |
| POST | `/api/books/{id}/whitelist` | 新增本书白名单词条 |
| POST | `/api/whitelist` | 新增全局白名单词条（所有书生效） |
| DELETE | `/api/whitelist/{id}` | 删除白名单词条 |
| POST | `/api/chapters/{id}/proper-nouns` | 词典整理：模型挑人名/地名/术语并给类型，返回 `{items, skipped}`（会调模型） |
| GET | `/api/books/{id}/proper-noun-ignores` | 已忽略的专名候选 |
| POST | `/api/books/{id}/proper-noun-ignores` | 忽略一个候选，之后不再提示 |
| DELETE | `/api/books/{id}/proper-noun-ignores?term=` | 取消忽略 |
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
- **开关**：设置抽屉里的「显示思考过程」（首次启动默认取 `versora.ai.thinking`）。当前默认的 `gemma4` 支持思考（默认级别为开），实测先思考再吐正文；换成不支持思考的模型时关掉即可。
- **前端**：思考区默认展开、限高 240px 并自动跟随最新一行，结束后可折叠；首字到达前显示「模型正在思考… 已等待 N 秒」。

## 校对与高亮

中栏只有一块正文：编辑与审阅合并，写的时候意见就直接标在字上，不再切页。工具条上「专注」可把高亮与意见卡全部收起来，只留正文和一个「退出专注」的小按钮。

- **不再切页**：原「编辑 / 审阅」两页合并成一块 `contenteditable` 正文。改前是一次问题：审阅页只能读不能改，发现要改的地方得切回编辑页再找位置。
- **高亮不动 DOM**：意见用 CSS Custom Highlight API（`CSS.highlights` + `Range`）上色，正文里不插 `<mark>`。这样打字、中文输入法、浏览器撤销栈都不受影响；`Range` 是活对象，在前面插字时边界自己跟着走，不会错位。代价是 `::highlight()` 只认少数字段（背景色、下划线），做不出圆角和内边距。
- **卡片靠光标触发**：`textarea` 里的字不参与 hit-test，拿不到鼠标落在第几个字上，所以不再悬停出卡，而是**光标停进有色文字就弹卡**（`mouseup` / `keyup` / `focus` 时读 `selectionStart` 等价的字符偏移）。卡片贴着光标，采纳后光标落在替换文本末尾，接着往下写。
- **换行必须是真的 `\n`**：回车被 `beforeinput` 拦下，插入文本节点而不是 `<div>`/`<br>`；粘贴只取纯文本。DOM 里的字和正文长度对不上时这一轮不画高亮，失焦再按正文归一化一次。
- **定位退化**：`startOffset` 对不上（正文被改过）就退化成按原文搜索；改过的那条意见自然不再高亮，等于随改动消失。
- **先落库再采纳 / 校对**：采纳和校对的读的都是服务端正文，动手前先把编辑器里没落库的改动刷下去，否则刚写的字会被服务端结果覆盖。

- **词典先行**：点「开始校对 / 重新校对」先跑**确定性词典扫描**（`GlossaryCheckService`，独立事务、不调模型），命中即落库并先发一条 `progress`「词典已标记 N 处」；再调模型。模型挂了词典结果也已经在库里，`done` 事件的 `text` 会追加「词典另外标记 N 处」。界面不再单列「词典检查」按钮——它本就是校对的子集。
- **结构化输出**：`/api/chapters/{id}/proofread` 用固定块格式（`#ISSUE` / `QUOTE` / `SUGGESTION` / `CATEGORY` / `SEVERITY` / `REASON` / `#END`），避免中文引号破坏 JSON；解析在 `ProofreadPayloadParser`。
- **分块**：章节超过 `versora.review.chunk-chars`（默认 8000 字）时，按「段落 → 换行 → 句末标点 → 硬切」四级回退切成带 200 字重叠的块（`ChapterChunker`），串行调用后合并再统一落库。单块失败不连坐，`done` 事件用 `failed` 告知结果是残缺的；SSE 总超时按块数放大。
- **定位**：先逐字匹配，失败后退化为忽略空白、再折叠中英文引号/破折号；分块时搜索范围限定在本块的窗口内（外扩一个重叠区），避免「他说」这类高频片段跳到别的段落。命中后存正文真实区间，`start/end` 是 UTF-16 下标，与前端 `slice` 一致。
- **去重**：同一区间只留一条，区间重叠保留靠前那条；同一段文字出现在不同位置会各报一条（分块后两处都得改）；已采纳 / 已忽略的片段再次校对不会重复报。
- **逐条编辑**：卡片里的「建议」是可编辑输入框，改完回车或点「采纳」即按你改的文本替换正文；不改就是模型原建议。手动改过文本时跳过单字二次确认（你已经看过了），`apply` 接口的 `{suggestion}` 只在这一步生效。
- **采纳**：替换正文并写 `chapter_revision` 快照，同时重新定位其余待处理意见；找不到原文的标 `STALE`，接口返回 409 并提示重新校对。
- **撤销**：按快照回滚最近一次采纳；若采纳后正文被手动改过，拒绝撤销，避免覆盖作者改动。
- **落库**：`chapter_issue`（意见与状态）+ `chapter_revision`（正文快照），删除章节时级联清理。
- **单字修改二次确认**：`quote` 与 `suggestion` 等长、只有一个字不同时，DTO 带 `singleCharEdit=true` + `changeFrom/changeTo`（后端现算，不落库）。前端把「采纳」改成两步：先显示「只改一个字：函 → 酣」，默认按钮是「取消」，再点「确认修改」才提交。
  - 起因：错答案集中在单字替换（正函→正中、颜斗→颜窦），一个字之差读起来仍然通顺，一次误点就改坏正文。
  - 为什么不做「模型复核自己」：实测四种方案全部失败（带建议问 YES/NO 时模型全答 YES；挖空填字答非所问；缩小窗口重跑召回塌到 0；换 26B 判关键项返回空）。根因是知识缺口，同一知识体自省无效。详见 `.workbuddy/memory/2026-12-03.md`。

## 图书词典

书级维护人名、地名、术语的唯一写法，解决同一人物/地名前后不一致。

- **入口**：顶栏「词典」（模型信息右边），右侧抽屉增删改；词条 = 标准名 + 类型 + 别名 + 备注。入口跟着当前书走：按钮标题写明是哪本书，角标给词条数；没选书时置灰，标题提示「先选一本书」。
- **编辑**：每条词条右侧常显「编辑 / 删除」（不做悬停才显，鼠标不在也能看见）；点编辑后表单回到抽屉顶部并聚焦标准名，词条再多也不会“点了没反应”。别名整体覆盖提交，删一条即真删。
- **编辑不改历史**：改标准名 / 别名只影响之后的扫描，已生成的词典意见不自动撤回，要按新写法重算需重新校对本章。
- **选中即收入**：写正文时选中一段字，浮层给「收入词条」：已收录的词直接进「编辑词条」，没收录的预填成新词条。表单顶部「归属」可选「新建词条」或「挂到已有词条」——后者把这段字登记成该词条的错写 / 合法称呼，避免把错写收成标准名。选中的字只做确定性清洗（去首尾标点与成对括号，`「发思巴。」` → `发思巴`），不改字本身。
- **点选别名**：词条下的别名 chip 可点，直接打开所属词条的编辑表单并落到那一行输入框。
- **别名分两类**：`错写`（命中即报，可采纳替换）、`合法称呼`（老张、三哥、沪，只注入提示词，不报错）。
- **检查（已并入校对）**：扫描逻辑在 `GlossaryCheckService`，被 `proofread()` 在调模型之前调用，逐字扫本章、命中写成 `TERM` 意见（`source=GLOSSARY`），不调用模型；同一位置忽略/采纳过的不会反复报。空词典直接返回 0，不报错。`POST /api/chapters/{id}/glossary-check` 端点仍在（脚本/测试用），只是界面上不再有独立按钮。
- **注入**：校对按块注入本章相关词条；润色 / 改写 / 续写注入全书词条（上限 1200 字），QA 不带。
- **隔离**：模型校对重算只清 `source=AI` 的意见，词典扫描只清 `source=GLOSSARY`，互不覆盖——两者在同一次 `proofread()` 里先后执行，各自清理各自来源。
- **边界**：不做全书一键批量替换，只能逐条采纳；把正确写法误登记成「错写」会反向改坏正文，保存前靠人工确认。

## 合法用词白名单（否决闸）

解决「模型把方言、古语、专名当错别字改掉」的误报。和图书词典不是一回事：

| | 图书词典 | 白名单 |
|---|---|---|
| 管什么 | 同一个东西该写哪个名字 | 这个词本身是对的，别动它 |
| 命中后 | 生成 `TERM` 意见，等人工采纳 | 直接丢弃模型意见，不落库、不高亮 |
| 典型用途 | 张三 / 张山、临江镇 / 临江震 | 颜斗（方言）、者然（古语） |

- **硬否决在落库前**：`IssueVeto` 用最长公共前后缀取出「真正被改的那一段」，只在与白名单词相交时才丢弃。因此同一句里出现白名单词，不会连带吞掉别处的真实错误。
  - `颜斗 → 颜窦`：改动落在「颜斗」内 → 丢弃
  - `折柳者然。 → 折柳者。`：改动落在「然」上，属于「者然」→ 丢弃
  - `妙舞正函 → 妙舞正酣`：改动落在「函」，白名单没有这个词 → 放行
  - 纯插入标点（`颜斗 → 颜斗，`）不算改动词内 → 放行
- **提示词只是第二道**：白名单同时拼进系统提示的【本书合法用词】，但 7.5B 对这类指令服从度低，真正的保证在 `persistSegments` 的后置过滤。
- **作用范围**：`book_id` 为空 = 全局（所有书生效），用于方言这类与本作品无关的词；否则只对本书生效。
- **单字词一律拒绝**：登记「然」会把所有含「然」的修改都挡掉，最少两个字。
- **性能**：白名单每次落库读一次（书级 + 全局，`review_whitelist` 上有索引），不参与模型调用，不增加校对耗时。

## 词典整理：AI 发现 → 人工确认 → 收入词库

模型不认识的专名（发思巴、丁安）怎么提示都不会报——这是知识缺口，不是提示词问题。这里换了个分工：

**机器只负责「发现并归类」，人负责「判定正确写法」。**

1. 审阅页点「整理词典」：把本章正文送给模型，让它逐行输出「专名|类型」，类型只允许 `PERSON` / `PLACE` / `TERM` / `OTHER`；提示词明确要求**原样照抄、不要改正**。
2. 后端清洗候选：拆出类型（兼容全角竖线、中文类型名、中英括号、行尾括号）、去编号/书名号、剪掉粘连的虚词（「昔拉萨」→「拉萨」）、要求候选**确实出现在正文里**（模型自作主张改成「八思巴」的会被丢掉）；同一专名重复出现时用更具体的类型覆盖 `OTHER`。
3. **与词典比对，避免重复建议**：词典标准名 / 别名 / 白名单 / 已忽略的词先归一化（`《临江镇志》` 与 `临江镇志` 视为同一个），完全相同的直接不提；只在首尾多出 1~2 个字的近似词（`八思巴` → `八思巴大师`、`长安` → `长安城`）也不提，但记进响应的 `skipped`，抽屉底部会写明「已跳过 N 条与词典近似的候选：长安 ≈ 长安城」，不做无声丢弃。中间包含不算近似（`江镇` 不会吞掉 `临江镇志`）。
4. 抽屉里逐条确认：左边「正文写法」可编辑（模型可能把虚词粘进来，如「尤丁安」），右边填「正确写法」，类型下拉默认取模型的判断、可改。
   - 留空 = 原文就对，只收录，不生成意见
   - 填了 = 原文是错写，登记为 `VARIANT` 别名
5. 「全部收入」一次提交剩余候选：逐条串行写入（标准名有唯一约束，串行才能把失败归到具体那一条），留空的按原文收录，填了的登 `VARIANT`；单条失败不影响其余，最后统一汇报成功与失败条数。
6. 收入后直接进图书词典，再重新校对就是确定性扫描命中，不再依赖模型。

- **忽略**：官职、庙号这类反复出现的噪声，忽略一次即存 `proper_noun_ignore`，之后不再提示。
- **范围**：只作用于本书、只扫本章（出现次数按本章统计）；正文超过 12000 字截断。
- **已知局限**：模型仍会漏（把「长安霸桥」当成一个地名，`霸桥` 就不出现）和粘连（吐「发思巴西」）；发现不全不代表写法对，人工仍是最后一道。
- **不做**：不自动改正文、不猜测正确写法、不做全书批量替换。

## 数据

- H2 文件库：`./data/versora.mv.db`（首次启动自动建表）
- 表结构变更走 `schema.sql` 里的 `ALTER TABLE ... ADD COLUMN IF NOT EXISTS`，重启幂等
- 示例书稿仅在空库时写入一次
- H2 控制台：`/h2-console`（JDBC URL 同上，用户 `sa`，空密码）

## 门禁

```bash
cd frontend && npm run build          # 前端构建
mvn -B test                           # 103 个用例：拆章 / 校对定位 / 采纳撤销 / 白名单否决 / 词典扫描 / 专名清洗
```

校对质量的**诊断**（不是门禁，默认被 surefire 排除，因为要真调模型）：

```bash
# 基线：gemma4:latest
mvn -B test -Dtest=ProofreadEval -Dtest.excludedGroups=none -Dgroups=model
# 换模型对比
mvn -B test -Dtest=ProofreadEval -Dtest.excludedGroups=none -Dgroups=model -Dversora.eval.model=gemma4:26b
```

用例在 `src/test/resources/review/cases/*.txt`，头部声明 `must-report`（必报词）、`must-absent`（出现即误报）、`whitelist`（模拟已登记的白名单）。输出「报出 / 否决 / 漏报 / 误触 / 耗时」表；只有模型连不上或返回空正文才判失败。

## 当前边界

- 单用户、无鉴权
- API Key 以明文存在本机 H2 的 `ai_setting` 表（只用于服务端请求头，接口不回传明文）
- 导入只支持纯文本类格式，不支持 docx / epub
- 预览不允许逐条改章节标题或手动合并章节，参数可调但边界不可编辑
- 编辑对话为单轮章节上下文，超长正文按 `versora.ai.max-chapter-chars` 截断；**校对不再截断**，改由 `versora.review.chunk-chars` 分块
- 会话按章节复用最近一条，不做多会话管理
- 「替换正文」为整体覆盖，无版本历史；仅校对采纳有正文快照可逐次撤销
