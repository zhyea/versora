import { api } from './api'

const MODES = [
  { code: 'POLISH', label: '润色' },
  { code: 'REWRITE', label: '改写' },
  { code: 'CONTINUE', label: '续写' },
  { code: 'SUMMARY', label: '摘要' },
  { code: 'PROOFREAD', label: '校对' },
  { code: 'QA', label: '问答' }
]

function countChars(text) {
  return (text || '').replace(/\s/g, '').length
}

export function versoraApp() {
  return {
    meta: { model: '…', version: '' },
    books: [],
    activeBookId: null,
    activeChapter: null,
    messages: [],
    sessionId: null,
    mode: 'POLISH',
    modes: MODES,
    instruction: '',
    streaming: false,
    saving: false,
    saveState: '',
    toast: '',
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
      if (this.activeChapter && this.activeChapter.id !== chapter.id) {
        await this.saveChapter()
      }
      this.activeBookId = book.id
      try {
        this.activeChapter = await api.getChapter(chapter.id)
        this.saveState = ''
        await this.loadHistory(chapter.id)
      } catch (error) {
        this.notify(error.message)
      }
    },

    async loadHistory(chapterId) {
      this.messages = []
      this.sessionId = null
      try {
        const history = await api.chatHistory(chapterId)
        this.sessionId = history?.sessionId ?? null
        this.messages = history?.messages ?? []
      } catch (error) {
        this.notify(error.message)
      }
      this.$nextTick(() => this.scrollChat())
    },

    async saveChapter() {
      if (!this.activeChapter || this.saving) {
        return
      }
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
      this.messages.push({ role: 'assistant', content: '' })
      this.instruction = ''
      this.streaming = true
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
            if (event.type === 'delta') {
              const target = this.messages[index]
              if (target) {
                target.content += event.text
                this.scrollChat()
              }
            } else if (event.type === 'done') {
              if (event.sessionId) {
                this.sessionId = event.sessionId
              }
            } else if (event.type === 'error') {
              this.appendError(index, `模型调用失败：${event.text}`)
            }
          }
        )
      } catch (error) {
        this.appendError(index, `请求失败：${error.message}`)
      } finally {
        this.streaming = false
        if (!this.messages[index]?.content) {
          this.messages.splice(index, 1)
        }
        this.$nextTick(() => this.scrollChat())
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

    async applyToChapter(message) {
      if (!this.activeChapter || !message.content) {
        return
      }
      const confirmed = window.confirm('用这段 AI 结果替换当前章节正文？原有内容会被覆盖。')
      if (!confirmed) {
        return
      }
      this.activeChapter.content = message.content
      await this.saveChapter()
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
