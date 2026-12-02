package com.versora.importing.dto;

public record ImportResultDto(
        Long bookId,
        String title,
        int chapterCount,
        int totalChars
) {
}
