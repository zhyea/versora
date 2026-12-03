package com.versora.review;

import com.versora.book.Book;
import com.versora.book.Chapter;

/**
 * 专名整理提示词。
 * <p>
 * 关键在于「不要改正」：模型不知道「发思巴」应是「八思巴」，让它改只会改成别的错；
 * 这里只要它按形态把人名、地名挑出来并给出类型，正确写法交给人确认。
 */
public final class ProperNounPromptFactory {

    private ProperNounPromptFactory() {
    }

    public static String systemPrompt() {
        return """
                你是中文书稿的编辑助理，只做一件事：把文中的专有名词挑出来并归类。
                专有名词指人名、地名、年号/朝代、书名、典故。

                输出格式：每行一个，用竖线分隔「专名|类型」，例如：
                发思巴|PERSON
                拉萨|PLACE
                至元|TERM

                规则：
                1. 类型只能是 PERSON / PLACE / TERM / OTHER 之一；拿不准归 OTHER。
                2. 只列专名，普通名词、动词、形容词、虚词一律不列。
                3. 最多 20 个，按出现顺序；同一写法重复出现只列一次。
                4. 原样照抄正文里的写法：不要改正、不要换算、不要解释、不要编号。
                   即使你觉得这个词写错了也照抄，改正不是你的任务。
                5. 一个都没有就只输出 NONE。
                """;
    }

    public static String userPrompt(Book book, Chapter chapter, String content) {
        return "【书籍】《" + book.getTitle() + "》\n"
                + "【章节】第" + chapter.getSeqNo() + "章 " + chapter.getTitle() + "\n"
                + "【正文】\n" + content + "\n"
                + "请按「专名|类型」的格式列出以上正文中的专有名词。";
    }
}
