package com.versora.book.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ChapterSaveDto(
        @NotBlank(message = "章节标题不能为空")
        @Size(max = 200, message = "章节标题最长 200 字")
        String title,

        Integer seqNo,

        String content,

        String status
) {
}
