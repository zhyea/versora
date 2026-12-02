package com.versora.glossary;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class GlossaryPromptBuilderTest {

    @Test
    void rendersLabelsAndMentionsEntriesFirst() {
        GlossaryEntry zhang = entry(1L, "张三", GlossaryKind.PERSON);
        alias(zhang, "张山", AliasHandling.VARIANT);
        alias(zhang, "三哥", AliasHandling.NICKNAME);
        GlossaryEntry li = entry(2L, "李四", GlossaryKind.PERSON);

        String block = GlossaryPromptBuilder.build(List.of(zhang, li), "张山来了。");

        assertThat(block).contains("【本书术语表】");
        assertThat(block).contains("- 张三（人物；错写：张山；合法称呼：三哥）");
        assertThat(block).contains("- 李四（人物）");
        assertThat(block.indexOf("张三")).isLessThan(block.indexOf("李四"));
    }

    @Test
    void omitsEntriesBeyondBudget() {
        GlossaryEntry first = entry(1L, "张三", GlossaryKind.PERSON);
        GlossaryEntry second = entry(2L, "李四", GlossaryKind.PERSON);

        String block = GlossaryPromptBuilder.build(List.of(first, second), null, 10);

        assertThat(block).contains("张三");
        assertThat(block).doesNotContain("李四");
        assertThat(block).contains("其余 1 条已省略");
    }

    @Test
    void returnsEmptyWhenNothingToRender() {
        assertThat(GlossaryPromptBuilder.build(List.of(), "正文")).isEmpty();
        assertThat(GlossaryPromptBuilder.build(null, "正文")).isEmpty();
        assertThat(GlossaryPromptBuilder.build(List.of(entry(1L, " ", GlossaryKind.PERSON)), "正文")).isEmpty();
    }

    private static GlossaryEntry entry(Long id, String canonical, GlossaryKind kind) {
        GlossaryEntry entry = new GlossaryEntry();
        entry.setId(id);
        entry.setCanonical(canonical);
        entry.setKind(kind);
        entry.setAliases(new ArrayList<>());
        return entry;
    }

    private static void alias(GlossaryEntry entry, String text, AliasHandling handling) {
        GlossaryAlias alias = new GlossaryAlias();
        alias.setEntryId(entry.getId());
        alias.setAlias(text);
        alias.setHandling(handling);
        entry.getAliases().add(alias);
    }
}
