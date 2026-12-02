package com.versora.book;

import com.versora.book.dto.BookDto;
import com.versora.book.dto.BookSaveDto;
import com.versora.book.dto.ChapterDto;
import com.versora.book.dto.ChapterSaveDto;
import com.versora.common.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/books")
public class BookController {

    private final BookService bookService;
    private final ChapterService chapterService;

    public BookController(BookService bookService, ChapterService chapterService) {
        this.bookService = bookService;
        this.chapterService = chapterService;
    }

    @GetMapping
    public ApiResponse<List<BookDto>> list() {
        return ApiResponse.ok(bookService.list());
    }

    @GetMapping("/{id}")
    public ApiResponse<BookDto> get(@PathVariable Long id) {
        return ApiResponse.ok(bookService.get(id));
    }

    @PostMapping
    public ApiResponse<BookDto> create(@Valid @RequestBody BookSaveDto dto) {
        return ApiResponse.ok(bookService.create(dto));
    }

    @PutMapping("/{id}")
    public ApiResponse<BookDto> update(@PathVariable Long id, @Valid @RequestBody BookSaveDto dto) {
        return ApiResponse.ok(bookService.update(id, dto));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        bookService.delete(id);
        return ApiResponse.ok();
    }

    @GetMapping("/{id}/chapters")
    public ApiResponse<List<ChapterDto>> chapters(@PathVariable Long id) {
        return ApiResponse.ok(chapterService.listByBook(id));
    }

    @PostMapping("/{id}/chapters")
    public ApiResponse<ChapterDto> createChapter(@PathVariable Long id,
                                                 @Valid @RequestBody ChapterSaveDto dto) {
        return ApiResponse.ok(chapterService.create(id, dto));
    }
}
