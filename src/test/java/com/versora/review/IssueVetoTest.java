package com.versora.review;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 否决闸的纯逻辑测试：不碰 Spring、不碰模型，只验「哪条该杀、哪条不该杀」。
 */
class IssueVetoTest {

    private static ReviewWhitelistTerm term(String text, WhitelistKind kind) {
        ReviewWhitelistTerm item = new ReviewWhitelistTerm();
        item.setTerm(text);
        item.setKind(kind);
        return item;
    }

    @Test
    void vetoesDialectWordBeingRewritten() {
        // 颜斗是台湾闽南语用法，模型容易当错别字改掉
        IssueVeto.Decision decision = IssueVeto.check("伊的颜斗真古锥", "伊的颜窦真古锥",
                List.of(term("颜斗", WhitelistKind.DIALECT)));

        assertThat(decision.vetoed()).isTrue();
        assertThat(decision.term()).isEqualTo("颜斗");
        assertThat(decision.kindLabel()).isEqualTo("方言");
    }

    @Test
    void vetoesDeletionInsideArchaicPhrase() {
        IssueVeto.Decision decision = IssueVeto.check("折柳者然。", "折柳者。",
                List.of(term("者然", WhitelistKind.ARCHAIC)));

        assertThat(decision.vetoed()).isTrue();
        assertThat(decision.term()).isEqualTo("者然");
    }

    @Test
    void keepsRealTypoElsewhereInSameQuote() {
        // 同一句里出现过白名单词，但被改的是别处，必须放行
        IssueVeto.Decision decision = IssueVeto.check("他颜斗一笑，既使很累", "他颜斗一笑，即使很累",
                List.of(term("颜斗", WhitelistKind.DIALECT)));

        assertThat(decision.vetoed()).isFalse();
    }

    @Test
    void ignoresSingleCharacterTerm() {
        // 单字白名单会把所有「然」字的修改一并挡掉，登记时就该被拒；这里兜第二道
        IssueVeto.Decision decision = IssueVeto.check("折柳者然。", "折柳者。",
                List.of(term("然", WhitelistKind.ARCHAIC)));

        assertThat(decision.vetoed()).isFalse();
    }

    @Test
    void passesWhenWhitelistEmpty() {
        assertThat(IssueVeto.check("殿中妙舞正函", "殿中妙舞正酣", List.of()).vetoed()).isFalse();
        assertThat(IssueVeto.check("殿中妙舞正函", "殿中妙舞正酣", null).vetoed()).isFalse();
    }

    @Test
    void allowsPunctuationInsertedAfterWhitelistedWord() {
        // 纯插入且落点在词外：属于标点问题，不该被白名单吞掉
        IssueVeto.Decision decision = IssueVeto.check("他说颜斗", "他说颜斗，",
                List.of(term("颜斗", WhitelistKind.DIALECT)));

        assertThat(decision.vetoed()).isFalse();
    }

    @Test
    void vetoesCharacterInsertedInsideWhitelistedWord() {
        IssueVeto.Decision decision = IssueVeto.check("颜斗", "颜笑斗",
                List.of(term("颜斗", WhitelistKind.DIALECT)));

        assertThat(decision.vetoed()).isTrue();
    }

    @Test
    void treatsWhitespaceOnlyDifferenceAsNoChange() {
        assertThat(IssueVeto.check("颜 斗", "颜斗", List.of(term("颜斗", WhitelistKind.DIALECT)))
                .vetoed()).isFalse();
    }

    @Test
    void computesChangedSpanForSubstitutionAndInsertion() {
        assertThat(IssueVeto.changedSpan("妙舞正函", "妙舞正酣")).containsExactly(3, 4);
        assertThat(IssueVeto.changedSpan("折柳者然。", "折柳者。")).containsExactly(3, 4);
        assertThat(IssueVeto.changedSpan("颜斗", "颜斗。")).containsExactly(2, 2);
    }

    @Test
    void flagsSingleCharSubstitution() {
        IssueVeto.SingleCharEdit edit = IssueVeto.singleCharEdit("妙舞正函", "妙舞正酣");

        assertThat(edit.single()).isTrue();
        assertThat(edit.from()).isEqualTo("函");
        assertThat(edit.to()).isEqualTo("酣");
    }

    @Test
    void doesNotFlagInsertionDeletionOrMultiCharChanges() {
        // 多改一个字以上：通读能发现，不打扰
        assertThat(IssueVeto.singleCharEdit("妙舞正函", "妙舞正中天").single()).isFalse();
        // 等长但改了两个位置
        assertThat(IssueVeto.singleCharEdit("担搁了", "耽搁啦").single()).isFalse();
        // 纯插入
        assertThat(IssueVeto.singleCharEdit("颜斗", "颜斗，").single()).isFalse();
        // 完全相同
        assertThat(IssueVeto.singleCharEdit("颜斗", "颜斗").single()).isFalse();
        // null 兜底
        assertThat(IssueVeto.singleCharEdit(null, "颜斗").single()).isFalse();
    }

    @Test
    void ignoresWhitespaceWhenFlaggingSingleChar() {
        IssueVeto.SingleCharEdit edit = IssueVeto.singleCharEdit("妙舞正 函", "妙舞正酣");
        assertThat(edit.single()).isTrue();
        assertThat(edit.to()).isEqualTo("酣");
    }
}
