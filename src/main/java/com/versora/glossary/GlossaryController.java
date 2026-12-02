package com.versora.glossary;

import com.versora.common.ApiResponse;
import com.versora.glossary.dto.GlossaryEntryDto;
import com.versora.glossary.dto.GlossarySaveDto;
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
@RequestMapping("/api")
public class GlossaryController {

    private final GlossaryService glossaryService;

    public GlossaryController(GlossaryService glossaryService) {
        this.glossaryService = glossaryService;
    }

    @GetMapping("/books/{bookId}/glossary")
    public ApiResponse<List<GlossaryEntryDto>> list(@PathVariable Long bookId) {
        return ApiResponse.ok(glossaryService.listDtos(bookId));
    }

    @PostMapping("/books/{bookId}/glossary")
    public ApiResponse<GlossaryEntryDto> create(@PathVariable Long bookId,
                                               @RequestBody GlossarySaveDto dto) {
        return ApiResponse.ok(glossaryService.create(bookId, dto));
    }

    @PutMapping("/glossary/{entryId}")
    public ApiResponse<GlossaryEntryDto> update(@PathVariable Long entryId,
                                                @RequestBody GlossarySaveDto dto) {
        return ApiResponse.ok(glossaryService.update(entryId, dto));
    }

    @DeleteMapping("/glossary/{entryId}")
    public ApiResponse<Void> delete(@PathVariable Long entryId) {
        glossaryService.delete(entryId);
        return ApiResponse.ok();
    }
}
