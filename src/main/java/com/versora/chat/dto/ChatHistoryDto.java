package com.versora.chat.dto;

import java.util.List;

public record ChatHistoryDto(Long sessionId, List<ChatMessageDto> messages) {
}
