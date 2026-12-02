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
        return """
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
                3. CATEGORY 只能是 TYPO / PUNCT / GRAMMAR / FACT / REDUNDANT / OTHER 之一。
                4. SEVERITY 只能是 HIGH / MEDIUM / LOW；把握不大用 LOW，宁缺毋滥。
                5. 最多 20 条，按正文出现顺序排列。
                6. 只输出上述块，不要开场白、总结、编号列表或 Markdown 代码块。
                7. 没有发现确定错误时，只输出一行：NO_ISSUES
                """;
    }

    public static String userPrompt(Book book, Chapter chapter, String content, boolean truncated) {
        StringBuilder sb = new StringBuilder(content.length() + 256);
        sb.append("【书籍】《").append(book.getTitle()).append('》');
        if (book.getAuthor() != null && !book.getAuthor().isBlank()) {
            sb.append(" 作者：").append(book.getAuthor());
        }
        sb.append('\n');
        sb.append("【章节】第").append(chapter.getSeqNo()).append("章 ").append(chapter.getTitle()).append('\n');
        sb.append("【正文").append(truncated ? "（超长已截断，只校对以下部分）" : "").append("】\n");
        sb.append(content).append('\n');
        sb.append("请校对以上正文，按系统提示的块格式输出。");
        return sb.toString();
    }
}
