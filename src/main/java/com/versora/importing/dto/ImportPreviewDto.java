package com.versora.importing.dto;

import java.util.List;

public record ImportPreviewDto(
        String fileName,
        String charset,
        int totalChars,
        int chapterCount,
        List<ImportChapterDto> chapters,
        List<String> warnings
) {
}
