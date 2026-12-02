package com.versora.book;

public enum ChapterStatus {
    DRAFT,
    DONE;

    public static ChapterStatus fromCode(String code) {
        if (code == null || code.isBlank()) {
            return DRAFT;
        }
        for (ChapterStatus status : values()) {
            if (status.name().equalsIgnoreCase(code.trim())) {
                return status;
            }
        }
        return DRAFT;
    }
}
