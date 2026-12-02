package com.versora.glossary;

import com.versora.book.BookService;
import com.versora.book.dto.BookDto;
import com.versora.book.dto.BookSaveDto;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 走真实 H2 + MyBatis：建表、枚举往返、按书查询、删书级联。
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:glossary-test;DB_CLOSE_DELAY=-1",
        "spring.sql.init.mode=always"
})
class GlossaryPersistenceTest {

    @Autowired
    private BookService bookService;
    @Autowired
    private GlossaryEntryMapper entryMapper;
    @Autowired
    private GlossaryAliasMapper aliasMapper;

    @Test
    void storesEntriesAndAliasesWithEnumRoundTrip() {
        BookDto book = newBook("词典存储测试");

        GlossaryEntry entry = new GlossaryEntry();
        entry.setBookId(book.id());
        entry.setKind(GlossaryKind.PERSON);
        entry.setCanonical("李明轩");
        entry.setNote("主角");
        entryMapper.insert(entry);
        assertThat(entry.getId()).isNotNull();

        insertAlias(entry.getId(), "李明", AliasHandling.VARIANT);
        insertAlias(entry.getId(), "轩哥", AliasHandling.NICKNAME);

        List<GlossaryEntry> entries = entryMapper.findByBookId(book.id());
        assertThat(entries).singleElement().satisfies(saved -> {
            assertThat(saved.getId()).isEqualTo(entry.getId());
            assertThat(saved.getKind()).isEqualTo(GlossaryKind.PERSON);
            assertThat(saved.getCanonical()).isEqualTo("李明轩");
            assertThat(saved.getNote()).isEqualTo("主角");
        });

        List<GlossaryAlias> aliases = aliasMapper.findByBookId(book.id());
        assertThat(aliases).hasSize(2);
        assertThat(aliases).extracting(GlossaryAlias::getAlias)
                .containsExactly("李明", "轩哥");
        assertThat(aliases).extracting(GlossaryAlias::getHandling)
                .containsExactly(AliasHandling.VARIANT, AliasHandling.NICKNAME);
    }

    @Test
    void deletingBookCascadesToEntriesAndAliases() {
        BookDto book = newBook("词典级联测试");
        GlossaryEntry entry = new GlossaryEntry();
        entry.setBookId(book.id());
        entry.setKind(GlossaryKind.PLACE);
        entry.setCanonical("临江镇");
        entryMapper.insert(entry);
        insertAlias(entry.getId(), "临江", AliasHandling.VARIANT);

        bookService.delete(book.id());

        assertThat(entryMapper.findById(entry.getId())).isNull();
        assertThat(aliasMapper.findByBookId(book.id())).isEmpty();
    }

    private BookDto newBook(String title) {
        return bookService.create(new BookSaveDto(title, null, null, null));
    }

    private void insertAlias(Long entryId, String text, AliasHandling handling) {
        GlossaryAlias alias = new GlossaryAlias();
        alias.setEntryId(entryId);
        alias.setAlias(text);
        alias.setHandling(handling);
        aliasMapper.insert(alias);
    }
}
