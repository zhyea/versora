package com.versora.review;

import com.versora.book.BookService;
import com.versora.book.ChapterService;
import com.versora.book.dto.BookDto;
import com.versora.book.dto.BookSaveDto;
import com.versora.book.dto.ChapterDto;
import com.versora.book.dto.ChapterSaveDto;
import com.versora.book.Chapter;
import com.versora.common.BusinessException;
import com.versora.glossary.GlossaryService;
import com.versora.glossary.dto.GlossaryAliasSaveDto;
import com.versora.glossary.dto.GlossarySaveDto;
import com.versora.review.dto.ChapterApplyResultDto;
import com.versora.review.dto.ChapterIssueDto;
import com.versora.review.dto.ChapterReviewDto;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 走真实 H2 + MyBatis：建表、落库、采纳、撤销、正文变动保护一次跑通。
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:review-test;DB_CLOSE_DELAY=-1",
        "spring.sql.init.mode=always"
})
class ChapterReviewIntegrationTest {

    @Autowired
    private ChapterReviewService reviewService;
    @Autowired
    private BookService bookService;
    @Autowired
    private ChapterService chapterService;
    @Autowired
    private GlossaryService glossaryService;

    @Test
    void persistsAppliesAndUndoesIssues() {
        Chapter chapter = newChapter("他突然既使很累，也走进了屋里。");

        int saved = reviewService.persist(chapter, chapter.getContent(), """
                #ISSUE
                QUOTE: 既使
                SUGGESTION: 即使
                CATEGORY: TYPO
                SEVERITY: HIGH
                REASON: 常见错别字
                #END
                """);

        assertThat(saved).isEqualTo(1);
        ChapterReviewDto review = reviewService.review(chapter.getId());
        assertThat(review.openCount()).isEqualTo(1);
        assertThat(review.undoAvailable()).isFalse();

        ChapterIssueDto issue = review.issues().get(0);
        assertThat(issue.quote()).isEqualTo("既使");
        assertThat(issue.startOffset()).isEqualTo(3);

        ChapterApplyResultDto applied = reviewService.apply(issue.id());
        assertThat(applied.chapter().content()).isEqualTo("他突然即使很累，也走进了屋里。");
        assertThat(applied.review().openCount()).isZero();
        assertThat(applied.review().undoAvailable()).isTrue();

        ChapterApplyResultDto undone = reviewService.undo(chapter.getId());
        assertThat(undone.chapter().content()).isEqualTo("他突然既使很累，也走进了屋里。");
        assertThat(undone.review().openCount()).isEqualTo(1);
        assertThat(undone.review().undoAvailable()).isFalse();
    }

    @Test
    void skipsOverlappingAndAlreadyIgnoredQuotes() {
        Chapter chapter = newChapter("这段既使很累，也不该放弃。");

        int saved = reviewService.persist(chapter, chapter.getContent(), """
                #ISSUE
                QUOTE: 既使
                SUGGESTION: 即使
                CATEGORY: TYPO
                SEVERITY: HIGH
                REASON: 错别字
                #END
                #ISSUE
                QUOTE: 既使很累
                SUGGESTION: 即使很累
                CATEGORY: TYPO
                SEVERITY: HIGH
                REASON: 与上一条重叠
                #END
                """);
        assertThat(saved).isEqualTo(1);

        ChapterIssueDto issue = reviewService.review(chapter.getId()).issues().get(0);
        reviewService.changeStatus(issue.id(), "IGNORED");
        assertThat(reviewService.review(chapter.getId()).openCount()).isZero();

        int again = reviewService.persist(chapter, chapter.getContent(), """
                #ISSUE
                QUOTE: 既使
                SUGGESTION: 即使
                CATEGORY: TYPO
                SEVERITY: HIGH
                REASON: 再次校对
                #END
                """);
        assertThat(again).isZero();
    }

    @Test
    void refusesToApplyAfterContentChanged() {
        Chapter chapter = newChapter("他既使很累也来了。");
        reviewService.persist(chapter, chapter.getContent(), """
                #ISSUE
                QUOTE: 既使
                SUGGESTION: 即使
                CATEGORY: TYPO
                SEVERITY: HIGH
                REASON: 错别字
                #END
                """);
        ChapterIssueDto issue = reviewService.review(chapter.getId()).issues().get(0);

        chapterService.updateContent(chapter.getId(), "作者把整段重写了。");

        assertThatThrownBy(() -> reviewService.apply(issue.id()))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("找不到");
        assertThat(reviewService.review(chapter.getId()).issues().get(0).status()).isEqualTo("STALE");
    }

    @Test
    void locatesChunkQuotesInsideTheirOwnWindow() {
        String head = "他说要下雨。";
        // 填充足够长，确保第二块的窗口外扩后仍够不到第一处「他说」
        String filler = "无关内容。".repeat(80);
        String tail = "他说别出门。";
        Chapter chapter = newChapter(head + filler + tail);
        String content = chapter.getContent();
        int secondStart = head.length() + filler.length();

        List<ChapterChunker.Chunk> plan = List.of(
                new ChapterChunker.Chunk(0, 0, secondStart, content.substring(0, secondStart)),
                new ChapterChunker.Chunk(1, secondStart, content.length(), content.substring(secondStart)));

        Map<Integer, List<ProofreadPayloadParser.ParsedIssue>> collected = Map.of(
                0, ProofreadPayloadParser.parse(issueBlock("他说", "他道")),
                1, ProofreadPayloadParser.parse(issueBlock("他说", "他道")));

        int saved = reviewService.persist(chapter, content, plan, collected);

        assertThat(saved).isEqualTo(2);
        assertThat(reviewService.review(chapter.getId()).issues())
                .extracting(ChapterIssueDto::startOffset)
                .containsExactly(0, secondStart);
    }

