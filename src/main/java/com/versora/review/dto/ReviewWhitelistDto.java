package com.versora.review.dto;

/**
 * 合法用词白名单词条。global = true 表示对所有书生效。
 */
public record ReviewWhitelistDto(
        Long id,
        Long bookId,
        String term,
        String kind,
        String kindLabel,
        String note,
        boolean global
) {
}
