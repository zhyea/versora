package com.versora.book;

import com.versora.book.dto.ChapterDto;
import com.versora.book.dto.ChapterSaveDto;
import com.versora.common.BusinessException;
import com.versora.common.TextMetrics;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class ChapterService {

    private final ChapterMapper chapterMapper;
    private final BookMapper bookMapper;
    private final BookService bookService;

    public ChapterService(ChapterMapper chapterMapper, BookMapper bookMapper, BookService bookService) {
        this.chapterMapper = chapterMapper;
        this.bookMapper = bookMapper;
        this.bookService = bookService;
    }

    public List<ChapterDto> listByBook(Long bookId) {
        bookService.requireBook(bookId);
        return chapterMapper.findByBookId(bookId).stream()
                .map(chapter -> toDto(chapter, false))
                .toList();
    }

    public ChapterDto get(Long id) {
        return toDto(requireChapter(id), true);
    }

    public Chapter requireChapter(Long id) {
        Chapter chapter = chapterMapper.findById(id);
        if (chapter == null) {
            throw new BusinessException(404, "章节不存在：" + id);
        }
        return chapter;
    }

    @Transactional
    public ChapterDto create(Long bookId, ChapterSaveDto dto) {
        bookService.requireBook(bookId);
        Chapter chapter = new Chapter();
        chapter.setBookId(bookId);
        chapter.setTitle(dto.title().trim());
        int seqNo = dto.seqNo() == null || dto.seqNo() <= 0
                ? chapterMapper.maxSeqNo(bookId) + 1
                : dto.seqNo();
        chapter.setSeqNo(seqNo);
        chapter.setContent(dto.content() == null ? "" : dto.content());
        chapter.setWordCount(TextMetrics.countChars(chapter.getContent()));
        chapter.setStatus(ChapterStatus.DRAFT);
        chapterMapper.insert(chapter);
        bookMapper.touch(bookId);
        return toDto(chapterMapper.findById(chapter.getId()), true);
    }

    @Transactional
    public ChapterDto update(Long id, ChapterSaveDto dto) {
        Chapter chapter = requireChapter(id);
        chapter.setTitle(dto.title().trim());
        if (dto.seqNo() != null && dto.seqNo() > 0) {
            chapter.setSeqNo(dto.seqNo());
        }
        if (dto.content() != null) {
            chapter.setContent(dto.content());
            chapter.setWordCount(TextMetrics.countChars(dto.content()));
        }
        if (dto.status() != null && !dto.status().isBlank()) {
            chapter.setStatus(ChapterStatus.fromCode(dto.status()));
        }
        chapterMapper.update(chapter);
        bookMapper.touch(chapter.getBookId());
        return toDto(chapterMapper.findById(id), true);
    }

    @Transactional
    public void delete(Long id) {
        Chapter chapter = requireChapter(id);
        chapterMapper.deleteById(id);
        bookMapper.touch(chapter.getBookId());
    }

    /**
     * 只改正文，供校对采纳 / 撤销使用；标题、序号、状态保持不变。
     */
    @Transactional
    public ChapterDto updateContent(Long id, String content) {
        Chapter chapter = requireChapter(id);
        chapter.setContent(content == null ? "" : content);
        chapter.setWordCount(TextMetrics.countChars(chapter.getContent()));
        chapterMapper.update(chapter);
        bookMapper.touch(chapter.getBookId());
        return toDto(chapterMapper.findById(id), true);
    }

    private static ChapterDto toDto(Chapter chapter, boolean withContent) {
        return new ChapterDto(
                chapter.getId(),
                chapter.getBookId(),
                chapter.getTitle(),
                chapter.getSeqNo() == null ? 0 : chapter.getSeqNo(),
                withContent ? chapter.getContent() : null,
                chapter.getWordCount() == null ? 0 : chapter.getWordCount(),
                chapter.getStatus() == null ? ChapterStatus.DRAFT.name() : chapter.getStatus().name(),
                chapter.getUpdatedAt()
        );
    }
}
