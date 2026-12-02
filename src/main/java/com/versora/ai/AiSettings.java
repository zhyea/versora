package com.versora.ai;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "versora.ai")
public record AiSettings(int historyLimit, int maxChapterChars, long requestTimeoutMs) {
}
