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
