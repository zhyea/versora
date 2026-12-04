package com.versora.review.dto;

/**
 * 采纳意见时可选带上人改过的替换文本。为空表示沿用模型给的建议。
 */
public record ApplyIssueDto(String suggestion) {
}
