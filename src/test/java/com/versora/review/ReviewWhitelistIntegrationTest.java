package com.versora.review;

import com.versora.book.BookService;
import com.versora.book.Chapter;
import com.versora.book.ChapterService;
import com.versora.book.dto.BookDto;
import com.versora.book.dto.BookSaveDto;
import com.versora.book.dto.ChapterDto;
import com.versora.book.dto.ChapterSaveDto;
import com.versora.common.BusinessException;
import com.versora.review.dto.ChapterIssueDto;
import com.versora.review.dto.ReviewWhitelistDto;
import com.versora.review.dto.WhitelistSaveDto;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 白名单走真实 H2：确认被否决的意见真的没落库，且书级/全局的作用范围没串。
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:whitelist-test;DB_CLOSE_DELAY=-1",
        "spring.sql.init.mode=always"
})
class ReviewWhitelistIntegrationTest {

    @Autowired
    private ChapterReviewService reviewService;
    @Autowired
    private ReviewWhitelistService whitelistService;
    @Autowired
    private BookService bookService;
    @Autowired
    private ChapterService chapterService;

    @Test
    void vetoedSuggestionNeverReachesDatabase() {
        Chapter chapter = newChapter("阿嬷讲，伊的颜斗真古锥。");
        ReviewWhitelistDto term = whitelistService.createBookTerm(chapter.getBookId(),
                new WhitelistSaveDto("颜斗", "DIALECT", "台湾闽南语，指容貌"));
        assertThat(term.global()).isFalse();

        int saved = reviewService.persist(chapter, chapter.getContent(),
                issueBlock("颜斗", "颜窦"));

        assertThat(saved).isZero();
        assertThat(reviewService.review(chapter.getId()).issues()).isEmpty();

        // 撤掉白名单后同一条意见应当正常入库，排除「本来就没定位到」的干扰
        whitelistService.delete(term.id());
        assertThat(reviewService.persist(chapter, chapter.getContent(), issueBlock("颜斗", "颜窦")))
                .isEqualTo(1);
        assertThat(reviewService.review(chapter.getId()).issues())
                .extracting(ChapterIssueDto::quote)
                .containsExactly("颜斗");
    }

    @Test
    void keepsIssuesThatDoNotTouchWhitelistedWords() {
        Chapter chapter = newChapter("殿中妙舞正函，笙歌细细，极尽柔和。");
        whitelistService.createBookTerm(chapter.getBookId(),
                new WhitelistSaveDto("颜斗", "DIALECT", null));

        int saved = reviewService.persist(chapter, chapter.getContent(),
                issueBlock("妙舞正函", "妙舞正酣"));

        assertThat(saved).isEqualTo(1);
        assertThat(reviewService.review(chapter.getId()).issues())
                .singleElement()
                .satisfies(issue -> assertThat(issue.suggestion()).isEqualTo("妙舞正酣"));
    }

    @Test
    void bookScopeDoesNotLeakToOtherBooks() {
        Chapter first = newChapter("伊的颜斗真古锥。");
        Chapter second = newChapter("伊的颜斗真古锥。");
        whitelistService.createBookTerm(first.getBookId(), new WhitelistSaveDto("颜斗", "DIALECT", null));

        assertThat(reviewService.persist(first, first.getContent(), issueBlock("颜斗", "颜窦"))).isZero();
        assertThat(reviewService.persist(second, second.getContent(), issueBlock("颜斗", "颜窦"))).isEqualTo(1);
    }

    @Test
    void globalTermAppliesToEveryBook() {
        Chapter first = newChapter("伊的颜斗真古锥。");
        Chapter second = newChapter("伊的颜斗真古锥。");
        ReviewWhitelistDto global = whitelistService.createGlobalTerm(
                new WhitelistSaveDto("颜斗", "DIALECT", null));
        assertThat(global.global()).isTrue();

        assertThat(reviewService.persist(first, first.getContent(), issueBlock("颜斗", "颜窦"))).isZero();
        assertThat(reviewService.persist(second, second.getContent(), issueBlock("颜斗", "颜窦"))).isZero();

        assertThat(whitelistService.listDtos(first.getBookId()))
                .extracting(ReviewWhitelistDto::term)
                .contains("颜斗");
    }

    @Test
    void rejectsSingleCharacterAndDuplicateTerms() {
        Chapter chapter = newChapter("折柳者然。");

        assertThatThrownBy(() -> whitelistService.createBookTerm(chapter.getBookId(),
                new WhitelistSaveDto("然", "ARCHAIC", null)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("至少两个字");

        whitelistService.createGlobalTerm(new WhitelistSaveDto("者然", "ARCHAIC", null));
        // 全局已有，书级重复登记也要拒
        assertThatThrownBy(() -> whitelistService.createBookTerm(chapter.getBookId(),
                new WhitelistSaveDto("者然", "ARCHAIC", null)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("已在全局白名单中");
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

    private Chapter newChapter(String content) {
        BookDto book = bookService.create(new BookSaveDto("白名单测试书", null, null, null));
        ChapterDto dto = chapterService.create(book.id(), new ChapterSaveDto("第一章", 1, content, null));
        return chapterService.requireChapter(dto.id());
    }
}
