package com.versora.ai;

import com.versora.book.Book;
import com.versora.book.Chapter;
import com.versora.chat.ChatMessage;
import com.versora.common.TextMetrics;

import java.util.List;

/**
 * 提示词组装。放在一处，方便后续按模式迭代而不用改服务逻辑。
 */
public final class PromptFactory {

    private PromptFactory() {
    }

    public static String systemPrompt(EditMode mode) {
        return """
                你是一位资深的中文图书编辑，正在协助作者打磨书稿。
                写作规则：
                1. 只输出编辑结果或编辑意见，不要复述任务，不要以"好的""以下是"开头。
                2. 保持作者原有的叙事视角、人称与语气，不擅自改动情节与设定。
                3. 使用简体中文，标点遵循中文规范；保留原有段落划分习惯。
                4. 不编造原文没有出现的事实、人名与数据。
                5. 若提供了【本书术语表】，人名、地名、术语一律使用表中的标准名；
                   不要自行音译、改写，也不要使用表里标注为“错写”的写法。
                """ + taskOf(mode);
    }

    private static String taskOf(EditMode mode) {
        return switch (mode) {
            case POLISH -> "本次任务：润色给定文稿，改善用词、节奏与句间衔接，篇幅与原稿相当。";
            case REWRITE -> "本次任务：在保留原意与信息量的前提下改写给定文稿，可调整句式结构。";
            case CONTINUE -> "本次任务：从文稿结尾处自然续写 300-500 字，不重复已有内容，不另起小标题。";
            case SUMMARY -> "本次任务：为给定章节写一段 150 字以内的内容摘要，并列出 3-5 个关键情节点。";
            case PROOFREAD -> "本次任务：校对给定文稿，逐条列出错别字、语法、标点及前后矛盾之处，"
                    + "每条给出原文片段与修改建议；不要重写全文。";
            case QA -> "本次任务：基于给定章节内容回答作者的问题；若信息不足，明确指出缺少什么，不要臆测。";
        };
    }

    public static String userPrompt(Book book, Chapter chapter, EditMode mode,
                                    List<ChatMessage> history, String instruction,
                                    int maxChapterChars, String glossaryBlock) {
        StringBuilder sb = new StringBuilder(512);
        sb.append("【书籍】《").append(book.getTitle()).append('》');
        if (book.getGenre() != null && !book.getGenre().isBlank()) {
            sb.append("（").append(book.getGenre()).append("）");
        }
        if (book.getAuthor() != null && !book.getAuthor().isBlank()) {
            sb.append(" 作者：").append(book.getAuthor());
        }
        sb.append('\n');

        sb.append("【章节】第").append(chapter.getSeqNo()).append("章 ").append(chapter.getTitle()).append('\n');
        if (glossaryBlock != null && !glossaryBlock.isBlank()) {
            sb.append(glossaryBlock).append('\n');
        }

        String content = chapter.getContent() == null ? "" : chapter.getContent();
        boolean truncated = content.length() > maxChapterChars;
        sb.append("【章节正文").append(truncated ? "（超长已截断）" : "").append("】\n");
        sb.append(TextMetrics.truncate(content, maxChapterChars)).append('\n');

        if (!history.isEmpty()) {
            sb.append("【最近对话】\n");
            for (ChatMessage message : history) {
                String speaker = "user".equals(message.getRole()) ? "作者" : "编辑";
                sb.append(speaker).append("：")
                        .append(TextMetrics.truncate(message.getContent(), 600))
                        .append('\n');
            }
        }

        sb.append("【本次指令】\n");
        if (instruction == null || instruction.isBlank()) {
            sb.append("请按当前模式（").append(mode.label()).append("）处理本章正文。");
        } else {
            sb.append(instruction.trim());
        }
        return sb.toString();
    }
}
