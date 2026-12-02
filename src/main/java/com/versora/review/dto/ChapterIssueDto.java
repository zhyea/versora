package com.versora.review.dto;

public record ChapterIssueDto(
        Long id,
        Long chapterId,
        String quote,
        int startOffset,
        int endOffset,
        String category,
        String categoryLabel,
        String severity,
        String suggestion,
        String reason,
        String status,
        String source
) {
}
