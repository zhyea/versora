package com.versora.book.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record BookSaveDto(
        @NotBlank(message = "书名不能为空")
        @Size(max = 200, message = "书名最长 200 字")
        String title,

        @Size(max = 120, message = "作者名最长 120 字")
        String author,

        @Size(max = 60, message = "体裁最长 60 字")
        String genre,

        @Size(max = 1000, message = "简介最长 1000 字")
        String summary
) {
}
