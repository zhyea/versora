import { api } from './api'

const MODES = [
  { code: 'POLISH', label: '润色' },
  { code: 'REWRITE', label: '改写' },
  { code: 'CONTINUE', label: '续写' },
  { code: 'SUMMARY', label: '摘要' },
  { code: 'PROOFREAD', label: '校对' },
  { code: 'QA', label: '问答' }
]

const PROVIDERS = [
  { code: 'OLLAMA', label: 'Ollama' },
  { code: 'OPENAI_COMPATIBLE', label: 'OpenAI 兼容' }
]

/** OpenAI 兼容供应商只预填服务地址，模型名以 /models 拉取结果或手填为准 */
const PROVIDER_PRESETS = [
  { label: 'OpenAI', baseUrl: 'https://api.openai.com/v1' },
  { label: 'DeepSeek', baseUrl: 'https://api.deepseek.com/v1' },
  { label: 'Moonshot', baseUrl: 'https://api.moonshot.cn/v1' },
  { label: '阿里百炼', baseUrl: 'https://dashscope.aliyuncs.com/compatible-mode/v1' },
  { label: '智谱 GLM', baseUrl: 'https://open.bigmodel.cn/api/paas/v4' },
  { label: 'SiliconFlow', baseUrl: 'https://api.siliconflow.cn/v1' }
]

function countChars(text) {
  return (text || '').replace(/\s/g, '').length
}

const CATEGORY_LABELS = {
  TYPO: '错别字',
  PUNCT: '标点',
  GRAMMAR: '语法',
  FACT: '前后矛盾',
  TERM: '术语',
  REDUNDANT: '冗余',
  OTHER: '其他'
}

const GLOSSARY_KINDS = [
  { code: 'PERSON', label: '人物' },
  { code: 'PLACE', label: '地名' },
  { code: 'TERM', label: '术语' },
  { code: 'OTHER', label: '其他' }
]

const ALIAS_HANDLINGS = [
  { code: 'VARIANT', label: '错写（需统一）' },
  { code: 'NICKNAME', label: '合法称呼' }
]

/**
 * 从正文选区取词。选中「发思巴。」不该把句号带进词典，所以去空白、剥首尾标点和成对包裹符号。
 * 只做这一类确定性的清理，不改字本身——选错了由用户在表单里改。
 */
function cleanGlossaryTerm(text) {
  let value = (text || '').replace(/\s+/g, ' ').trim()
  const WRAPS = [
    ['「', '」'], ['『', '』'], ['“', '”'], ['"', '"'], ['‘', '’'],
    ['《', '》'], ['〈', '〉'], ['（', '）'], ['(', ')'], ['【', '】'], ['[', ']']
  ]
  let changed = true
  while (changed && value) {
    changed = false
    const trimmed = value.replace(/^[，。、；：！？…—·]+/, '').replace(/[，。、；：！？…—·]+$/, '').trim()
    if (trimmed !== value) {
      value = trimmed
      changed = true
    }
    for (const [open, close] of WRAPS) {
      if (value.length >= 2 && value.startsWith(open) && value.endsWith(close)) {
        value = value.slice(open.length, value.length - close.length).trim()
        changed = true
      }
    }
  }
  return value
}

const SEVERITY_LABELS = { HIGH: '高', MEDIUM: '中', LOW: '低' }
const STATUS_LABELS = { OPEN: '待处理', APPLIED: '已采纳', IGNORED: '已忽略', STALE: '已失效' }

/** 意见高亮按严重程度分四色，名字要和 style.css 里的 ::highlight() 对齐 */
const HIGHLIGHT_NAMES = ['vs-issue-high', 'vs-issue-mid', 'vs-issue-low', 'vs-issue-term']
const BLOCK_TAGS = new Set(['DIV', 'P', 'LI', 'BLOCKQUOTE', 'PRE', 'H1', 'H2', 'H3', 'H4', 'H5', 'H6'])

/** 一条意见落到哪个高亮色：词典意见单独一色，其次按严重程度 */
function highlightName(issue) {
  if (issue?.category === 'TERM') {
    return 'vs-issue-term'
  }
  if (issue?.severity === 'HIGH') {
    return 'vs-issue-high'
  }
  if (issue?.severity === 'LOW') {
    return 'vs-issue-low'
  }
  return 'vs-issue-mid'
}

const PUNCT_MAP = {
  '“': '"', '”': '"', '„': '"', '‟': '"', '＂': '"',
  '‘': "'", '’': "'", '‚': "'", '‛': "'", '＇': "'",
  '—': '-', '–': '-', '―': '-', '－': '-', '…': '.', '⋯': '.',
  '，': ',', '。': '.', '！': '!', '？': '?', '：': ':', '；': ';',
  '（': '(', '）': ')', '《': '<', '〈': '<', '》': '>', '〉': '>'
}

function mapText(text, foldPunctuation) {
  let chars = ''
  const positions = []
  for (let i = 0; i < text.length; i++) {
    let c = text[i]
    if (/\s/.test(c)) {
      continue
    }
    if (foldPunctuation) {
      c = PUNCT_MAP[c] || c
      if ((c === '-' && chars.endsWith('-')) || (c === '.' && chars.endsWith('.'))) {
        continue
      }
    }
    chars += c
    positions.push(i)
  }
  return { chars, positions }
}

/** 与后端 ChapterIssueLocator 同一套降级策略：逐字 → 去空白 → 再折叠标点 */
function locateQuote(content, quote) {
  if (!content || !quote) {
    return null
  }
  const exact = content.indexOf(quote)
  if (exact >= 0) {
    return { start: exact, end: exact + quote.length }
  }
  const trimmed = quote.trim()
  if (trimmed && trimmed !== quote) {
    const hit = content.indexOf(trimmed)
    if (hit >= 0) {
      return { start: hit, end: hit + trimmed.length }
    }
  }
  const target = trimmed || quote
  for (const fold of [false, true]) {
    const source = mapText(content, fold)
    const wanted = mapText(target, fold)
    if (!wanted.chars) {
      continue
    }
    const index = source.chars.indexOf(wanted.chars)
    if (index >= 0) {
      return {
        start: source.positions[index],
        end: source.positions[index + wanted.chars.length - 1] + 1
      }
    }
  }
  return null
}


