package com.versora.glossary;

import com.versora.book.BookService;
import com.versora.book.ChapterService;
import com.versora.book.dto.BookDto;
import com.versora.book.dto.BookSaveDto;
import com.versora.book.dto.ChapterDto;
import com.versora.book.dto.ChapterSaveDto;
import com.versora.common.BusinessException;
import com.versora.glossary.dto.GlossaryAliasSaveDto;
import com.versora.glossary.dto.GlossaryEntryDto;
import com.versora.glossary.dto.GlossarySaveDto;
import com.versora.review.ChapterReviewService;
import com.versora.review.GlossaryCheckService;
import com.versora.review.dto.ChapterIssueDto;
import com.versora.review.dto.ChapterReviewDto;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 真实 H2：词典写入 → 扫描出意见 → 忽略后重扫不复活 → 校验拦截冲突数据。
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:glossary-check-test;DB_CLOSE_DELAY=-1",
        "spring.sql.init.mode=always"
})
class GlossaryIntegrationTest {

    @Autowired
    private BookService bookService;
    @Autowired
    private ChapterService chapterService;
    @Autowired
    private GlossaryService glossaryService;
    @Autowired
    private ChapterReviewService reviewService;
    @Autowired
    private GlossaryCheckService glossaryCheckService;

    @Test
    void scansVariantsButNotNicknames() {
        BookDto book = newBook("词典扫描测试");
        ChapterDto chapter = newChapter(book, "张山说：三哥来了。张山走了。");
        glossaryService.create(book.id(), new GlossarySaveDto("PERSON", "张三", null, List.of(
                new GlossaryAliasSaveDto("张山", "VARIANT"),
                new GlossaryAliasSaveDto("三哥", "NICKNAME"))));

        ChapterReviewDto review = reviewService.checkGlossary(chapter.id());

        assertThat(review.openCount()).isEqualTo(2);
        assertThat(review.issues()).allSatisfy(issue -> {
            assertThat(issue.category()).isEqualTo("TERM");
            assertThat(issue.categoryLabel()).isEqualTo("术语");
            assertThat(issue.source()).isEqualTo("GLOSSARY");
            assertThat(issue.suggestion()).isEqualTo("张三");
            assertThat(issue.reason()).contains("张三").contains("人物");
        });
        assertThat(review.issues()).extracting(ChapterIssueDto::startOffset).containsExactly(0, 9);
        assertThat(review.issues()).extracting(ChapterIssueDto::quote).containsOnly("张山");
    }

    @Test
    void rescanKeepsIgnoredOccurrenceSettled() {
        BookDto book = newBook("词典重扫测试");
        ChapterDto chapter = newChapter(book, "张山来了。张山又走了。");
        glossaryService.create(book.id(), new GlossarySaveDto("PERSON", "张三", null,
                List.of(new GlossaryAliasSaveDto("张山", "VARIANT"))));

        ChapterReviewDto first = reviewService.checkGlossary(chapter.id());
        assertThat(first.openCount()).isEqualTo(2);
        reviewService.changeStatus(first.issues().get(0).id(), "IGNORED");

        ChapterReviewDto again = reviewService.checkGlossary(chapter.id());

        assertThat(again.openCount()).isEqualTo(1);
        assertThat(again.issues()).filteredOn(issue -> "IGNORED".equals(issue.status())).hasSize(1);
    }

    @Test
    void rejectsConflictingGlossaryData() {
        BookDto book = newBook("词典校验测试");
        glossaryService.create(book.id(), new GlossarySaveDto("PERSON", "张三", null,
                List.of(new GlossaryAliasSaveDto("张山", "VARIANT"))));

        // 别名撞上别人的标准名
        assertThatThrownBy(() -> glossaryService.create(book.id(), new GlossarySaveDto("PERSON", "李四", null,
                List.of(new GlossaryAliasSaveDto("张三", "VARIANT")))))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("标准名");

        // 别名已被别的词条占用
        glossaryService.create(book.id(), new GlossarySaveDto("PERSON", "王五", null,
                List.of(new GlossaryAliasSaveDto("老王", "VARIANT"))));
        assertThatThrownBy(() -> glossaryService.create(book.id(), new GlossarySaveDto("PERSON", "赵六", null,
                List.of(new GlossaryAliasSaveDto("老王", "VARIANT")))))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("别名");

        // 单字错写会大面积误伤，直接拒绝
        assertThatThrownBy(() -> glossaryService.create(book.id(), new GlossarySaveDto("PERSON", "钱七", null,
                List.of(new GlossaryAliasSaveDto("明", "VARIANT")))))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("至少两个字");

        // 单字合法称呼是允许的
        GlossaryEntryDto allowed = glossaryService.create(book.id(), new GlossarySaveDto("PERSON", "孙八", null,
                List.of(new GlossaryAliasSaveDto("明", "NICKNAME"))));
        assertThat(allowed.aliases()).singleElement()
                .satisfies(alias -> assertThat(alias.handling()).isEqualTo("NICKNAME"));
    }

    @Test
    void emptyGlossaryScanReturnsNothingInsteadOfThrowing() {
        BookDto book = newBook("空词典扫描测试");
        ChapterDto chapter = newChapter(book, "张山来了。");

        // 校对流程里词典扫描是附带项：没建词典就跳过去，不能把整次校对带崩
        assertThat(glossaryCheckService.scan(chapter.id(), book.id(), "张山来了。")).isZero();
        ChapterReviewDto review = reviewService.checkGlossary(chapter.id());
        assertThat(review.issues()).isEmpty();
        assertThat(review.openCount()).isZero();
    }

    @Test
    void scanOnlyRebuildsGlossaryIssues() {
        BookDto book = newBook("词典隔离测试");
        ChapterDto chapter = newChapter(book, "张山来了。");
        glossaryService.create(book.id(), new GlossarySaveDto("PERSON", "张三", null,
                List.of(new GlossaryAliasSaveDto("张山", "VARIANT"))));

        int first = glossaryCheckService.scan(chapter.id(), book.id(), "张山来了。");
        int second = glossaryCheckService.scan(chapter.id(), book.id(), "张山来了。");

        // 重扫要幂等：不该越扫越多
        assertThat(first).isEqualTo(1);
        assertThat(second).isEqualTo(1);
        assertThat(reviewService.review(chapter.id()).issues()).hasSize(1);
    }

    private BookDto newBook(String title) {
        return bookService.create(new BookSaveDto(title, null, null, null));
    }

    private ChapterDto newChapter(BookDto book, String content) {
        return chapterService.create(book.id(), new ChapterSaveDto("第一章", 1, content, null));
    }
}
