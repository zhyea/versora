package com.versora.review;

/**
 * 校对意见的类型。模型可能返回英文代号或中文标签，统一在这里兜底。
 */
public enum IssueCategory {

    TYPO("错别字"),
    PUNCT("标点"),
    GRAMMAR("语法"),
    FACT("前后矛盾"),
    TERM("术语"),
    REDUNDANT("冗余"),
    OTHER("其他");

    private final String label;

    IssueCategory(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public static IssueCategory fromCode(String code) {
        if (code == null || code.isBlank()) {
            return OTHER;
        }
        String value = code.trim();
        for (IssueCategory category : values()) {
            if (category.name().equalsIgnoreCase(value) || category.label.equals(value)) {
                return category;
            }
        }
        return OTHER;
    }
}
