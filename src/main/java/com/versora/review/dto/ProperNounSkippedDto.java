package com.versora.review.dto;

/**
 * 被跳过的近似候选：term 是模型给的写法，duplicateOf 是词典里已有的那个词。
 */
public record ProperNounSkippedDto(String term, String duplicateOf) {
}
