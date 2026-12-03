async function request(url, options = {}) {
  const { headers: customHeaders, ...rest } = options
  const isFormData = rest.body instanceof FormData
  const headers = isFormData
    ? { ...(customHeaders || {}) }
    : { 'Content-Type': 'application/json', ...(customHeaders || {}) }

  const response = await fetch(url, { ...rest, headers })
  const text = await response.text()
  let payload = null
  try {
    payload = text ? JSON.parse(text) : null
  } catch {
    payload = null
  }
  if (!response.ok || (payload && payload.code !== 0)) {
    throw new Error(payload?.message || `请求失败 (${response.status})`)
  }
  return payload?.data
}

/**
 * POST + SSE：EventSource 不支持请求体，这里用 fetch 流式读取并解析 SSE 帧。
 */
async function streamSse(url, body, onEvent, signal) {
  const response = await fetch(url, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', Accept: 'text/event-stream' },
    body: JSON.stringify(body ?? {}),
    signal
  })

  if (!response.ok) {
    let message = `请求失败 (${response.status})`
    try {
      const payload = await response.json()
      message = payload?.message || message
    } catch {
      // 非 JSON 错误体，保留状态码信息
    }
    throw new Error(message)
  }
  if (!response.body) {
    throw new Error('当前浏览器不支持流式响应')
  }

  const reader = response.body.getReader()
  const decoder = new TextDecoder('utf-8')
  let buffer = ''

  while (true) {
    const { done, value } = await reader.read()
    if (done) {
      break
    }
    buffer += decoder.decode(value, { stream: true })
    const frames = buffer.split(/\r?\n\r?\n/)
    buffer = frames.pop() ?? ''
    for (const frame of frames) {
      const data = frame
        .split(/\r?\n/)
        .filter((line) => line.startsWith('data:'))
        .map((line) => line.slice(5).trim())
        .join('\n')
      if (!data) {
        continue
      }
      try {
        onEvent(JSON.parse(data))
      } catch {
        // 跳过无法解析的心跳/注释帧
      }
    }
  }
}

export const api = {
  meta: () => request('/api/meta'),

  aiSettings: () => request('/api/ai/settings'),
  saveAiSettings: (body) => request('/api/ai/settings', { method: 'PUT', body: JSON.stringify(body) }),
  aiModels: (body) => request('/api/ai/models', { method: 'POST', body: JSON.stringify(body) }),

  listBooks: () => request('/api/books'),
  createBook: (body) => request('/api/books', { method: 'POST', body: JSON.stringify(body) }),
  updateBook: (id, body) => request(`/api/books/${id}`, { method: 'PUT', body: JSON.stringify(body) }),
  deleteBook: (id) => request(`/api/books/${id}`, { method: 'DELETE' }),

  listChapters: (bookId) => request(`/api/books/${bookId}/chapters`),
  createChapter: (bookId, body) =>
    request(`/api/books/${bookId}/chapters`, { method: 'POST', body: JSON.stringify(body) }),
  getChapter: (id) => request(`/api/chapters/${id}`),
  updateChapter: (id, body) =>
    request(`/api/chapters/${id}`, { method: 'PUT', body: JSON.stringify(body) }),
  deleteChapter: (id) => request(`/api/chapters/${id}`, { method: 'DELETE' }),

  chatHistory: (chapterId) => request(`/api/chat/history?chapterId=${encodeURIComponent(chapterId)}`),

  listIssues: (chapterId) => request(`/api/chapters/${chapterId}/issues`),
  proofread: (chapterId, onEvent, signal) =>
    streamSse(`/api/chapters/${chapterId}/proofread`, {}, onEvent, signal),
  applyIssue: (issueId) =>
    request(`/api/chapter-issues/${issueId}/apply`, { method: 'POST' }),
  ignoreIssue: (issueId) =>
    request(`/api/chapter-issues/${issueId}/status`, {
      method: 'PUT',
      body: JSON.stringify({ status: 'IGNORED' })
    }),
  reopenIssue: (issueId) =>
    request(`/api/chapter-issues/${issueId}/status`, {
      method: 'PUT',
      body: JSON.stringify({ status: 'OPEN' })
    }),
  undoChapter: (chapterId) =>
    request(`/api/chapters/${chapterId}/undo`, { method: 'POST' }),

  glossary: (bookId) => request(`/api/books/${bookId}/glossary`),
  createGlossary: (bookId, body) =>
    request(`/api/books/${bookId}/glossary`, { method: 'POST', body: JSON.stringify(body) }),
  updateGlossary: (entryId, body) =>
    request(`/api/glossary/${entryId}`, { method: 'PUT', body: JSON.stringify(body) }),
  deleteGlossary: (entryId) =>
    request(`/api/glossary/${entryId}`, { method: 'DELETE' }),
  glossaryCheck: (chapterId) =>
    request(`/api/chapters/${chapterId}/glossary-check`, { method: 'POST' }),

  // 专名体检要调模型，用 POST；忽略表按书存
  properNouns: (chapterId) =>
    request(`/api/chapters/${chapterId}/proper-nouns`, { method: 'POST' }),
  ignoreProperNoun: (bookId, term) =>
    request(`/api/books/${bookId}/proper-noun-ignores`, {
      method: 'POST',
      body: JSON.stringify({ term })
    }),
  unignoreProperNoun: (bookId, term) =>
    request(`/api/books/${bookId}/proper-noun-ignores?term=${encodeURIComponent(term)}`, {
      method: 'DELETE'
    }),

  previewImport: (file, options = {}) => {
    const form = new FormData()
    form.append('file', file)
    if (options.maxChars) form.append('maxChars', String(options.maxChars))
    if (options.pattern) form.append('pattern', options.pattern)
    return request('/api/import/preview', { method: 'POST', body: form })
  },

  commitImport: (file, options = {}) => {
    const form = new FormData()
    form.append('file', file)
    if (options.title) form.append('title', options.title)
    if (options.author) form.append('author', options.author)
    if (options.genre) form.append('genre', options.genre)
    if (options.maxChars) form.append('maxChars', String(options.maxChars))
    if (options.pattern) form.append('pattern', options.pattern)
    return request('/api/import/commit', { method: 'POST', body: form })
  },

  streamChat: (body, onEvent, signal) => streamSse('/api/chat/stream', body, onEvent, signal)
}
