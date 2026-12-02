package com.versora.book;

import com.versora.book.dto.ChapterDto;
import com.versora.book.dto.ChapterSaveDto;
import com.versora.common.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/chapters")
public class ChapterController {

    private final ChapterService chapterService;

    public ChapterController(ChapterService chapterService) {
        this.chapterService = chapterService;
    }

    @GetMapping("/{id}")
    public ApiResponse<ChapterDto> get(@PathVariable Long id) {
        return ApiResponse.ok(chapterService.get(id));
    }

    @PutMapping("/{id}")
    public ApiResponse<ChapterDto> update(@PathVariable Long id,
                                          @Valid @RequestBody ChapterSaveDto dto) {
        return ApiResponse.ok(chapterService.update(id, dto));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        chapterService.delete(id);
        return ApiResponse.ok();
    }
}
