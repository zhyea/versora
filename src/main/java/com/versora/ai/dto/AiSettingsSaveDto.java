package com.versora.ai.dto;

/**
 * 保存模型配置。数值字段允许为 null，表示沿用当前值。
 * <p>
 * apiKey 为 null / 空白时沿用已保存的 Key；clearApiKey=true 时清空。
 */
public record AiSettingsSaveDto(
        String provider,
        String baseUrl,
        String model,
        Double temperature,
        Integer numCtx,
        Boolean thinking,
        String apiKey,
        Boolean clearApiKey
) {
}
