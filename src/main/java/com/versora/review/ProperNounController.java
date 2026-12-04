package com.versora.review;

import com.versora.common.ApiResponse;
import com.versora.review.dto.ProperNounIgnoreDto;
import com.versora.review.dto.ProperNounScanDto;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 专名体检。扫描用 POST：它真的会调模型，不该被浏览器或代理缓存。
 */
@RestController
@RequestMapping("/api")
public class ProperNounController {

    private final ProperNounService service;

    public ProperNounController(ProperNounService service) {
        this.service = service;
    }

    @PostMapping("/chapters/{chapterId}/proper-nouns")
    public ApiResponse<ProperNounScanDto> scan(@PathVariable Long chapterId) {
        return ApiResponse.ok(service.scan(chapterId));
    }

    @GetMapping("/books/{bookId}/proper-noun-ignores")
    public ApiResponse<List<String>> listIgnored(@PathVariable Long bookId) {
        return ApiResponse.ok(service.listIgnored(bookId));
    }

    @PostMapping("/books/{bookId}/proper-noun-ignores")
    public ApiResponse<Void> ignore(@PathVariable Long bookId,
                                    @RequestBody ProperNounIgnoreDto dto) {
        service.ignore(bookId, dto == null ? null : dto.term());
        return ApiResponse.ok();
    }

    @DeleteMapping("/books/{bookId}/proper-noun-ignores")
    public ApiResponse<Void> unignore(@PathVariable Long bookId, @RequestParam String term) {
        service.unignore(bookId, term);
        return ApiResponse.ok();
    }
}
