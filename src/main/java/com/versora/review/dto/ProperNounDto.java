package com.versora.review.dto;

/**
 * 一条专名候选。term 是正文里的实际写法（可能写错），context 是它首次出现的片段。
 */
public record ProperNounDto(String term, int count, String context) {
}