    @Test
    void dropsQuotesPointingOutsideTheirChunkWindow() {
        String head = "他说要下雨。";
        String filler = "无关内容。".repeat(80);
        String tail = "他说别出门。";
        Chapter chapter = newChapter(head + filler + tail);
        String content = chapter.getContent();
        int secondStart = head.length() + filler.length();

        List<ChapterChunker.Chunk> plan = List.of(
                new ChapterChunker.Chunk(0, 0, secondStart, content.substring(0, secondStart)),
                new ChapterChunker.Chunk(1, secondStart, content.length(), content.substring(secondStart)));

        // 第二块却报了只出现在第一块的片段：跨窗口乱指不如不报
        Map<Integer, List<ProofreadPayloadParser.ParsedIssue>> collected = Map.of(
                1, ProofreadPayloadParser.parse(issueBlock("要下雨", "要下雪")));

        assertThat(reviewService.persist(chapter, content, plan, collected)).isZero();
        assertThat(reviewService.review(chapter.getId()).issues()).isEmpty();
    }

    @Test
    void exposesSingleCharFlagOnIssues() {
        Chapter chapter = newChapter("殿中妙舞正函，笙歌细细。");
        reviewService.persist(chapter, chapter.getContent(), issueBlock("妙舞正函", "妙舞正酣"));

        ChapterIssueDto issue = reviewService.review(chapter.getId()).issues().get(0);
        assertThat(issue.singleCharEdit()).isTrue();
        assertThat(issue.changeFrom()).isEqualTo("函");
        assertThat(issue.changeTo()).isEqualTo("酣");
    }

    @Test
    void doesNotFlagLongerRewrites() {
        Chapter chapter = newChapter("殿中妙舞正函，笙歌细细。");
        reviewService.persist(chapter, chapter.getContent(), issueBlock("妙舞正函", "殿中妙舞正酣连绵"));

        ChapterIssueDto issue = reviewService.review(chapter.getId()).issues().get(0);
        assertThat(issue.singleCharEdit()).isFalse();
        assertThat(issue.changeFrom()).isNull();
        assertThat(issue.changeTo()).isNull();
    }

    private static String issueBlock(String quote, String suggestion) {
        return """
                #ISSUE
                QUOTE: %s
                SUGGESTION: %s
                CATEGORY: TYPO
                SEVERITY: HIGH
                REASON: 测试
                #END
                """.formatted(quote, suggestion);
    }

    @Test
    void modelProofreadKeepsGlossaryIssues() {
        Chapter chapter = newChapter("张山既使很累，也来了。");
        glossaryService.create(chapter.getBookId(), new GlossarySaveDto("PERSON", "张三", null,
                List.of(new GlossaryAliasSaveDto("张山", "VARIANT"))));
        reviewService.checkGlossary(chapter.getId());

        String payload = """
                #ISSUE
                QUOTE: 既使
                SUGGESTION: 即使
                CATEGORY: TYPO
                SEVERITY: HIGH
                REASON: 错别字
                #END
                """;
        reviewService.persist(chapter, chapter.getContent(), payload);

        ChapterReviewDto after = reviewService.review(chapter.getId());
        assertThat(after.issues()).filteredOn(issue -> "GLOSSARY".equals(issue.source()))
                .singleElement()
                .satisfies(issue -> assertThat(issue.quote()).isEqualTo("张山"));
        assertThat(after.issues()).filteredOn(issue -> "AI".equals(issue.source()))
                .singleElement()
                .satisfies(issue -> assertThat(issue.quote()).isEqualTo("既使"));

        // 再跑一轮模型校对：AI 意见被重算，词典意见不受影响
        reviewService.persist(chapter, chapter.getContent(), payload);
        assertThat(reviewService.review(chapter.getId()).issues())
                .filteredOn(issue -> "GLOSSARY".equals(issue.source()))
                .hasSize(1);
    }

    @Test
    void appliesEditedSuggestionInsteadOfModelText() {
        Chapter chapter = newChapter("他突然既使很累，也走进了屋里。");
        reviewService.persist(chapter, chapter.getContent(), """
                #ISSUE
                QUOTE: 既使
                SUGGESTION: 即使
                CATEGORY: TYPO
                SEVERITY: HIGH
                REASON: 常见错别字
                #END
                """);
        ChapterIssueDto issue = reviewService.review(chapter.getId()).issues().get(0);

        // 逐条编辑：人在浮层里把建议改成自己的写法，采纳必须按人改的来，不能回退成模型原文
        ChapterApplyResultDto applied = reviewService.apply(issue.id(), "虽然");
        assertThat(applied.chapter().content()).isEqualTo("他突然虽然很累，也走进了屋里。");
    }

    @Test
    void blankOverrideFallsBackToModelSuggestion() {
        Chapter chapter = newChapter("他突然既使很累，也走进了屋里。");
        reviewService.persist(chapter, chapter.getContent(), """
                #ISSUE
                QUOTE: 既使
                SUGGESTION: 即使
                CATEGORY: TYPO
                SEVERITY: HIGH
                REASON: 常见错别字
                #END
                """);
        ChapterIssueDto issue = reviewService.review(chapter.getId()).issues().get(0);

        ChapterApplyResultDto applied = reviewService.apply(issue.id(), "   ");
        assertThat(applied.chapter().content()).isEqualTo("他突然即使很累，也走进了屋里。");
    }

    private Chapter newChapter(String content) {
        BookDto book = bookService.create(new BookSaveDto("校对测试书", null, null, null));
        ChapterDto dto = chapterService.create(book.id(),
                new ChapterSaveDto("第一章", 1, content, null));
        return chapterService.requireChapter(dto.id());
    }
}
