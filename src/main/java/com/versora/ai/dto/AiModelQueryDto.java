package com.versora.ai.dto;

/**
 * 拉取模型列表时的探测参数。baseUrl / apiKey 为空时回退到当前已保存的配置。
 */
public record AiModelQueryDto(String provider, String baseUrl, String apiKey) {
}
