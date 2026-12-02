package com.versora.review;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ChapterIssueLocatorTest {

    @Test
    void findsExactQuote() {
        String content = "他走进屋，屋里的灯还亮着。";
        ChapterIssueLocator.Location location = ChapterIssueLocator.locate(content, "屋里的灯");

        assertThat(location.found()).isTrue();
        assertThat(location.start()).isEqualTo(5);
        assertThat(location.slice(content)).isEqualTo("屋里的灯");
    }

    @Test
    void toleratesWhitespaceDifferences() {
        String content = "第一段。\n第二段 里 有 空格。";
        ChapterIssueLocator.Location location = ChapterIssueLocator.locate(content, "第二段里有空格");

        assertThat(location.found()).isTrue();
        assertThat(location.slice(content)).isEqualTo("第二段 里 有 空格");
    }

    @Test
    void toleratesQuoteAndDashVariants() {
        String content = "他说：“这不对——真的不对。”";
        ChapterIssueLocator.Location location = ChapterIssueLocator.locate(content, "\"这不对-真的不对。\"");

        assertThat(location.found()).isTrue();
        assertThat(location.slice(content)).isEqualTo("“这不对——真的不对。”");
    }

    @Test
    void reportsMissingWhenQuoteDoesNotExist() {
        assertThat(ChapterIssueLocator.locate("正文内容", "不存在的片段").found()).isFalse();
        assertThat(ChapterIssueLocator.locate("", "片段").found()).isFalse();
        assertThat(ChapterIssueLocator.locate("正文", "").found()).isFalse();
    }

    @Test
    void endOffsetMatchesJavaAndJsSlicing() {
        String content = "甲乙丙丁";
        ChapterIssueLocator.Location location = ChapterIssueLocator.locate(content, "乙丙");

        assertThat(location.start()).isEqualTo(1);
        assertThat(location.end()).isEqualTo(3);
        assertThat(content.substring(location.start(), location.end())).isEqualTo("乙丙");
    }
}
