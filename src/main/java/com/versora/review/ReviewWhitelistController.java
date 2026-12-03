package com.versora.review;

import com.versora.common.ApiResponse;
import com.versora.review.dto.ReviewWhitelistDto;
import com.versora.review.dto.WhitelistSaveDto;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 合法用词白名单。书级接口返回的列表已经包含全局词条。
 */
@RestController
@RequestMapping("/api")
public class ReviewWhitelistController {

    private final ReviewWhitelistService service;

    public ReviewWhitelistController(ReviewWhitelistService service) {
        this.service = service;
    }

    @GetMapping("/books/{bookId}/whitelist")
    public ApiResponse<List<ReviewWhitelistDto>> list(@PathVariable Long bookId) {
        return ApiResponse.ok(service.listDtos(bookId));
    }

    @PostMapping("/books/{bookId}/whitelist")
    public ApiResponse<ReviewWhitelistDto> createForBook(@PathVariable Long bookId,
                                                        @RequestBody WhitelistSaveDto dto) {
        return ApiResponse.ok(service.createBookTerm(bookId, dto));
    }

    /** 全局词条：所有书都生效，方言这类与本作品无关的词走这里。 */
    @PostMapping("/whitelist")
    public ApiResponse<ReviewWhitelistDto> createGlobal(@RequestBody WhitelistSaveDto dto) {
        return ApiResponse.ok(service.createGlobalTerm(dto));
    }

    @DeleteMapping("/whitelist/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        service.delete(id);
        return ApiResponse.ok();
    }
}
