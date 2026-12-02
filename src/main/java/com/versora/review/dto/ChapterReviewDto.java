package com.versora.review.dto;

import java.util.List;

public record ChapterReviewDto(
        List<ChapterIssueDto> issues,
        boolean undoAvailable,
        int openCount,
        int handledCount
) {
}
