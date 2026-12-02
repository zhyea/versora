package com.versora.book.dto;

import java.time.LocalDateTime;

public record ChapterDto(
        Long id,
        Long bookId,
        String title,
        int seqNo,
        String content,
        int wordCount,
        String status,
        LocalDateTime updatedAt
) {
}
