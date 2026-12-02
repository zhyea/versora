package com.versora.review;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 校对分块参数。
 * <p>
 * yml 没配时全部落到默认值，所以 {@code versora.review} 整段可以省略。
 * 注意：{@code versora.ai.max-chapter-chars} 仍只服务普通编辑（PromptFactory），
 * 校对路径不再读它，改由这里的 chunk-chars 决定分块粒度。
 */
@ConfigurationProperties(prefix = "versora.review")
public record ReviewSettings(int chunkChars, int chunkOverlap, int maxChunks, long chunkTimeoutMs) {

    public static final int DEFAULT_CHUNK_CHARS = 8000;
    public static final int DEFAULT_CHUNK_OVERLAP = 200;
    public static final int DEFAULT_MAX_CHUNKS = 40;
    public static final long DEFAULT_CHUNK_TIMEOUT_MS = 240_000L;

    public ReviewSettings {
        chunkChars = chunkChars <= 0 ? DEFAULT_CHUNK_CHARS : chunkChars;
        maxChunks = maxChunks <= 0 ? DEFAULT_MAX_CHUNKS : maxChunks;
        chunkTimeoutMs = chunkTimeoutMs <= 0 ? DEFAULT_CHUNK_TIMEOUT_MS : chunkTimeoutMs;
        // 0 也回落到默认：不给「关掉重叠」的开关，否则跨块边界的那处错误可能两边都看不全
        chunkOverlap = chunkOverlap <= 0 ? DEFAULT_CHUNK_OVERLAP : chunkOverlap;
        if (chunkOverlap >= chunkChars) {
            // 重叠不能吃掉整块，否则块永远推进不动
            chunkOverlap = chunkChars / 10;
        }
    }
}
