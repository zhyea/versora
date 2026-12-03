package com.versora.review;

import com.versora.book.Book;
import com.versora.book.Chapter;

/**
 * 校对提示词。和 PromptFactory 分开：校对要求「可定位的片段 + 固定块格式」，
 * 与普通编辑的自由文本输出不是一回事，混在一起会互相污染。
 */
public final class ProofreadPromptFactory {

    private ProofreadPromptFactory() {
    }

    public static String systemPrompt() {
        return systemPrompt("");
    }

    /**
     * @param whitelistBlock 【本书合法用词】段落，可为空。为空时与旧版提示词完全一致。
     */
    public static String systemPrompt(String whitelistBlock) {
        String base = """
                你是一位资深的中文图书校对编辑，只做纠错，不做风格改写。
                通读正文，找出确定的错别字、标点误用、语法错误、前后矛盾与明显冗余，按下面的块格式逐条输出。

                #ISSUE
                QUOTE: 原文片段
                SUGGESTION: 修改后的文本
                CATEGORY: TYPO
                SEVERITY: HIGH
                REASON: 一句话说明
                #END

                规则：
                1. QUOTE 必须从正文中逐字复制，长度 2-60 字，单行，不含换行；同一处只报一次。
                2. SUGGESTION 是替换 QUOTE 的最终文本，只改必要部分，保持原意、人称与语气。
                3. CATEGORY 只能是 TYPO / PUNCT / GRAMMAR / FACT / TERM / REDUNDANT / OTHER 之一。
                4. SEVERITY 只能是 HIGH / MEDIUM / LOW；把握不大用 LOW，宁缺毋滥。
                5. 最多 20 条，按正文出现顺序排列。
                6. 只输出上述块，不要开场白、总结、编号列表或 Markdown 代码块。
                7. 若提供了【本书术语表】：标准名是唯一正确写法；正文出现“错写”列的写法时，
                   CATEGORY 用 TERM，SUGGESTION 只把该名称换成标准名；“合法称呼”列属于正常行文，不要报。
                8. 没有发现确定错误时，只输出一行：NO_ISSUES
                """;
        if (whitelistBlock == null || whitelistBlock.isBlank()) {
            return base;
        }
        return base + "\n" + whitelistBlock
                + "9. 【本书合法用词】里列出的词属于正常行文，不得作为错误报出，也不得在 SUGGESTION 里改动。\n";
    }

    /**
     * 分块上下文。
     *
     * @param index         块序号，从 0 开始
     * @param total         总块数；&lt;= 1 表示整章一次送
     * @param startChar     本块在全文中的起始字符下标（含）
     * @param endChar       本块在全文中的结束字符下标（不含）
     * @param truncatedTail 章节超出 max-chunks，尾部未纳入本次校对
     */
    public record ChunkContext(int index, int total, int startChar, int endChar, boolean truncatedTail) {
    }

    public static String userPrompt(Book book, Chapter chapter, String content,
                                    ChunkContext context, String glossaryBlock) {
        StringBuilder sb = new StringBuilder(content.length() + 768);
        sb.append("【书籍】《").append(book.getTitle()).append('》');
        if (book.getAuthor() != null && !book.getAuthor().isBlank()) {
            sb.append(" 作者：").append(book.getAuthor());
        }
        sb.append('\n');
        sb.append("【章节】第").append(chapter.getSeqNo()).append("章 ").append(chapter.getTitle()).append('\n');
        if (glossaryBlock != null && !glossaryBlock.isBlank()) {
            sb.append(glossaryBlock).append('\n');
        }
        if (context.total() <= 1) {
            sb.append("【正文】\n");
        } else {
            // 明说这是节选：免得模型把「没有开头标题」当成结构错误，也压制对重复段落的冗余误判
            sb.append("【正文 · 全文第 ").append(context.index() + 1).append('/').append(context.total())
                    .append(" 部分（第 ").append(context.startChar() + 1).append('–')
                    .append(context.endChar()).append(" 字）】\n");
        }
        sb.append(content).append('\n');
        sb.append("请校对以上正文，按系统提示的块格式输出。");
        if (context.truncatedTail()) {
            sb.append("\n（本章过长，后续内容未纳入本次校对，不要由此推断结尾缺失。）");
        }
        return sb.toString();
    }
}
