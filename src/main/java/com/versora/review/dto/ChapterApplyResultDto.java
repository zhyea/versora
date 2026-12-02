package com.versora.review.dto;

import com.versora.book.dto.ChapterDto;

public record ChapterApplyResultDto(
        ChapterDto chapter,
        ChapterReviewDto review
) {
}
