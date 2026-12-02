package com.versora.glossary;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class GlossaryScannerTest {

    @Test
    void reportsEveryOccurrenceWithUtf16Offsets() {
        GlossaryEntry entry = entry(1L, "张三", GlossaryKind.PERSON);
        alias(entry, "张山", AliasHandling.VARIANT);

        String content = "张山来了。张山又走了。";
        List<GlossaryScanner.Hit> hits = GlossaryScanner.scan(content, List.of(entry));

        assertThat(hits).hasSize(2);
        assertThat(hits.get(0).start()).isZero();
        assertThat(hits.get(0).end()).isEqualTo(2);
        assertThat(hits.get(1).start()).isEqualTo(5);
        assertThat(content.substring(hits.get(1).start(), hits.get(1).end())).isEqualTo("张山");
        assertThat(hits.get(0).canonical()).isEqualTo("张三");
        assertThat(hits.get(0).kind()).isEqualTo(GlossaryKind.PERSON);
        assertThat(hits.get(0).handling()).isEqualTo(AliasHandling.VARIANT);
    }

    @Test
    void masksCanonicalNamesSoShorterAliasDoesNotFireInsideThem() {
        GlossaryEntry full = entry(1L, "李明轩", GlossaryKind.PERSON);
        GlossaryEntry shortName = entry(2L, "李明", GlossaryKind.PERSON);
        alias(shortName, "李鸣", AliasHandling.VARIANT);

        String content = "李明轩来了，李明走了，李鸣也走了。";
        List<GlossaryScanner.Hit> hits = GlossaryScanner.scan(content, List.of(full, shortName));

        assertThat(hits).singleElement().satisfies(hit -> {
            assertThat(hit.text()).isEqualTo("李鸣");
            assertThat(content.substring(hit.start(), hit.end())).isEqualTo("李鸣");
        });
    }

    @Test
    void longestAliasWinsWhenAliasesOverlap() {
        GlossaryEntry entry = entry(1L, "阿列克谢", GlossaryKind.PERSON);
        alias(entry, "阿廖沙", AliasHandling.VARIANT);
        alias(entry, "阿廖", AliasHandling.VARIANT);

        List<GlossaryScanner.Hit> hits = GlossaryScanner.scan("阿廖沙走进来。", List.of(entry));

        assertThat(hits).singleElement()
                .satisfies(hit -> assertThat(hit.text()).isEqualTo("阿廖沙"));
    }

    @Test
    void nicknameIsReturnedWithItsHandling() {
        GlossaryEntry entry = entry(1L, "张三", GlossaryKind.PERSON);
        alias(entry, "三哥", AliasHandling.NICKNAME);

        List<GlossaryScanner.Hit> hits = GlossaryScanner.scan("三哥来了。", List.of(entry));

        assertThat(hits).singleElement().satisfies(hit -> {
            assertThat(hit.text()).isEqualTo("三哥");
            assertThat(hit.handling()).isEqualTo(AliasHandling.NICKNAME);
        });
    }

    @Test
    void singleCharVariantIsIgnoredWhileNicknameIsKept() {
        GlossaryEntry entry = entry(1L, "王明", GlossaryKind.PERSON);
        alias(entry, "明", AliasHandling.VARIANT);
        alias(entry, "小王", AliasHandling.NICKNAME);

        List<GlossaryScanner.Hit> hits = GlossaryScanner.scan("明和小王", List.of(entry));

        assertThat(hits).singleElement()
                .satisfies(hit -> assertThat(hit.text()).isEqualTo("小王"));
    }

    @Test
    void countsUtf16UnitsSoOffsetsMatchJavascriptSlice() {
        GlossaryEntry entry = entry(1L, "张三", GlossaryKind.PERSON);
        alias(entry, "张山", AliasHandling.VARIANT);

        String content = "🎉张山来了";
        List<GlossaryScanner.Hit> hits = GlossaryScanner.scan(content, List.of(entry));

        assertThat(hits).singleElement().satisfies(hit -> {
            assertThat(hit.start()).isEqualTo(2);
            assertThat(content.substring(hit.start(), hit.end())).isEqualTo("张山");
        });
    }

    @Test
    void ignoresBlankInputsAndBlankTerms() {
        GlossaryEntry entry = entry(1L, " ", GlossaryKind.PERSON);
        alias(entry, "张三", AliasHandling.VARIANT);
        GlossaryEntry normal = entry(2L, "李四", GlossaryKind.PERSON);
        alias(normal, "  ", AliasHandling.VARIANT);

        assertThat(GlossaryScanner.scan(null, List.of(normal))).isEmpty();
        assertThat(GlossaryScanner.scan("", List.of(normal))).isEmpty();
        assertThat(GlossaryScanner.scan("张三李四", null)).isEmpty();
        assertThat(GlossaryScanner.scan("张三李四", List.of())).isEmpty();
        assertThat(GlossaryScanner.scan("张三李四", List.of(entry, normal))).isEmpty();
    }

    private static GlossaryEntry entry(Long id, String canonical, GlossaryKind kind) {
        GlossaryEntry entry = new GlossaryEntry();
        entry.setId(id);
        entry.setBookId(1L);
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
