package com.versora.review.dto;

/**
 * 一条校对意见。
 * <p>
 * singleCharEdit / changeFrom / changeTo 是「只差一个字」的标记，由后端按 quote 与 suggestion 现算：
 * 前端据此把采纳改成二次确认，避免一次误点把正文改坏。非单字改动时三者分别是 false / null / null。
 */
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
        String source,
        boolean singleCharEdit,
        String changeFrom,
        String changeTo
) {
}
