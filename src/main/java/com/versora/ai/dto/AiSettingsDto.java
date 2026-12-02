package com.versora.ai.dto;

import java.time.LocalDateTime;

/**
 * 返回给前端的模型配置。API Key 只回传是否已设置，不回传明文。
 */
public record AiSettingsDto(
        String provider,
        String providerLabel,
        String baseUrl,
        String model,
        double temperature,
        int numCtx,
        boolean thinking,
        boolean hasApiKey,
        LocalDateTime updatedAt
) {
}
