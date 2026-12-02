package com.versora.chat.dto;

import jakarta.validation.constraints.NotNull;

public record ChatAskDto(
        @NotNull(message = "章节 ID 不能为空")
        Long chapterId,

        Long sessionId,

        String mode,

        String instruction
) {
}
