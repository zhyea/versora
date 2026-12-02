package com.versora.importing.dto;

public record ImportChapterDto(
        int seqNo,
        String title,
        int wordCount,
        String preview
) {
}
