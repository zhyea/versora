-- 仅在空库时写入示例书稿，重启不会重复插入
INSERT INTO book (title, author, genre, summary, status)
SELECT '示例书稿 · 山海旧事', '未署名', '小说', '用于验证骨架链路的示例书籍，可直接删除。', 'DRAFT'
WHERE NOT EXISTS (SELECT 1 FROM book);

INSERT INTO chapter (book_id, title, seq_no, content, word_count)
SELECT b.id, '第一章 渡口', 1,
       '渡口的雾还没散。老周把船缆在木桩上绕了三圈，抬头看了一眼对岸，那里什么也看不清。' || CHAR(10) ||
       '他把手插进袖子里，想着今天大概不会有客人了。' || CHAR(10) ||
       '脚步声是从石阶下面传来的，很轻，像是怕惊动什么。',
       96
FROM book b
WHERE b.title = '示例书稿 · 山海旧事'
  AND NOT EXISTS (SELECT 1 FROM chapter c WHERE c.book_id = b.id);
