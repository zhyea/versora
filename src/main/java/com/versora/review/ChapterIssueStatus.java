package com.versora.review;

/**
 * OPEN     待处理，正文中高亮
 * APPLIED  已采纳，正文已替换
 * IGNORED  已忽略，不再高亮
 * STALE    正文改动后找不到原文片段，无法再定位
 */
public enum ChapterIssueStatus {

    OPEN,
    APPLIED,
    IGNORED,
    STALE;

    public static ChapterIssueStatus fromCode(String code) {
        if (code == null || code.isBlank()) {
            return OPEN;
        }
        for (ChapterIssueStatus status : values()) {
            if (status.name().equalsIgnoreCase(code.trim())) {
                return status;
            }
        }
        return OPEN;
    }
}
