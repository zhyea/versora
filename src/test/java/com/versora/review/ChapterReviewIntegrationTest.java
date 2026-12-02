package com.versora.review;

import com.versora.book.BookService;
import com.versora.book.ChapterService;
import com.versora.book.dto.BookDto;
import com.versora.book.dto.BookSaveDto;
import com.versora.book.dto.ChapterDto;
import com.versora.book.dto.ChapterSaveDto;
import com.versora.book.Chapter;
import com.versora.common.BusinessException;
import com.versora.review.dto.ChapterApplyResultDto;
import com.versora.review.dto.ChapterIssueDto;
import com.versora.review.dto.ChapterReviewDto;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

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

    private Chapter newChapter(String content) {
        BookDto book = bookService.create(new BookSaveDto("校对测试书", null, null, null));
        ChapterDto dto = chapterService.create(book.id(),
                new ChapterSaveDto("第一章", 1, content, null));
        return chapterService.requireChapter(dto.id());
    }
}
