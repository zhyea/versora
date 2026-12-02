package com.versora.importing;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ChapterSplitterTest {

    private static SplitOptions options(int maxChars) {
        return new SplitOptions(maxChars, ChapterSplitter.DEFAULT_HEADING_PATTERN);
    }

    @Test
    void splitsChineseChapterHeadings() {
        String text = "第一章 渡口\n\n渡口的雾还没散。\n\n"
                + "第二章 归途\n\n他沿着河走。\n\n"
                + "第三章 尾声\n\n天亮了。\n";

        SplitResult result = ChapterSplitter.split(text, options(10000));

        assertThat(result.chapters()).hasSize(3);
        assertThat(result.chapters().get(0).title()).isEqualTo("第一章 渡口");
        assertThat(result.chapters().get(1).title()).isEqualTo("第二章 归途");
        assertThat(result.chapters().get(0).content()).contains("渡口的雾还没散");
        assertThat(result.autoSplit()).isFalse();
    }

    @Test
    void stripsMarkdownHeadingPrefix() {
        String text = "## 第一章 起风\n\n正文一。\n\n## 第二章 落雨\n\n正文二。\n";

        SplitResult result = ChapterSplitter.split(text, options(10000));

        assertThat(result.chapters()).hasSize(2);
        assertThat(result.chapters().get(0).title()).isEqualTo("第一章 起风");
    }

    @Test
    void fallsBackToLengthWhenNoHeadingFound() {
        String line = "这一段落用来验证按字数兜底切分的行为边界。\n";
        String text = line.repeat(60);

        SplitResult result = ChapterSplitter.split(text, options(500));

        assertThat(result.autoSplit()).isTrue();
        assertThat(result.chapters().size()).isGreaterThanOrEqualTo(2);
        assertThat(result.chapters().get(0).title()).isEqualTo("第 1 节");
    }

    @Test
    void splitsOversizedChapterByLines() {
        StringBuilder text = new StringBuilder("第一章 长章\n\n");
        for (int i = 0; i < 40; i++) {
            text.append("这是一段用于验证超长章节二次切分的内容。\n");
        }
        text.append("\n第二章 短章\n\n短内容。\n");

        SplitResult result = ChapterSplitter.split(text.toString(), options(400));

        assertThat(result.chapters().size()).isGreaterThanOrEqualTo(3);
        assertThat(result.chapters().get(0).title()).isEqualTo("第一章 长章");
        assertThat(result.chapters().get(1).title()).isEqualTo("第一章 长章（2）");
        assertThat(result.chapters().get(result.chapters().size() - 1).title()).isEqualTo("第二章 短章");
    }

    @Test
    void keepsLongPreambleAsPreface() {
        String preface = "这是一段足够长的前言内容，用来确认首个章节标题之前的内容会被保留成前言章节而不是被丢弃。";
        String text = preface + "\n\n第一章 开始\n\n正文。\n";

        SplitResult result = ChapterSplitter.split(text, options(10000));

        assertThat(result.chapters()).hasSize(2);
        assertThat(result.chapters().get(0).title()).isEqualTo("前言");
    }

    @Test
    void dropsTinyPreamble() {
        String text = "某某出版社\n\n第一章 开始\n\n正文。\n";

        SplitResult result = ChapterSplitter.split(text, options(10000));

        assertThat(result.chapters()).hasSize(1);
        assertThat(result.droppedPrefaceChars()).isEqualTo(5);
        assertThat(result.chapters().get(0).title()).isEqualTo("第一章 开始");
    }

    @Test
    void acceptsCustomHeadingPattern() {
        SplitOptions custom = SplitOptions.of(10000, "^\\[\\d+\\].*$");
        String text = "[1] 开篇\n\n内容一。\n\n[2] 收束\n\n内容二。\n";

        SplitResult result = ChapterSplitter.split(text, custom);

        assertThat(result.chapters()).hasSize(2);
        assertThat(result.chapters().get(1).title()).isEqualTo("[2] 收束");
    }
}
