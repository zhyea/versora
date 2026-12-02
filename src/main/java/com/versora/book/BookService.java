package com.versora.book;

import com.versora.book.dto.BookDto;
import com.versora.book.dto.BookSaveDto;
import com.versora.common.BusinessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class BookService {

    private final BookMapper bookMapper;
    private final ChapterMapper chapterMapper;

    public BookService(BookMapper bookMapper, ChapterMapper chapterMapper) {
        this.bookMapper = bookMapper;
        this.chapterMapper = chapterMapper;
    }

    public List<BookDto> list() {
        return bookMapper.findAll().stream().map(BookService::toDto).toList();
    }

    public BookDto get(Long id) {
        return toDto(requireBook(id));
    }

    public Book requireBook(Long id) {
        Book book = bookMapper.findById(id);
        if (book == null) {
            throw new BusinessException(404, "书籍不存在：" + id);
        }
        return book;
    }

    @Transactional
    public BookDto create(BookSaveDto dto) {
        Book book = new Book();
        book.setTitle(dto.title().trim());
        book.setAuthor(trimToNull(dto.author()));
        book.setGenre(trimToNull(dto.genre()));
        book.setSummary(trimToNull(dto.summary()));
        book.setStatus(BookStatus.DRAFT);
        bookMapper.insert(book);
        return toDto(bookMapper.findById(book.getId()));
    }

    @Transactional
    public BookDto update(Long id, BookSaveDto dto) {
        Book book = requireBook(id);
        book.setTitle(dto.title().trim());
        book.setAuthor(trimToNull(dto.author()));
        book.setGenre(trimToNull(dto.genre()));
        book.setSummary(trimToNull(dto.summary()));
        bookMapper.update(book);
        return toDto(bookMapper.findById(id));
    }

    @Transactional
    public void delete(Long id) {
        requireBook(id);
        bookMapper.deleteById(id);
    }

    public int chapterCount(Long bookId) {
        return chapterMapper.countByBookId(bookId);
    }

    private static BookDto toDto(Book book) {
        int chapterCount = book.getChapterCount() == null ? 0 : book.getChapterCount();
        return new BookDto(
                book.getId(),
                book.getTitle(),
                book.getAuthor(),
                book.getGenre(),
                book.getSummary(),
                book.getStatus() == null ? BookStatus.DRAFT.name() : book.getStatus().name(),
                book.getSourceFile(),
                chapterCount,
                book.getUpdatedAt()
        );
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
