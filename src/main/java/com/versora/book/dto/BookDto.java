package com.versora.book.dto;

import java.time.LocalDateTime;

public record BookDto(
        Long id,
        String title,
        String author,
        String genre,
        String summary,
        String status,
        String sourceFile,
        int chapterCount,
        LocalDateTime updatedAt
) {
}
