package com.versora.review;

import com.versora.common.ApiResponse;
import com.versora.review.dto.ApplyIssueDto;
import com.versora.review.dto.ChapterApplyResultDto;
import com.versora.review.dto.ChapterReviewDto;
import com.versora.review.dto.IssueStatusDto;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api")
public class ChapterReviewController {

    private final ChapterReviewService reviewService;

    public ChapterReviewController(ChapterReviewService reviewService) {
        this.reviewService = reviewService;
    }

    @PostMapping(value = "/chapters/{chapterId}/proofread", produces = "text/event-stream;charset=UTF-8")
    public SseEmitter proofread(@PathVariable Long chapterId) {
        return reviewService.proofread(chapterId);
    }

    @GetMapping("/chapters/{chapterId}/issues")
    public ApiResponse<ChapterReviewDto> issues(@PathVariable Long chapterId) {
        return ApiResponse.ok(reviewService.review(chapterId));
    }

    /** 词典检查：确定性扫描，不调模型，结果写进同一套意见里（source=GLOSSARY）。 */
    @PostMapping("/chapters/{chapterId}/glossary-check")
    public ApiResponse<ChapterReviewDto> glossaryCheck(@PathVariable Long chapterId) {
        return ApiResponse.ok(reviewService.checkGlossary(chapterId));
    }

    @PostMapping("/chapters/{chapterId}/undo")
    public ApiResponse<ChapterApplyResultDto> undo(@PathVariable Long chapterId) {
        return ApiResponse.ok(reviewService.undo(chapterId));
    }

    @PostMapping("/chapter-issues/{issueId}/apply")
    public ApiResponse<ChapterApplyResultDto> apply(@PathVariable Long issueId,
                                                    @RequestBody(required = false) ApplyIssueDto dto) {
        return ApiResponse.ok(reviewService.apply(issueId, dto == null ? null : dto.suggestion()));
    }

    @PutMapping("/chapter-issues/{issueId}/status")
    public ApiResponse<ChapterReviewDto> changeStatus(@PathVariable Long issueId,
                                                      @Valid @RequestBody IssueStatusDto dto) {
        return ApiResponse.ok(reviewService.changeStatus(issueId, dto.status()));
    }
}
