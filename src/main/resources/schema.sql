CREATE TABLE IF NOT EXISTS book (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY,
    title       VARCHAR(200)  NOT NULL,
    author      VARCHAR(120),
    genre       VARCHAR(60),
    summary     VARCHAR(1000),
    status      VARCHAR(20)   NOT NULL DEFAULT 'DRAFT',
    source_file VARCHAR(255),
    created_at  TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at  TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS chapter (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY,
    book_id     BIGINT        NOT NULL,
    title       VARCHAR(200)  NOT NULL,
    seq_no      INT           NOT NULL DEFAULT 0,
    content     CLOB,
    word_count  INT           NOT NULL DEFAULT 0,
    status      VARCHAR(20)   NOT NULL DEFAULT 'DRAFT',
    created_at  TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at  TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_chapter_book FOREIGN KEY (book_id) REFERENCES book (id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_chapter_book_seq ON chapter (book_id, seq_no);

-- 兼容已存在的库：补列（幂等）
ALTER TABLE book ADD COLUMN IF NOT EXISTS source_file VARCHAR(255);
ALTER TABLE chapter ADD COLUMN IF NOT EXISTS status VARCHAR(20) DEFAULT 'DRAFT' NOT NULL;

CREATE TABLE IF NOT EXISTS chat_session (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY,
    book_id     BIGINT,
    chapter_id  BIGINT,
    title       VARCHAR(200),
    created_at  TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_chat_session_chapter ON chat_session (chapter_id);

CREATE TABLE IF NOT EXISTS chat_message (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY,
    session_id  BIGINT        NOT NULL,
    role        VARCHAR(20)   NOT NULL,
    content     CLOB          NOT NULL,
    created_at  TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_chat_message_session FOREIGN KEY (session_id) REFERENCES chat_session (id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_chat_message_session ON chat_message (session_id, id);

-- 模型供应商配置：单行表（id 固定为 1），由 AiProviderConfigService 首次启动时用 application.yml 的值播种
CREATE TABLE IF NOT EXISTS ai_setting (
    id           INT PRIMARY KEY,
    provider     VARCHAR(32)   NOT NULL DEFAULT 'OLLAMA',
    base_url     VARCHAR(500)  NOT NULL,
    api_key      VARCHAR(1000),
    model        VARCHAR(200)  NOT NULL,
    temperature  DOUBLE        NOT NULL DEFAULT 0.7,
    num_ctx      INT           NOT NULL DEFAULT 32768,
    thinking     BOOLEAN       NOT NULL DEFAULT TRUE,
    updated_at   TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- 校对意见：quote_text 是正文里的真实片段，offsets 为 UTF-16 下标（与 JS slice 一致）
-- source：AI = 模型校对（整体重算），GLOSSARY = 词典检查（按词典重算），两者互不清理
CREATE TABLE IF NOT EXISTS chapter_issue (
    id           BIGINT AUTO_INCREMENT PRIMARY KEY,
    chapter_id   BIGINT        NOT NULL,
    quote_text   VARCHAR(400)  NOT NULL,
    start_offset INT           NOT NULL DEFAULT 0,
    end_offset   INT           NOT NULL DEFAULT 0,
    category     VARCHAR(20)   NOT NULL DEFAULT 'OTHER',
    severity     VARCHAR(10)   NOT NULL DEFAULT 'MEDIUM',
    suggestion   VARCHAR(2000),
    reason       VARCHAR(1000),
    status       VARCHAR(16)   NOT NULL DEFAULT 'OPEN',
    source       VARCHAR(16)   NOT NULL DEFAULT 'AI',
    created_at   TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at   TIMESTAMP     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_chapter_issue_chapter FOREIGN KEY (chapter_id) REFERENCES chapter (id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_chapter_issue_chapter ON chapter_issue (chapter_id, status);

-- 兼容已存在的库：补列（幂等）
ALTER TABLE chapter_issue ADD COLUMN IF NOT EXISTS source VARCHAR(16) DEFAULT 'AI' NOT NULL;
CREATE INDEX IF NOT EXISTS idx_chapter_issue_chapter_source ON chapter_issue (chapter_id, source);

-- 正文快照：每采纳一条意见写一条，撤销按最近一条回滚
CREATE TABLE IF NOT EXISTS chapter_revision (
    id             BIGINT AUTO_INCREMENT PRIMARY KEY,
    chapter_id     BIGINT      NOT NULL,
    content_before CLOB        NOT NULL,
    content_after  CLOB        NOT NULL,
    source         VARCHAR(20) NOT NULL DEFAULT 'PROOFREAD',
    issue_id       BIGINT,
    created_at     TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_chapter_revision_chapter FOREIGN KEY (chapter_id) REFERENCES chapter (id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_chapter_revision_chapter ON chapter_revision (chapter_id, id);

-- 图书词典：书级维护的标准名（人物/地名/术语），删书级联
CREATE TABLE IF NOT EXISTS book_glossary_entry (
    id         BIGINT AUTO_INCREMENT PRIMARY KEY,
    book_id    BIGINT       NOT NULL,
    kind       VARCHAR(16)  NOT NULL DEFAULT 'OTHER',
    canonical  VARCHAR(120) NOT NULL,
    note       VARCHAR(500),
    created_at TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_glossary_entry_book FOREIGN KEY (book_id) REFERENCES book (id) ON DELETE CASCADE
);

CREATE UNIQUE INDEX IF NOT EXISTS uk_glossary_entry_book_canonical ON book_glossary_entry (book_id, canonical);
CREATE INDEX IF NOT EXISTS idx_glossary_entry_book ON book_glossary_entry (book_id, kind);

-- 别名：VARIANT = 错写必须统一（命中即报）；NICKNAME = 合法称呼（只给模型提示，不报错）
CREATE TABLE IF NOT EXISTS book_glossary_alias (
    id         BIGINT AUTO_INCREMENT PRIMARY KEY,
    entry_id   BIGINT       NOT NULL,
    alias_text VARCHAR(120) NOT NULL,
    handling   VARCHAR(16)  NOT NULL DEFAULT 'VARIANT',
    created_at TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_glossary_alias_entry FOREIGN KEY (entry_id) REFERENCES book_glossary_entry (id) ON DELETE CASCADE
);

CREATE UNIQUE INDEX IF NOT EXISTS uk_glossary_alias_entry_text ON book_glossary_alias (entry_id, alias_text);
CREATE INDEX IF NOT EXISTS idx_glossary_alias_text ON book_glossary_alias (alias_text);

-- 合法用词白名单：方言 / 古语 / 专名 / 固定搭配。
-- 用途是「否决」而不是「提示」：模型给出的修改只要动到这些词，落库前直接丢弃。
-- book_id 为 NULL 表示全书通用（跨书生效），用于方言这类与本作品无关的词。
CREATE TABLE IF NOT EXISTS review_whitelist (
    id         BIGINT AUTO_INCREMENT PRIMARY KEY,
    book_id    BIGINT,
    term       VARCHAR(60)  NOT NULL,
    kind       VARCHAR(16)  NOT NULL DEFAULT 'DIALECT',
    note       VARCHAR(500),
    created_at TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_whitelist_book FOREIGN KEY (book_id) REFERENCES book (id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_whitelist_book ON review_whitelist (book_id);
CREATE INDEX IF NOT EXISTS idx_whitelist_term ON review_whitelist (term);

-- 专名体检的「已忽略」记录：模型反复抽出的官职、庙号之类的噪声，忽略一次就不再出现。
-- 和词典分开：忽略只是「别提示我」，不代表该词有错或必须统一写法。
CREATE TABLE IF NOT EXISTS proper_noun_ignore (
    id         BIGINT AUTO_INCREMENT PRIMARY KEY,
    book_id    BIGINT      NOT NULL,
    term       VARCHAR(60) NOT NULL,
    created_at TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_proper_noun_ignore_book FOREIGN KEY (book_id) REFERENCES book (id) ON DELETE CASCADE
);

CREATE UNIQUE INDEX IF NOT EXISTS uk_proper_noun_ignore ON proper_noun_ignore (book_id, term);
