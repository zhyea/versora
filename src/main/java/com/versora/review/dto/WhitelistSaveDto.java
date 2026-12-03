package com.versora.review.dto;

/**
 * 新增白名单词条。kind 留空按方言处理。
 */
public record WhitelistSaveDto(String term, String kind, String note) {
}