export function versoraApp() {
  return {
    meta: { model: '…', provider: 'OLLAMA', providerLabel: 'Ollama', version: '' },
    books: [],
    activeBookId: null,
    activeChapter: null,
    messages: [],
    sessionId: null,
    mode: 'POLISH',
    modes: MODES,
    providers: PROVIDERS,
    providerPresets: PROVIDER_PRESETS,
    instruction: '',
    streaming: false,
    saving: false,
    saveState: '',
    waitSeconds: 0,
    abortController: null,
    // 正文同时是编辑面和审阅面：专注模式只留字，不画高亮也不弹意见卡
    focusMode: false,
    editorComposing: false,
    /** 有没落库的改动，采纳 / 校对前要先刷下去 */
    editorDirty: false,
    saveTimer: null,
    paintTimer: null,
    issues: [],
    issuesLoading: false,
    undoAvailable: false,
    applyingIssueId: null,
    // 单字替换需要二次确认：存正在等确认的 issue id，null 表示没有
    confirmApplyId: null,
    showHandled: false,
    glossaryOpen: false,
    glossaryBookId: null,
    glossaryBookTitle: '',
    glossaryEntries: [],
    glossaryCounts: {},
    glossaryLoading: false,
    glossarySaving: false,
    glossaryError: '',
    glossaryFilter: '',
    glossaryFormOpen: false,
    glossaryEditingId: null,
    glossaryForm: { kind: 'PERSON', canonical: '', note: '', aliases: [], handling: 'VARIANT' },
    /** NEW = 新建词条；数字 = 把选中的文字挂到该词条当别名 */
    glossaryFormTarget: 'NEW',
    /** 正文选区浮层：选中文字后出现，用来把这段字直接送进词典 */
    glossarySelection: { open: false, x: 0, y: 0, text: '', tooLong: false },
    glossaryKinds: GLOSSARY_KINDS,
    aliasHandlings: ALIAS_HANDLINGS,
    // 专名体检：候选是「正文里的实际写法」，正确写法由人填
    properNounOpen: false,
    properNounLoading: false,
    properNounError: '',
    properNounItems: [],
    /** 因与词典近似被后端跳过的候选，列出来让用户知道跳了什么 */
    properNounSkipped: [],
    properNounBulkSaving: false,
    proofreading: false,
    proofreadThinking: '',
    proofreadShowThinking: true,
    proofreadProgress: '',
    proofreadSeconds: 0,
    proofreadError: '',
    proofreadFailedBlocks: 0,
    proofreadAbort: null,
    tip: { issue: null, x: 0, y: 0, above: false, pinned: false, draft: '' },
    toast: '',
    settingsOpen: false,
    settingsLoading: false,
    settingsSaving: false,
    settingsError: '',
    modelOptions: [],
    modelsLoading: false,
    modelPanelOpen: false,
    modelFilter: '',
    modelActiveIndex: -1,
    providerDrafts: {},
    settings: {
      provider: 'OLLAMA',
      providerLabel: 'Ollama',
      baseUrl: 'http://localhost:11434',
      model: '',
      temperature: 0.7,
      numCtx: 32768,
      thinking: true,
      hasApiKey: false,
      apiKey: '',
      clearApiKey: false,
      updatedAt: null
    },
    modal: { open: false, type: 'book', title: '', author: '', genre: '', bookId: null },
    importOpen: false,
    importStep: 'select',
    importFile: null,
    importFileName: '',
    importBookTitle: '',
    importBookAuthor: '',
    importMaxChars: 12000,
    importPattern: '',
    importPreview: null,
    importing: false,
    importError: '',

    get wordCount() {
      return countChars(this.activeChapter?.content)
    },

    /** 仅在用户主动输入时按关键词过滤；打开面板时清空关键词，保证全部模型可见 */
    get filteredModelOptions() {
      const keyword = this.modelFilter.trim().toLowerCase()
      if (!keyword) {
        return this.modelOptions
      }
      return this.modelOptions.filter((name) => name.toLowerCase().includes(keyword))
    },

    get modeLabel() {
      return MODES.find((item) => item.code === this.mode)?.label ?? ''
    },

    get activeBook() {
      return this.books.find((book) => book.id === this.activeBookId) ?? null
    },

    get chapterList() {
      return this.activeBook?.chapters ?? []
    },

    get chapterIndex() {
      return this.chapterList.findIndex((item) => item.id === this.activeChapter?.id)
    },

    get hasPrev() {
      return this.chapterIndex > 0
    },

    get hasNext() {
      return this.chapterIndex >= 0 && this.chapterIndex < this.chapterList.length - 1
    },

    get doneCount() {
      return this.chapterList.filter((item) => item.status === 'DONE').length
    },

    get openIssues() {
      return this.issues.filter((item) => item.status === 'OPEN')
    },

    get openIssueCount() {
      return this.openIssues.length
    },

    get handledIssues() {
      return this.issues.filter((item) => item.status === 'APPLIED' || item.status === 'IGNORED')
    },

    get staleIssueCount() {
      return this.issues.filter((item) => item.status === 'STALE').length
    },

    /** 词典按类型分组；搜索同时命中标准名、备注和别名。 */
    /** 选区浮层的位置：跟随鼠标，靠右靠下都要夹紧，别被窗口切掉 */
    get glossarySelectionStyle() {
      const width = 240
      const viewWidth = window.innerWidth || 1024
      const viewHeight = window.innerHeight || 768
      const left = Math.min(Math.max(8, this.glossarySelection.x), Math.max(8, viewWidth - width - 12))
      const top = Math.min(Math.max(8, this.glossarySelection.y + 14), Math.max(8, viewHeight - 120))
      return `left:${left}px; top:${top}px; width:${width}px;`
    },

    /** 选中的字是否已经在词典里：标准名优先于别名，决定浮层给的是「收入」还是「编辑」 */
    get glossarySelectionHit() {
      const text = this.glossarySelection.text
      if (!text) {
        return null
      }
      const entries = this.glossaryEntries || []
      const byCanonical = entries.find((entry) => entry.canonical === text)
      if (byCanonical) {
        return { entry: byCanonical, matched: 'canonical' }
      }
      for (const entry of entries) {
        if ((entry.aliases || []).some((alias) => alias.alias === text)) {
          return { entry, matched: 'alias' }
        }
      }
      return null
    },

    /** 「归属」下拉：新建，或挂到某个已有词条 */
    get glossaryTargetOptions() {
      return [
        { code: 'NEW', label: '新建词条' },
        ...(this.glossaryEntries || []).map((entry) => ({
          code: String(entry.id),
          label: entry.canonical + '（' + (entry.kindLabel || '') + '）'
        }))
      ]
    },

    get glossaryTargetEntry() {
      if (this.glossaryFormTarget === 'NEW') {
        return null
      }
      return (this.glossaryEntries || [])
        .find((entry) => String(entry.id) === String(this.glossaryFormTarget)) || null
    },

    get glossaryGroups() {
      const keyword = this.glossaryFilter.trim().toLowerCase()
      const entries = this.glossaryEntries.filter((entry) => {
        if (!keyword) {
          return true
        }
        return [entry.canonical, entry.note || '', ...(entry.aliases || []).map((alias) => alias.alias)]
          .join(' ')
          .toLowerCase()
          .includes(keyword)
      })
      return GLOSSARY_KINDS
        .map((kind) => ({ ...kind, items: entries.filter((entry) => entry.kind === kind.code) }))
        .filter((group) => group.items.length)
    },

    /** 意见在正文里的真实区间：优先用后端存的下标，正文被改过就退化成按原文搜索 */
    get issueRanges() {
      const content = this.activeChapter?.content || ''
      if (!content) {
        return []
      }
      const located = []
      for (const issue of this.issues) {
        if (issue.status !== 'OPEN') {
          continue
        }
        let range = null
        if (Number.isInteger(issue.startOffset) && issue.startOffset >= 0
            && content.slice(issue.startOffset, issue.endOffset) === issue.quote) {
          range = { start: issue.startOffset, end: issue.endOffset }
        } else {
          range = locateQuote(content, issue.quote)
        }
        if (range && range.start >= 0 && range.end > range.start) {
          located.push({ issue, start: range.start, end: range.end })
        }
      }
      return located.sort((a, b) => a.start - b.start || b.end - a.end)
    },

    get tipStyle() {
      return `left:${this.tip.x}px; top:${this.tip.y}px; width:340px;`
        + (this.tip.above ? ' transform:translateY(-100%);' : '')
    },

    get settingsUpdatedLabel() {
      const value = this.settings.updatedAt
      return value ? '上次保存 ' + String(value).replace('T', ' ').slice(0, 16) : ''
    },

    async init() {
      api.meta().then((meta) => (this.meta = meta)).catch(() => {})
      await this.refreshBooks()
      const first = this.books[0]
      if (!first) {
        return
      }
      await this.toggleBook(first)
      const chapter = first.chapters?.[0]
      if (chapter) {
        await this.openChapter(first, chapter)
      }
    },

    async refreshBooks() {
      try {
        this.books = await api.listBooks()
      } catch (error) {
        this.notify(error.message)
      }
    },

    async toggleBook(book) {
      this.activeBookId = book.id
      void this.ensureGlossaryCount(book.id)
      if (book.expanded) {
        book.expanded = false
        return
      }
      book.expanded = true
      try {
        book.chapters = await api.listChapters(book.id)
      } catch (error) {
        this.notify(error.message)
      }
    },

    async openChapter(book, chapter) {
      if (this.streaming) {
        this.notify('正在生成，等这一轮结束再切换章节')
        return
      }
      if (this.proofreading) {
        this.notify('正在校对，等这一轮结束再切换章节')
        return
      }
      if (this.activeChapter && this.activeChapter.id !== chapter.id) {
        await this.saveChapter()
      }
      if (this.activeBookId !== book.id) {
        void this.ensureGlossaryCount(book.id)
      }
      this.activeBookId = book.id
      try {
        this.activeChapter = await api.getChapter(chapter.id)
        this.saveState = ''
        this.focusMode = false
        this.editorDirty = false
        clearTimeout(this.saveTimer)
        this.saveTimer = null
        this.showHandled = false
        this.closeTip()
        await this.loadIssues(chapter.id)
        await this.loadHistory(chapter.id)
        this.$nextTick(() => this.renderEditor())
      } catch (error) {
        this.notify(error.message)
      }
    },

    async loadIssues(chapterId) {
      if (!chapterId) {
        this.issues = []
        this.undoAvailable = false
        this.$nextTick(() => this.paintIssues())
        return
      }
      this.issuesLoading = true
      try {
        const review = await api.listIssues(chapterId)
        this.issues = review?.issues ?? []
        this.undoAvailable = !!review?.undoAvailable
      } catch {
        // 校对接口不可用时不影响正常写作，静默降级
        this.issues = []
        this.undoAvailable = false
      } finally {
        this.issuesLoading = false
        this.$nextTick(() => this.paintIssues())
      }
    },

    async loadHistory(chapterId) {
      this.messages = []
      this.sessionId = null
      try {
        const history = await api.chatHistory(chapterId)
        this.sessionId = history?.sessionId ?? null
        this.messages = (history?.messages ?? []).map((message) => ({
          ...message,
          thinking: '',
          showThinking: false
        }))
      } catch (error) {
        this.notify(error.message)
      }
      this.$nextTick(() => this.scrollChat())
    },

    async saveChapter() {
      if (!this.activeChapter || this.saving) {
        return
      }
      // 请求期间用户还在打字时，editorDirty 不能提前清掉，否则采纳前不会补一次保存
      const snapshot = this.activeChapter.content
      this.saving = true
      this.saveState = '保存中…'
      try {
        const saved = await api.updateChapter(this.activeChapter.id, {
          title: this.activeChapter.title,
          seqNo: this.activeChapter.seqNo,
          content: this.activeChapter.content,
          status: this.activeChapter.status
        })
        this.activeChapter.wordCount = saved.wordCount
        this.syncChapterInTree(saved)
        this.saveState = '已保存'
        if (this.activeChapter?.content === snapshot) {
          this.editorDirty = false
        }
      } catch (error) {
        this.saveState = '保存失败'
        this.notify(error.message)
      } finally {
        this.saving = false
      }
    },

    syncChapterInTree(chapter) {
      for (const book of this.books) {
        const target = (book.chapters || []).find((item) => item.id === chapter.id)
        if (target) {
          target.title = chapter.title
          target.wordCount = chapter.wordCount
          target.status = chapter.status
          return
        }
      }
    },

    async send() {
      const text = this.instruction.trim()
      if (!text || this.streaming || !this.activeChapter) {
        return
      }
      this.messages.push({ role: 'user', content: text })
      const index = this.messages.length
      this.messages.push({ role: 'assistant', content: '', thinking: '', showThinking: true })
      this.instruction = ''
      this.streaming = true
      this.waitSeconds = 0
      this.waitTimer = setInterval(() => {
        this.waitSeconds += 1
      }, 1000)
      this.abortController = new AbortController()
      this.$nextTick(() => this.scrollChat())

      try {
        await api.streamChat(
          {
            chapterId: this.activeChapter.id,
            sessionId: this.sessionId,
            mode: this.mode,
            instruction: text
          },
          (event) => {
            const target = this.messages[index]
            if (!target) {
              return
            }
            if (event.type === 'thinking') {
              target.thinking += event.text
              this.scrollChat()
              this.$nextTick(() => this.scrollThinking())
            } else if (event.type === 'delta') {
              target.content += event.text
              this.scrollChat()
            } else if (event.type === 'done') {
              if (event.sessionId) {
                this.sessionId = event.sessionId
              }
            } else if (event.type === 'error') {
              this.appendError(index, `模型调用失败：${event.text}`)
            }
          },
          this.abortController.signal
        )
      } catch (error) {
        if (error.name === 'AbortError') {
          this.appendError(index, '已停止生成，本次回答未保存到历史')
        } else {
          this.appendError(index, `请求失败：${error.message}`)
        }
      } finally {
        this.streaming = false
        clearInterval(this.waitTimer)
        this.abortController = null
        if (!this.messages[index]?.content && !this.messages[index]?.thinking) {
          this.messages.splice(index, 1)
        }
        this.$nextTick(() => this.scrollChat())
      }
    },

    stop() {
      if (this.abortController) {
        this.abortController.abort()
      }
    },

    appendError(index, message) {
      const current = this.messages[index]?.content ?? ''
      this.messages[index].content = current ? `${current}\n\n[错误] ${message}` : `[错误] ${message}`
    },

    scrollChat() {
      const box = this.$refs.chatBox
      if (box) {
        box.scrollTop = box.scrollHeight
      }
    },

    /** 思考区限高，需要自己跟到最新一行 */
    scrollThinking() {
      const box = this.$refs.chatBox
      if (!box) {
        return
      }
      const active = box.querySelector('[data-thinking-scroll="1"]')
      if (active) {
        active.scrollTop = active.scrollHeight
      }
    },

    async applyToChapter(message) {
      if (!this.activeChapter || !message.content) {
        return
      }
      const confirmed = window.confirm('用这段 AI 结果替换当前章节正文？原有内容会被覆盖。')
      if (!confirmed) {
        return
      }
      this.activeChapter.content = message.content
      this.editorDirty = true
      await this.saveChapter()
      this.$nextTick(() => this.renderEditor())
    },

    async copy(text) {
      try {
        await navigator.clipboard.writeText(text)
        this.notify('已复制到剪贴板')
      } catch {
        this.notify('复制失败，浏览器拒绝了剪贴板访问')
      }
    },

    async removeChapter(book, chapter) {
      if (!window.confirm(`删除章节《${chapter.title}》？该操作不可撤销。`)) {
        return
      }
      try {
        await api.deleteChapter(chapter.id)
        book.chapters = (book.chapters || []).filter((item) => item.id !== chapter.id)
        book.chapterCount = book.chapters.length
        if (this.activeChapter?.id === chapter.id) {
          this.activeChapter = null
          this.messages = []
          this.sessionId = null
        }
      } catch (error) {
        this.notify(error.message)
      }
    },

    async goChapter(offset) {
      if (!this.activeBook) {
        return
      }
      const target = this.chapterList[this.chapterIndex + offset]
      if (target) {
        await this.openChapter(this.activeBook, target)
      }
    },

    async toggleChapterDone() {
      if (!this.activeChapter) {
        return
      }
      this.activeChapter.status = this.activeChapter.status === 'DONE' ? 'DRAFT' : 'DONE'
      await this.saveChapter()
      this.notify(this.activeChapter.status === 'DONE' ? '已标记为定稿' : '已改回草稿')
    },

    /**
     * 取正文编辑器。不能只靠 $refs：从意见浮层的按钮点进来的调用链里，
     * Alpine 把 magic 绑在浮层那个元素上，$refs 里没有 editor，会静默变成 undefined。
     */
    editorEl() {
      return this.$refs?.editor || document.querySelector('[data-editor-text]')
    },

    setFocusMode(value) {
      this.focusMode = !!value
      if (this.focusMode) {
        this.closeTip()
      }
      this.$nextTick(() => this.paintIssues())
    },

    /** 编辑区 DOM → 纯文本：文本节点原样拼，<br> 与块级边界折算成一个换行 */
    serializeEditor() {
      const el = this.editorEl()
      if (!el) {
        return this.activeChapter?.content || ''
      }
      let out = ''
      const walk = (node) => {
        for (const child of node.childNodes) {
          if (child.nodeType === 3) {
            out += child.nodeValue
            continue
          }
          if (child.nodeType !== 1) {
            continue
          }
          if (child.nodeName === 'BR') {
            out += '\n'
            continue
          }
          walk(child)
          if (BLOCK_TAGS.has(child.nodeName)) {
            out += '\n'
          }
        }
      }
      walk(el)
      return out
    },

    /** 章节正文换了（切章 / 采纳 / 撤销 / AI 覆盖）才重建 DOM；正文字没变就不碰，免得打断输入 */
    renderEditor() {
      const el = this.editorEl()
      if (!el) {
        return
      }
      const content = this.activeChapter?.content || ''
      if (el.textContent !== content) {
        el.textContent = content
      }
      this.$nextTick(() => this.paintIssues())
    },

    scheduleEditorSave() {
      clearTimeout(this.saveTimer)
      this.saveTimer = setTimeout(() => {
        this.saveTimer = null
        this.saveChapter()
      }, 1200)
    },

    /** 采纳 / 校对读的是服务端正文，先把没落库的改动刷下去 */
    async flushEditorSave() {
      if (this.saveTimer) {
        clearTimeout(this.saveTimer)
        this.saveTimer = null
      }
      if (this.editorDirty) {
        await this.saveChapter()
      }
      // 前一次保存还在飞就先等它，别让服务端读到最后一次落库之前的正文
      for (let i = 0; i < 20 && this.saving; i += 1) {
        await new Promise((resolve) => setTimeout(resolve, 50))
      }
      if (this.editorDirty) {
        await this.saveChapter()
      }
    },

    onEditorInput() {
      if (!this.activeChapter) {
        return
      }
      this.activeChapter.content = this.serializeEditor()
      this.editorDirty = true
      this.scheduleEditorSave()
      if (!this.editorComposing) {
        this.schedulePaint()
      }
    },

    /** 回车不生成 <div>/<br>：正文换行必须是真 "\n"，否则字符偏移和高亮对不上 */
    onEditorBeforeInput(event) {
      if (event.inputType === 'insertParagraph' || event.inputType === 'insertLineBreak') {
        event.preventDefault()
        this.insertEditorText('\n')
      }
    },

    onEditorPaste(event) {
      const data = event.clipboardData || event.dataTransfer
      this.insertEditorText(data ? data.getData('text/plain') : '')
    },

    insertEditorText(text) {
      const el = this.editorEl()
      const selection = window.getSelection()
      if (!el || !selection || !selection.rangeCount) {
        return
      }
      const range = selection.getRangeAt(0)
      if (!el.contains(range.commonAncestorContainer)) {
        return
      }
      range.deleteContents()
      if (text) {
        const node = document.createTextNode(text)
        range.insertNode(node)
        range.setStart(node, node.nodeValue.length)
        range.collapse(true)
        selection.removeAllRanges()
        selection.addRange(range)
      }
      this.onEditorInput()
    },

    /** 输入法组合结束：这一帧的 DOM 才算稳定，先落正文再重画高亮 */
    onCompositionEnd() {
      this.editorComposing = false
      this.onEditorInput()
      this.$nextTick(() => this.paintIssues())
    },

    onEditorBlur() {
      this.hideGlossarySelection()
      this.normalizeEditor()
      // 点进意见卡（改建议文本）不能把卡片关掉，点别处才关
      setTimeout(() => {
        const active = document.activeElement
        if (active && active.closest && active.closest('[data-issue-tip="1"]')) {
          return
        }
        this.closeTip()
      }, 0)
    },

    /** 浏览器偶尔仍会塞进 <br>，失焦时按正文重建一次，保证偏移从 0 连续 */
    normalizeEditor() {
      const el = this.editorEl()
      if (!el || this.editorComposing) {
        return
      }
      if (el.querySelector('br,div,p')) {
        el.textContent = this.activeChapter?.content || ''
        this.$nextTick(() => this.paintIssues())
      }
    },

    /**
     * 用 CSS Custom Highlight 上色：Range 是活的，插入文字时浏览器自己调边界，
     * 正文里不插节点，所以打字、输入法、撤销栈都不受影响。
     */
    paintIssues() {
      const registry = window.CSS && window.CSS.highlights
      if (!registry || typeof window.Highlight !== 'function') {
        return false
      }
      for (const name of HIGHLIGHT_NAMES) {
        registry.delete(name)
      }
      const el = this.editorEl()
      if (!el || this.focusMode) {
        return true
      }
      const content = this.activeChapter?.content || ''
      const ranges = this.issueRanges
      if (!ranges.length) {
        return true
      }
      const nodes = []
      let total = 0
      const walker = document.createTreeWalker(el, NodeFilter.SHOW_TEXT)
      while (walker.nextNode()) {
        const node = walker.currentNode
        nodes.push({ node, start: total })
        total += node.nodeValue.length
      }
      // DOM 里的字和正文对不上说明还在组合输入或混进了 <br>，这轮不画，等下次
      if (total !== content.length) {
        return false
      }
      const buckets = new Map(HIGHLIGHT_NAMES.map((name) => [name, []]))
      for (const item of ranges) {
        const range = this.buildTextRange(nodes, item.start, item.end)
        if (range) {
          buckets.get(highlightName(item.issue)).push(range)
        }
      }
      for (const [name, list] of buckets) {
        if (list.length) {
          registry.set(name, new window.Highlight(...list))
        }
      }
      return true
    },

    buildTextRange(nodes, start, end) {
      const locate = (offset) => {
        for (const item of nodes) {
          const length = item.node.nodeValue.length
          if (offset <= item.start + length) {
            return { node: item.node, offset: Math.max(0, offset - item.start) }
          }
        }
        return null
      }
      const from = locate(start)
      const to = locate(end)
      if (!from || !to) {
        return null
      }
      const range = document.createRange()
      try {
        range.setStart(from.node, from.offset)
        range.setEnd(to.node, to.offset)
      } catch {
        return null
      }
      return range
    },

    schedulePaint() {
      clearTimeout(this.paintTimer)
      this.paintTimer = setTimeout(() => {
        this.paintTimer = null
        this.paintIssues()
      }, 260)
    },

    /** 光标在正文里的字符下标，和 chapter_issue 的 start/end 同一套 UTF-16 计数 */
    caretOffset() {
      const el = this.editorEl()
      const selection = window.getSelection()
      if (!el || !selection || !selection.rangeCount) {
        return -1
      }
      const active = selection.getRangeAt(0)
      if (!el.contains(active.startContainer)) {
        return -1
      }
      const probe = document.createRange()
      probe.selectNodeContents(el)
      probe.setEnd(active.endContainer, active.endOffset)
      return probe.toString().length
    },

    caretRect() {
      const selection = window.getSelection()
      if (!selection || !selection.rangeCount) {
        return null
      }
      const range = selection.getRangeAt(0).cloneRange()
      range.collapse(true)
      const rect = range.getBoundingClientRect()
      if (rect && (rect.height || rect.top || rect.left)) {
        return rect
      }
      const rects = range.getClientRects()
      if (rects.length) {
        return rects[0]
      }
      const editor = this.editorEl()
      return editor ? editor.getBoundingClientRect() : null
    },

    /** 光标停进某条意见就出卡片；有选区时让位给「收入词条」浮层 */
    onEditorCaret(event) {
      if (!this.activeChapter) {
        return
      }
      const selection = window.getSelection()
      if (!selection || !selection.rangeCount) {
        return
      }
      if (!selection.isCollapsed) {
        this.captureGlossarySelection(event)
        return
      }
      this.glossarySelection.open = false
      if (this.focusMode) {
        this.closeTip()
        return
      }
      const offset = this.caretOffset()
      const hit = offset >= 0
        ? this.issueRanges.find((item) => offset >= item.start && offset <= item.end)
        : null
      if (!hit) {
        this.closeTip()
        return
      }
      if (this.tip.issue?.id === hit.issue.id) {
        this.tip.pinned = true
        return
      }
      this.showCaretTip(hit.issue)
    },

    showCaretTip(issue) {
      const rect = this.caretRect()
      const width = 340
      const margin = 12
      let left = rect ? rect.left : margin
      let top = rect ? rect.bottom + 10 : 120
      let above = false
      if (rect && rect.top > 300) {
        above = true
        top = rect.top - 10
      }
      left = Math.min(Math.max(margin, left), Math.max(margin, window.innerWidth - width - margin))
      this.confirmApplyId = null
      this.tip = {
        issue,
        x: left,
        y: top,
        above,
        pinned: true,
        draft: issue.suggestion || ''
      }
    },

    /** 采纳后把光标放到替换文本末尾，人接着往下写，不用重新找位置 */
    placeCaret(offset) {
      const el = this.editorEl()
      if (!el) {
        return
      }
      const walker = document.createTreeWalker(el, NodeFilter.SHOW_TEXT)
      let rest = Math.max(0, offset)
      let target = null
      while (walker.nextNode()) {
        const node = walker.currentNode
        const length = node.nodeValue.length
        if (rest <= length) {
          target = { node, offset: rest }
          break
        }
        rest -= length
      }
      if (!target) {
        return
      }
      const range = document.createRange()
      range.setStart(target.node, target.offset)
      range.collapse(true)
      const selection = window.getSelection()
      selection.removeAllRanges()
      selection.addRange(range)
      el.focus({ preventScroll: true })
    },

    async proofreadChapter() {
      if (!this.activeChapter || this.proofreading || this.streaming) {
        return
      }
      if (this.openIssueCount
          && !window.confirm(`重新校对会重算当前 ${this.openIssueCount} 条待处理意见（含词典意见），继续？`)) {
        return
      }

      // 校对读的是服务端正文，先把手上的改动落库，别拿旧稿去校对
      await this.flushEditorSave()
      this.focusMode = false
      this.proofreading = true
      this.proofreadError = ''
      this.proofreadFailedBlocks = 0
      this.proofreadThinking = ''
      this.proofreadShowThinking = true
      this.proofreadProgress = ''
      this.proofreadSeconds = 0
      this.closeTip()
      this.proofreadTimer = setInterval(() => {
        this.proofreadSeconds += 1
      }, 1000)
      this.proofreadAbort = new AbortController()
      let completed = false

      try {
        await api.proofread(
          this.activeChapter.id,
          (event) => {
            if (event.type === 'thinking') {
              this.proofreadThinking += event.text
              this.$nextTick(() => this.scrollProofreadThinking())
            } else if (event.type === 'progress') {
              this.proofreadProgress = event.text
            } else if (event.type === 'done') {
              completed = true
              const failed = event.failed ?? 0
              const note = event.text ? ` · ${event.text}` : ''
              this.proofreadFailedBlocks = failed
              this.proofreadProgress = failed > 0
                ? `校对完成 · ${event.issueCount ?? 0} 条意见 · ${failed} 块失败${note}`
                : `校对完成 · ${event.issueCount ?? 0} 条意见${note}`
            } else if (event.type === 'error') {
              this.proofreadError = event.text || '校对失败'
            }
          },
          this.proofreadAbort.signal
        )
      } catch (error) {
        if (error.name === 'AbortError') {
          this.notify('已停止校对')
        } else {
          this.proofreadError = error.message || '校对失败'
        }
      } finally {
        this.proofreading = false
        clearInterval(this.proofreadTimer)
        this.proofreadAbort = null
        if (completed && this.activeChapter) {
          await this.loadIssues(this.activeChapter.id)
          if (this.proofreadFailedBlocks > 0) {
            this.proofreadError = `有 ${this.proofreadFailedBlocks} 块未能完成校对，当前结果不完整，建议重新校对本章`
            this.notify(`校对部分完成，${this.proofreadFailedBlocks} 块失败`)
          } else {
            this.notify(this.openIssueCount
              ? `校对完成，${this.openIssueCount} 条意见待处理`
              : '校对完成，没有发现明确错误')
          }
        }
      }
    },

    stopProofread() {
      if (this.proofreadAbort) {
        this.proofreadAbort.abort()
      }
    },

    scrollProofreadThinking() {
      const box = this.$refs.proofreadThinking
      if (box) {
        box.scrollTop = box.scrollHeight
      }
    },

    closeTip() {
      this.confirmApplyId = null
      this.tip = { issue: null, x: 0, y: 0, above: false, pinned: false }
    },

    /** 服务端改完正文统一走这里：重建编辑区、重画高亮，需要时把光标放回替换处 */
    applyReviewResult(result, caretOffset = null) {
      if (result?.chapter && this.activeChapter) {
        this.activeChapter.content = result.chapter.content
        this.activeChapter.wordCount = result.chapter.wordCount
        this.syncChapterInTree(result.chapter)
        this.editorDirty = false
      }
      if (result?.review) {
        this.issues = result.review.issues ?? []
        this.undoAvailable = !!result.review.undoAvailable
      }
      this.closeTip()
      this.$nextTick(() => {
        this.renderEditor()
        if (caretOffset != null) {
          this.placeCaret(caretOffset)
        }
      })
    },

    async applyIssue(issue) {
      if (!issue || this.applyingIssueId) {
        return
      }
      // 浮层里改过的文本优先；没改就是模型给的原文建议
      const edited = this.tip.issue?.id === issue.id ? (this.tip.draft || '').trim() : ''
      const original = (issue.suggestion || '').trim()
      const replacement = edited || original
      if (!replacement) {
        this.notify('替换文本不能为空')
        return
      }
      // 单字替换先落到确认态，第二次点击才真正提交：一个字之差读起来仍然通顺，手滑一次就改坏了。
      // 人已经手动改过文本，说明看过了，不必再拦一次。
      if (issue.singleCharEdit && replacement === original && this.confirmApplyId !== issue.id) {
        this.confirmApplyId = issue.id
        return
      }
      this.confirmApplyId = null
      this.applyingIssueId = issue.id
      // 采纳是按服务端正文算的，先把编辑器里没落库的字刷下去，否则刚写的那几个字会被回去
      const target = this.issueRanges.find((item) => item.issue.id === issue.id)
      await this.flushEditorSave()
      try {
        const result = await api.applyIssue(issue.id, replacement === original ? '' : replacement)
        this.applyReviewResult(result, target ? target.start + replacement.length : null)
        this.notify(replacement === original ? '已采纳，可在工具栏撤销' : '已按你改的文本采纳，可在工具栏撤销')
      } catch (error) {
        this.notify(error.message)
        if (this.activeChapter) {
          await this.loadIssues(this.activeChapter.id)
        }
      } finally {
        this.applyingIssueId = null
      }
    },

    cancelApplyConfirm() {
      this.confirmApplyId = null
    },

    async ignoreIssue(issue) {
      if (!issue) {
        return
      }
      try {
        const review = await api.ignoreIssue(issue.id)
        this.issues = review?.issues ?? []
        this.undoAvailable = !!review?.undoAvailable
        this.closeTip()
        this.$nextTick(() => this.paintIssues())
      } catch (error) {
        this.notify(error.message)
      }
    },

    async reopenIssue(issue) {
      if (!issue) {
        return
      }
      try {
        const review = await api.reopenIssue(issue.id)
        this.issues = review?.issues ?? []
        this.undoAvailable = !!review?.undoAvailable
        this.$nextTick(() => this.paintIssues())
        this.notify('已恢复到待处理')
      } catch (error) {
        this.notify(error.message)
        if (this.activeChapter) {
          await this.loadIssues(this.activeChapter.id)
        }
      }
    },

    async undoProofread() {
      if (!this.activeChapter || !this.undoAvailable) {
        return
      }
      if (!window.confirm('撤销上一次采纳？正文将恢复到采纳前的状态。')) {
        return
      }
      try {
        const result = await api.undoChapter(this.activeChapter.id)
        this.applyReviewResult(result)
        this.notify('已撤销上一次采纳')
      } catch (error) {
        this.notify(error.message)
        await this.loadIssues(this.activeChapter.id)
      }
    },

    async openGlossary(book) {
      const target = book || this.activeBook
      if (!target) {
        return
      }
      this.glossaryOpen = true
      this.glossaryBookId = target.id
      this.glossaryBookTitle = target.title
      this.glossaryFilter = ''
      this.glossaryError = ''
      this.glossaryEntries = []
      this.cancelGlossaryForm()
      await this.loadGlossary()
    },

    closeGlossary() {
      if (this.glossarySaving) {
        return
      }
      this.glossaryOpen = false
      this.cancelGlossaryForm()
    },

    /** 顶栏「词典」的角标：选中这本书时顺手取一次，接口挂了就空着，不打扰写作 */
    async ensureGlossaryCount(bookId) {
      if (!bookId || this.glossaryCounts[bookId] != null) {
        return
      }
      await this.refreshGlossaryCount(bookId)
    },

    async refreshGlossaryCount(bookId) {
      if (!bookId) {
        return
      }
      try {
        const entries = await api.glossary(bookId)
        this.glossaryCounts = { ...this.glossaryCounts, [bookId]: entries.length }
      } catch {
        // 词典接口不可用时只留空角标
      }
    },

    async loadGlossary() {
      if (!this.glossaryBookId) {
        return
      }
      this.glossaryLoading = true
      try {
        this.glossaryEntries = await api.glossary(this.glossaryBookId)
        this.glossaryCounts = {
          ...this.glossaryCounts,
          [this.glossaryBookId]: this.glossaryEntries.length
        }
      } catch (error) {
        this.glossaryError = error.message
      } finally {
        this.glossaryLoading = false
      }
    },

    startGlossaryCreate() {
      this.glossaryFormOpen = true
      this.glossaryEditingId = null
      this.glossaryFormTarget = 'NEW'
      this.glossaryForm = { kind: 'PERSON', canonical: '', note: '', aliases: [], handling: 'VARIANT' }
      this.glossaryError = ''
      this.focusGlossaryForm()
    },

    startGlossaryEdit(entry, aliasIndex = null) {
      if (!entry) {
        return
      }
      this.glossaryFormOpen = true
      this.glossaryEditingId = entry.id
      this.glossaryFormTarget = 'NEW'
      this.glossaryForm = {
        kind: entry.kind || 'OTHER',
        canonical: entry.canonical,
        note: entry.note || '',
        handling: 'VARIANT',
        aliases: (entry.aliases || []).map((alias) => ({
          alias: alias.alias,
          handling: alias.handling
        }))
      }
      this.glossaryError = ''
      this.focusGlossaryForm(aliasIndex)
    },

    /**
     * 表单固定在滚动区顶部：词条多时点「编辑」，表单在屏幕外，看着像没反应。
     * 不跟浏览器抢滚动位置（scrollIntoView 在嵌套滚动容器里会滚过头），直接把列表拉回顶部。
     * 从某个别名点进来时（aliasIndex 有值），落到那一行的输入框，而不是标准名。
     */
    focusGlossaryForm(aliasIndex = null) {
      this.$nextTick(() => {
        if (this.$refs.glossaryScroller) {
          this.$refs.glossaryScroller.scrollTop = 0
        }
        if (aliasIndex != null && aliasIndex >= 0) {
          const inputs = document.querySelectorAll('[data-glossary-alias-input]')
          inputs[aliasIndex]?.focus({ preventScroll: true })
          return
        }
        this.$refs.glossaryCanonical?.focus({ preventScroll: true })
      })
    },

    cancelGlossaryForm() {
      this.glossaryFormOpen = false
      this.glossaryEditingId = null
      this.glossaryFormTarget = 'NEW'
      this.glossaryError = ''
    },

    /** 切到「挂到某个词条」时，输入框里多半还停着它自己的标准名，先清掉再让人填别名 */
    onGlossaryTargetChange() {
      this.glossaryError = ''
      const entry = this.glossaryTargetEntry
      if (entry && this.glossaryForm.canonical.trim() === entry.canonical) {
        this.glossaryForm.canonical = ''
      }
    },

    /** 正文里选中文字：把选区和鼠标位置记下来，浮层跟着出现 */
    captureGlossarySelection(event) {
      const el = this.editorEl()
      const selection = window.getSelection()
      if (!el || !selection || !selection.rangeCount || selection.isCollapsed) {
        this.glossarySelection.open = false
        return
      }
      const range = selection.getRangeAt(0)
      if (!el.contains(range.commonAncestorContainer)) {
        this.glossarySelection.open = false
        return
      }
      const text = cleanGlossaryTerm(range.toString())
      if (!text) {
        this.glossarySelection.open = false
        return
      }
      let x = event ? event.clientX : 0
      let y = event ? event.clientY : 0
      if (!x && !y) {
        // 键盘选词没有鼠标坐标，落在编辑区右上角
        const box = el.getBoundingClientRect()
        x = box.right - 260
        y = box.top + 48
      }
      this.glossarySelection = { open: true, x, y, text, tooLong: text.length > 120 }
    },

    hideGlossarySelection() {
      this.glossarySelection.open = false
    },

    /** 浮层按钮：已收录的直接去编辑，没收录的预填成新词条 */
    async incomeSelection() {
      const text = this.glossarySelection.text
      if (!text || this.glossarySelection.tooLong) {
        return
      }
      this.hideGlossarySelection()
      const book = this.activeBook
      if (!book) {
        return
      }
      await this.openGlossary(book)
      const entry = this.glossaryEntries.find((item) => item.canonical === text)
        || this.glossaryEntries.find((item) => (item.aliases || []).some((alias) => alias.alias === text))
      if (entry) {
        this.startGlossaryEdit(entry)
        return
      }
      this.startGlossaryCreate()
      this.glossaryForm.canonical = text
    },

    addGlossaryAlias() {
      this.glossaryForm.aliases.push({ alias: '', handling: 'VARIANT' })
    },

    removeGlossaryAlias(index) {
      this.glossaryForm.aliases.splice(index, 1)
    },

    async saveGlossaryEntry() {
      if (this.glossaryFormTarget !== 'NEW') {
        return this.saveGlossaryAlias()
      }
      const canonical = this.glossaryForm.canonical.trim()
      if (!canonical || this.glossarySaving) {
        return
      }
      const editing = this.glossaryEditingId != null
      const body = {
        kind: this.glossaryForm.kind,
        canonical,
        note: this.glossaryForm.note,
        aliases: this.glossaryForm.aliases
          .filter((row) => row.alias.trim())
          .map((row) => ({ alias: row.alias.trim(), handling: row.handling }))
      }
      this.glossarySaving = true
      this.glossaryError = ''
      try {
        if (editing) {
          await api.updateGlossary(this.glossaryEditingId, body)
        } else {
          await api.createGlossary(this.glossaryBookId, body)
        }
        await this.loadGlossary()
        this.cancelGlossaryForm()
        this.notify(editing ? '词条已更新' : '词条已添加')
      } catch (error) {
        this.glossaryError = error.message
      } finally {
        this.glossarySaving = false
      }
    },

    /**
     * 把输入框里的字挂到已有词条当别名。
     * 后端是「别名整体覆盖」，所以必须带上目标词条原有的别名一起提交，否则会把它别的别名删掉。
     */
    async saveGlossaryAlias() {
      const target = this.glossaryTargetEntry
      if (!target || this.glossarySaving) {
        return
      }
      const text = this.glossaryForm.canonical.trim()
      const handling = this.glossaryForm.handling || 'VARIANT'
      if (!text) {
        return
      }
      if (text === target.canonical) {
        this.glossaryError = '这就是「' + target.canonical + '」本身，不用再挂一遍'
        return
      }
      if ((target.aliases || []).some((alias) => alias.alias === text)) {
        this.glossaryError = '「' + text + '」已经是它的别名'
        return
      }
      if (handling === 'VARIANT' && text.length < 2) {
        this.glossaryError = '错写至少两个字；单字称呼请选「合法称呼」'
        return
      }
      const aliases = (target.aliases || [])
        .map((alias) => ({ alias: alias.alias, handling: alias.handling }))
        .concat([{ alias: text, handling }])
      this.glossarySaving = true
      this.glossaryError = ''
      try {
        await api.updateGlossary(target.id, {
          kind: target.kind,
          canonical: target.canonical,
          note: target.note || '',
          aliases
        })
        await this.loadGlossary()
        this.cancelGlossaryForm()
        this.notify('已挂到「' + target.canonical + '」：'
          + text + (handling === 'VARIANT' ? ' 记为错写' : ' 记为称呼'))
      } catch (error) {
        this.glossaryError = error.message
      } finally {
        this.glossarySaving = false
      }
    },

    async deleteGlossaryEntry(entry) {
      if (!entry) {
        return
      }
      const aliasCount = (entry.aliases || []).length
      if (!window.confirm(`删除词条「${entry.canonical}」及其 ${aliasCount} 个别名？已生成的词典意见不会自动撤回。`)) {
        return
      }
      try {
        await api.deleteGlossary(entry.id)
        await this.loadGlossary()
        this.notify('词条已删除')
      } catch (error) {
        this.glossaryError = error.message
      }
    },

    /** 专名体检：模型按形态挑专名，正确写法由人在抽屉里填，填完进词典。 */
    async openProperNouns() {
      if (!this.activeChapter || !this.activeBook || this.proofreading || this.streaming) {
        return
      }
      // 先存盘：体检读的是库里的正文，未保存的修改不算
      await this.saveChapter()
      this.properNounOpen = true
      this.properNounLoading = true
      this.properNounError = ''
      this.properNounItems = []
      this.properNounSkipped = []
      try {
        const result = await api.properNouns(this.activeChapter.id)
        this.properNounItems = (result?.items ?? []).map((item) => ({
          term: item.term,
          count: item.count,
          context: item.context,
          correct: '',
          // 类型由模型给出，人可以在抽屉里改；模型没给或不认识就归「其他」
          kind: item.kind || 'OTHER',
          saving: false
        }))
        this.properNounSkipped = result?.skipped ?? []
      } catch (error) {
        this.properNounError = error.message
      } finally {
        this.properNounLoading = false
      }
    },

    closeProperNouns() {
      // 批量写入期间不许关：抽屉一关，用户就看不到哪些条目失败了
      if (this.properNounBulkSaving) {
        return
      }
      this.properNounOpen = false
      this.properNounError = ''
    },

    /** 留空 = 原文写法就是对的，只收录不报错；填了 = 原文是错写，登记为 VARIANT。 */
    async registerProperNoun(item) {
      if (!item || item.saving || !this.activeBook) {
        return
      }
      const correct = (item.correct || '').trim()
      const canonical = correct || item.term
      const aliases = correct && correct !== item.term
        ? [{ alias: item.term, handling: 'VARIANT' }]
        : []
      item.saving = true
      try {
        await api.createGlossary(this.activeBook.id, {
          kind: item.kind,
          canonical,
          note: '专名体检登记',
          aliases
        })
        this.properNounItems = this.properNounItems.filter((entry) => entry !== item)
        void this.refreshGlossaryCount(this.activeBook.id)
        this.notify(aliases.length ? `已登记：${item.term} → ${canonical}` : `已收入词典：${canonical}`)
      } catch (error) {
        this.notify(error.message)
      } finally {
        item.saving = false
      }
    },

    /**
     * 全部收入：一次把剩下没确认的候选都写进词典。
     * 逐条串行而非并发——标准名有唯一约束，并发撞库时的报错顺序不好解释；
     * 单条失败只停在它自己身上，其余继续，最后统一汇报失败明细。
     */
    async registerAllProperNouns() {
      if (!this.activeBook || this.properNounBulkSaving || this.properNounLoading) {
        return
      }
      const pending = this.properNounItems.filter((item) => !item.saving)
      if (!pending.length) {
        return
      }
      this.properNounBulkSaving = true
      let done = 0
      const failed = []
      for (const item of pending) {
        const correct = (item.correct || '').trim()
        const canonical = correct || item.term
        const aliases = correct && correct !== item.term
          ? [{ alias: item.term, handling: 'VARIANT' }]
          : []
        item.saving = true
        try {
          await api.createGlossary(this.activeBook.id, {
            kind: item.kind,
            canonical,
            note: '专名体检登记',
            aliases
          })
          done += 1
          this.properNounItems = this.properNounItems.filter((entry) => entry !== item)
        } catch (error) {
          failed.push(`${item.term}：${error.message}`)
          item.saving = false
        }
      }
      this.properNounBulkSaving = false
      if (done) {
        void this.refreshGlossaryCount(this.activeBook.id)
      }
      this.notify(failed.length
        ? `收入 ${done} 条，${failed.length} 条失败（${failed[0]}）`
        : `已收入词典 ${done} 条`)
    },

    async ignoreProperNoun(item) {
      if (!item || !this.activeBook) {
        return
      }
      try {
        await api.ignoreProperNoun(this.activeBook.id, item.term)
        this.properNounItems = this.properNounItems.filter((entry) => entry !== item)
      } catch (error) {
        this.notify(error.message)
      }
    },

    severityChipClass(severity) {
      if (severity === 'HIGH') {
        return 'bg-red-50 text-red-700'
      }
      if (severity === 'LOW') {
        return 'bg-sky-50 text-sky-700'
      }
      return 'bg-amber-50 text-amber-700'
    },

    severityLabel(code) {
      return SEVERITY_LABELS[code] || '中'
    },

    categoryLabel(code) {
      return CATEGORY_LABELS[code] || '其他'
    },

    categoryClass(code) {
      return code === 'TERM' ? 'text-indigo-600' : 'text-stone-500'
    },

    statusLabel(code) {
      return STATUS_LABELS[code] || code
    },

    openImport() {
      this.importOpen = true
      this.importStep = 'select'
      this.importFile = null
      this.importFileName = ''
      this.importBookTitle = ''
      this.importBookAuthor = ''
      this.importMaxChars = 12000
      this.importPattern = ''
      this.importPreview = null
      this.importing = false
      this.importError = ''
    },

    closeImport() {
      if (this.importing) {
        return
      }
      this.importOpen = false
    },

    onImportFileChange(event) {
      const file = event.target.files?.[0]
      if (file) {
        this.pickFile(file)
      }
      event.target.value = ''
    },

    handleDrop(event) {
      const file = event.dataTransfer?.files?.[0]
      if (file) {
        this.pickFile(file)
      }
    },

    pickFile(file) {
      if (!/\.(txt|md|markdown)$/i.test(file.name)) {
        this.importError = '仅支持 .txt / .md / .markdown 文件'
        return
      }
      if (file.size > 32 * 1024 * 1024) {
        this.importError = '文件超过 32MB 上限'
        return
      }
      this.importFile = file
      this.importFileName = file.name
      this.importBookTitle = file.name.replace(/\.(txt|md|markdown)$/i, '')
      this.importStep = 'select'
      this.importPreview = null
      this.importError = ''
      this.runPreview()
    },

    async runPreview() {
      if (!this.importFile || this.importing) {
        return
      }
      this.importing = true
      this.importError = ''
      try {
        this.importPreview = await api.previewImport(this.importFile, {
          maxChars: this.importMaxChars,
          pattern: this.importPattern
        })
        this.importStep = 'preview'
      } catch (error) {
        this.importPreview = null
        this.importError = error.message
      } finally {
        this.importing = false
      }
    },

    async confirmImport() {
      if (!this.importFile || !this.importPreview || this.importing) {
        return
      }
      this.importing = true
      this.importError = ''
      try {
        const result = await api.commitImport(this.importFile, {
          title: this.importBookTitle,
          author: this.importBookAuthor,
          maxChars: this.importMaxChars,
          pattern: this.importPattern
        })
        this.importOpen = false
        await this.refreshBooks()
        const book = this.books.find((item) => item.id === result.bookId)
        if (book) {
          book.expanded = true
          book.chapters = await api.listChapters(book.id)
          const first = book.chapters[0]
          if (first) {
            await this.openChapter(book, first)
          }
        }
        this.notify(`已导入《${result.title}》共 ${result.chapterCount} 章`)
      } catch (error) {
        this.importError = error.message
      } finally {
        this.importing = false
      }
    },

    async openSettings() {
      this.settingsOpen = true
      this.settingsError = ''
      this.modelOptions = []
      this.closeModelPanel()
      this.settingsLoading = true
      try {
        const saved = await api.aiSettings()
        this.settings = { ...saved, apiKey: '', clearApiKey: false }
        this.providerDrafts = {
          [saved.provider]: { baseUrl: saved.baseUrl, model: saved.model }
        }
      } catch (error) {
        this.settingsError = error.message
      } finally {
        this.settingsLoading = false
      }
    },

    closeSettings() {
      if (this.settingsSaving) {
        return
      }
      this.settingsOpen = false
    },

    selectProvider(code) {
      if (this.settings.provider === code) {
        return
      }
      this.providerDrafts = {
        ...this.providerDrafts,
        [this.settings.provider]: { baseUrl: this.settings.baseUrl, model: this.settings.model }
      }
      const draft = this.providerDrafts[code]
      this.settings.provider = code
      this.settings.providerLabel = code === 'OLLAMA' ? 'Ollama' : 'OpenAI 兼容'
      this.settings.baseUrl = draft?.baseUrl
        || (code === 'OLLAMA' ? 'http://localhost:11434' : 'https://api.openai.com/v1')
      this.settings.model = draft?.model || ''
      this.modelOptions = []
      this.closeModelPanel()
      this.settingsError = ''
    },

    applyPreset(index) {
      const preset = PROVIDER_PRESETS[index]
      if (!preset) {
        return
      }
      this.settings.baseUrl = preset.baseUrl
      this.modelOptions = []
      this.closeModelPanel()
      this.settingsError = ''
    },

    openModelPanel() {
      if (!this.modelOptions.length) {
        return
      }
      this.modelFilter = ''
      this.modelActiveIndex = -1
      this.modelPanelOpen = true
    },

    closeModelPanel() {
      this.modelPanelOpen = false
      this.modelActiveIndex = -1
    },

    /** 用户手动输入时才按关键词过滤，避免已保存的模型名把其它候选全部过滤掉 */
    onModelInput() {
      this.modelFilter = this.settings.model || ''
      this.modelActiveIndex = -1
      this.modelPanelOpen = this.modelOptions.length > 0
    },

    pickModel(name) {
      this.settings.model = name
      this.settingsError = ''
      this.closeModelPanel()
    },

    moveModelActive(step) {
      if (!this.modelPanelOpen) {
        this.openModelPanel()
        return
      }
      const total = this.filteredModelOptions.length
      if (!total) {
        return
      }
      this.modelActiveIndex = (this.modelActiveIndex + step + total) % total
      this.$nextTick(() => {
        this.$refs.modelPanel
          ?.querySelector(`[data-model-index="${this.modelActiveIndex}"]`)
          ?.scrollIntoView({ block: 'nearest' })
      })
    },

    chooseActiveModel() {
      const name = this.filteredModelOptions[this.modelActiveIndex]
      if (name) {
        this.pickModel(name)
      } else {
        this.closeModelPanel()
      }
    },

    async loadModels() {
      if (this.modelsLoading) {
        return
      }
      this.modelsLoading = true
      this.settingsError = ''
      try {
        const models = await api.aiModels({
          provider: this.settings.provider,
          baseUrl: this.settings.baseUrl,
          apiKey: this.settings.apiKey || null
        })
        this.modelOptions = models || []
        this.modelFilter = ''
        this.modelActiveIndex = -1
        if (!this.modelOptions.length) {
          this.settingsError = '没有取到模型，请确认服务已启动，或直接手动填写模型名'
          this.modelPanelOpen = false
        } else {
          if (!this.settings.model) {
            this.settings.model = this.modelOptions[0]
          }
          this.modelPanelOpen = true
        }
      } catch (error) {
        this.modelOptions = []
        this.closeModelPanel()
        this.settingsError = error.message
      } finally {
        this.modelsLoading = false
      }
    },

    async saveSettings() {
      if (this.settingsSaving) {
        return
      }
      const model = (this.settings.model || '').trim()
      if (!model) {
        this.settingsError = '模型不能为空'
        return
      }
      this.settingsSaving = true
      this.settingsError = ''
      try {
        const saved = await api.saveAiSettings({
          provider: this.settings.provider,
          baseUrl: this.settings.baseUrl,
          model,
          temperature: Number(this.settings.temperature),
          numCtx: Number(this.settings.numCtx),
          thinking: !!this.settings.thinking,
          apiKey: this.settings.apiKey ? this.settings.apiKey.trim() : null,
          clearApiKey: !!this.settings.clearApiKey
        })
        this.settings = { ...saved, apiKey: '', clearApiKey: false }
        try {
          this.meta = await api.meta()
        } catch {
          // 顶栏刷新失败不影响保存结果
        }
        this.settingsOpen = false
        this.notify(`已切换到 ${saved.providerLabel} · ${saved.model}`)
      } catch (error) {
        this.settingsError = error.message
      } finally {
        this.settingsSaving = false
      }
    },

    formatNumber(value) {
      return (value ?? 0).toLocaleString('zh-CN')
    },

    formatSize(bytes) {
      if (!bytes) {
        return '0 KB'
      }
      return bytes >= 1024 * 1024
        ? (bytes / 1024 / 1024).toFixed(1) + ' MB'
        : Math.max(1, Math.round(bytes / 1024)) + ' KB'
    },

    openBookModal() {
      this.modal = { open: true, type: 'book', title: '', author: '', genre: '', bookId: null }
      this.$nextTick(() => this.$refs.modalTitle?.focus())
    },

    openChapterModal(book) {
      this.modal = { open: true, type: 'chapter', title: '', author: '', genre: '', bookId: book.id }
      this.$nextTick(() => this.$refs.modalTitle?.focus())
    },

    async submitModal() {
      const title = this.modal.title.trim()
      if (!title) {
        return
      }
      try {
        if (this.modal.type === 'book') {
          const created = await api.createBook({
            title,
            author: this.modal.author,
            genre: this.modal.genre,
            summary: ''
          })
          this.modal.open = false
          await this.refreshBooks()
          const book = this.books.find((item) => item.id === created.id)
          if (book) {
            book.expanded = true
            book.chapters = []
          }
          this.activeBookId = created.id
          this.notify('书籍已创建，接着添加章节')
        } else {
          const book = this.books.find((item) => item.id === this.modal.bookId)
          const created = await api.createChapter(this.modal.bookId, { title, content: '' })
          this.modal.open = false
          if (book) {
            book.chapters = await api.listChapters(book.id)
            const chapter = book.chapters.find((item) => item.id === created.id)
            if (chapter) {
              await this.openChapter(book, chapter)
            }
          }
        }
      } catch (error) {
        this.notify(error.message)
      }
    },

    notify(message) {
      this.toast = message
      clearTimeout(this.toastTimer)
      this.toastTimer = setTimeout(() => {
        this.toast = ''
      }, 3200)
    }
  }
}
