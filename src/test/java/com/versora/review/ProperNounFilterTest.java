package com.versora.review;

import com.versora.glossary.GlossaryKind;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 专名候选清洗的纯逻辑测试。模型的输出形态很不稳定（编号、书名号、粘连虚词都见过），
 * 这层必须自己扛住，不能指望提示词。
 */
class ProperNounFilterTest {

    private static final String CONTENT = """
            世祖即位，尊发思巴为国师，赐玉印。
            昔拉萨送宾客，多至此叙别，尤丁安之霸桥折柳者然。
            这本《临江镇志》是他爷爷留下的。
            """;

    @Test
    void keepsRealProperNounsInModelOrder() {
        List<String> cleaned = ProperNounFilter.clean(
                List.of("世祖", "发思巴", "拉萨", "丁安"), CONTENT, List.of());

        assertThat(cleaned).containsExactly("世祖", "发思巴", "拉萨", "丁安");
    }

    @Test
    void stripsNumberingBracketsAndTrailingPunctuation() {
        List<String> cleaned = ProperNounFilter.clean(
                List.of("1. 发思巴", "- 拉萨", "• 丁安", "《临江镇志》", "「霸桥」，"), CONTENT, List.of());

        assertThat(cleaned).containsExactly("发思巴", "拉萨", "丁安", "临江镇志", "霸桥");
    }

    @Test
    void trimsLeadingFunctionWordsGluedOnByTheModel() {
        // 实测模型会把「昔拉萨」整段吐出来；「尤」不剪——它是姓氏（尤三姐）
        List<String> cleaned = ProperNounFilter.clean(List.of("昔拉萨", "其丁安"), CONTENT, List.of());

        assertThat(cleaned).containsExactly("拉萨", "丁安");
    }

    @Test
    void dropsTermsThatDoNotAppearInContent() {
        // 模型臆造的、或者它自作主张改成正确写法（八思巴）的，都不该出现在候选里
        List<String> cleaned = ProperNounFilter.clean(
                List.of("八思巴", "长安", "发思巴"), CONTENT, List.of());

        assertThat(cleaned).containsExactly("发思巴");
    }

    @Test
    void dropsKnownWordsAndPlaceholders() {
        List<String> cleaned = ProperNounFilter.clean(
                List.of("发思巴", "拉萨", "NONE", "无"), CONTENT, List.of("拉萨"));

        assertThat(cleaned).containsExactly("发思巴");
    }

    @Test
    void dropsNonChineseAndOutOfRangeTerms() {
        List<String> cleaned = ProperNounFilter.clean(
                List.of("abc", "A1", "发", "一二三四五六七八九", "发思巴"), CONTENT, List.of());

        assertThat(cleaned).containsExactly("发思巴");
    }

    @Test
    void keepsFirstOccurrenceWhenModelRepeats() {
        List<String> cleaned = ProperNounFilter.clean(
                List.of("发思巴", "拉萨", "发思巴"), CONTENT, List.of());

        assertThat(cleaned).containsExactly("发思巴", "拉萨");
    }

    @Test
    void readsKindFromPipeDelimitedLines() {
        List<ProperNounFilter.Candidate> candidates = ProperNounFilter.cleanCandidates(
                List.of("发思巴|PERSON", "拉萨｜PLACE", "1. 临江镇志|TERM", "霸桥"), CONTENT, List.of());

        assertThat(candidates).extracting(ProperNounFilter.Candidate::term)
                .containsExactly("发思巴", "拉萨", "临江镇志", "霸桥");
        // 没写类型的那行归「其他」，不猜
        assertThat(candidates).extracting(ProperNounFilter.Candidate::kind)
                .containsExactly(GlossaryKind.PERSON, GlossaryKind.PLACE, GlossaryKind.TERM, GlossaryKind.OTHER);
    }

    @Test
    void acceptsChineseKindLabels() {
        List<ProperNounFilter.Candidate> candidates = ProperNounFilter.cleanCandidates(
                List.of("发思巴|（人物）", "拉萨|地名", "临江镇志|【术语】"), CONTENT, List.of());

        assertThat(candidates).extracting(ProperNounFilter.Candidate::kind)
                .containsExactly(GlossaryKind.PERSON, GlossaryKind.PLACE, GlossaryKind.TERM);
    }

    @Test
    void prefersSpecificKindOverOtherForRepeatedTerm() {
        List<ProperNounFilter.Candidate> otherFirst = ProperNounFilter.cleanCandidates(
                List.of("发思巴|OTHER", "发思巴|PERSON"), CONTENT, List.of());
        assertThat(otherFirst).containsExactly(
                new ProperNounFilter.Candidate("发思巴", GlossaryKind.PERSON));

        // 反过来不能让 OTHER 把已识别的类型冲掉
        List<ProperNounFilter.Candidate> otherLast = ProperNounFilter.cleanCandidates(
                List.of("发思巴|PERSON", "发思巴|OTHER"), CONTENT, List.of());
        assertThat(otherLast).containsExactly(
                new ProperNounFilter.Candidate("发思巴", GlossaryKind.PERSON));
    }

    @Test
    void excludesKnownWordsEvenWhenRegisteredWithPunctuation() {
        // 词典里存的是《临江镇志》，候选是干净的临江镇志，归一化后必须对得上
        List<ProperNounFilter.Candidate> items = ProperNounFilter.cleanCandidates(
                List.of("临江镇志|OTHER"), CONTENT, List.of("《临江镇志》"));

        assertThat(items).isEmpty();
    }

    @Test
    void readsKindFromTrailingBracketsWithoutPipe() {
        // 模型偶尔不写竖线，改用行尾括号
        ProperNounFilter.Scan scan = ProperNounFilter.scan(
                List.of("发思巴（人物）"), CONTENT, List.of());

        assertThat(scan.items()).containsExactly(
                new ProperNounFilter.Candidate("发思巴", GlossaryKind.PERSON));
    }

    @Test
    void skipsTermsThatOnlyDifferFromKnownByShortAffix() {
        String content = "八思巴大师入朝，帝赐玉印。";

        ProperNounFilter.Scan scan = ProperNounFilter.scan(
                List.of("八思巴大师|PERSON"), content, List.of("八思巴"));

        assertThat(scan.items()).isEmpty();
        assertThat(scan.skipped()).containsExactly(
                new ProperNounFilter.Skipped("八思巴大师", GlossaryKind.PERSON, "八思巴"));
    }

    @Test
    void keepsTermsThatMerelyContainKnownWordInTheMiddle() {
        // 「江镇」只是中间一段，不是首尾缀，不能当成重复吞掉
        ProperNounFilter.Scan scan = ProperNounFilter.scan(
                List.of("临江镇志|OTHER"), CONTENT, List.of("江镇"));

        assertThat(scan.items()).extracting(ProperNounFilter.Candidate::term)
                .containsExactly("临江镇志");
        assertThat(scan.skipped()).isEmpty();
    }

    @Test
    void countsOccurrencesAndBuildsSnippet() {
        String content = "发思巴入朝。其后发思巴受封。";

        assertThat(ProperNounFilter.count(content, "发思巴")).isEqualTo(2);
        assertThat(ProperNounFilter.count(content, "拉萨")).isZero();
        // 开头处不加前置省略号
        assertThat(ProperNounFilter.snippet(content, "发思巴", 3)).doesNotStartWith("…");
        // 中间处两侧都加，便于定位
        String middle = "一二三四五六七八九十发思巴十二三四五六七八九十";
        String snippet = ProperNounFilter.snippet(middle, "发思巴", 2);
        assertThat(snippet).startsWith("…").endsWith("…").contains("发思巴");
    }
}
