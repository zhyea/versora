package com.versora.review;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ProofreadPayloadParserTest {

    @Test
    void parsesStandardBlocks() {
        String raw = """
                #ISSUE
                QUOTE: 他走了进来
                SUGGESTION: 他走进来
                CATEGORY: GRAMMAR
                SEVERITY: LOW
                REASON: “了”字多余
                #END
                #ISSUE
                QUOTE: 既使
                SUGGESTION: 即使
                CATEGORY: TYPO
                SEVERITY: HIGH
                REASON: 常见错别字
                #END
                """;

        List<ProofreadPayloadParser.ParsedIssue> issues = ProofreadPayloadParser.parse(raw);

        assertThat(issues).hasSize(2);
        assertThat(issues.get(0).quote()).isEqualTo("他走了进来");
        assertThat(issues.get(0).suggestion()).isEqualTo("他走进来");
        assertThat(issues.get(0).category()).isEqualTo(IssueCategory.GRAMMAR);
        assertThat(issues.get(0).severity()).isEqualTo(IssueSeverity.LOW);
        assertThat(issues.get(1).category()).isEqualTo(IssueCategory.TYPO);
    }

    @Test
    void acceptsMarkdownFencesBulletsAndChineseKeys() {
        String raw = """
                ```text
                #ISSUE
                - QUOTE: "天气很好"
                - SUGGESTION: "天气很好。"
                - 类别：标点
                - 严重程度：中
                - 原因：句末缺句号
                ```
                """;

        List<ProofreadPayloadParser.ParsedIssue> issues = ProofreadPayloadParser.parse(raw);

        assertThat(issues).hasSize(1);
        assertThat(issues.get(0).quote()).isEqualTo("天气很好");
        assertThat(issues.get(0).suggestion()).isEqualTo("天气很好。");
        assertThat(issues.get(0).category()).isEqualTo(IssueCategory.PUNCT);
        assertThat(issues.get(0).severity()).isEqualTo(IssueSeverity.MEDIUM);
    }

    @Test
    void keepsChineseDialogueQuotesInValues() {
        String raw = """
                #ISSUE
                QUOTE: “走。”
                SUGGESTION: “走吧。”
                REASON: 语气更自然
                #END
                """;

        List<ProofreadPayloadParser.ParsedIssue> issues = ProofreadPayloadParser.parse(raw);

        assertThat(issues).hasSize(1);
        assertThat(issues.get(0).quote()).isEqualTo("“走。”");
        assertThat(issues.get(0).suggestion()).isEqualTo("“走吧。”");
    }

    @Test
    void skipsIncompleteOrNoopBlocks() {
        String raw = """
                #ISSUE
                QUOTE: 没有问题
                #END
                #ISSUE
                QUOTE: 重复
                SUGGESTION: 重复
                #END
                #ISSUE
                QUOTE: 真的错
                SUGGESTION: 确实错
                REASON: 语气更准确
                #END
                """;

        List<ProofreadPayloadParser.ParsedIssue> issues = ProofreadPayloadParser.parse(raw);

        assertThat(issues).hasSize(1);
        assertThat(issues.get(0).quote()).isEqualTo("真的错");
    }

    @Test
    void returnsEmptyForNoIssuesSentinelOrChatter() {
        assertThat(ProofreadPayloadParser.parse("NO_ISSUES")).isEmpty();
        assertThat(ProofreadPayloadParser.parse("好的，我没有发现问题。")).isEmpty();
        assertThat(ProofreadPayloadParser.parse("")).isEmpty();
        assertThat(ProofreadPayloadParser.parse(null)).isEmpty();
    }

    @Test
    void keepsColonsInsideValues() {
        String raw = """
                #ISSUE
                QUOTE: 时间是12:30
                SUGGESTION: 时间是 12:30
                REASON: 数字与中文之间应留空格：排版规范
                #END
                """;

        List<ProofreadPayloadParser.ParsedIssue> issues = ProofreadPayloadParser.parse(raw);

        assertThat(issues).hasSize(1);
        assertThat(issues.get(0).quote()).isEqualTo("时间是12:30");
        assertThat(issues.get(0).reason()).contains("排版规范");
    }
}
