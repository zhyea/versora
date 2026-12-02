package com.versora.review;

/**
 * 校对意见的严重程度，决定前端高亮颜色与提示强度。
 */
public enum IssueSeverity {

    HIGH("高"),
    MEDIUM("中"),
    LOW("低");

    private final String label;

    IssueSeverity(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public static IssueSeverity fromCode(String code) {
        if (code == null || code.isBlank()) {
            return MEDIUM;
        }
        String value = code.trim();
        for (IssueSeverity severity : values()) {
            if (severity.name().equalsIgnoreCase(value) || severity.label.equals(value)) {
                return severity;
            }
        }
        return MEDIUM;
    }
}
