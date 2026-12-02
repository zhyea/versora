package com.versora.review.dto;

import jakarta.validation.constraints.NotBlank;

public record IssueStatusDto(
        @NotBlank(message = "状态不能为空")
        String status
) {
}
