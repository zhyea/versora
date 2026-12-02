package com.versora.review;

/**
 * 意见来源。
 * 模型校对每次重算会清空自己上一轮未处理的意见，但绝不能碰词典检查的结果（反之亦然）。
 */
public enum IssueSource {

    AI("模型校对"),
    GLOSSARY("词典检查");

    private final String label;

    IssueSource(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public static IssueSource fromCode(String code) {
        if (code == null || code.isBlank()) {
            return AI;
        }
        String value = code.trim();
        for (IssueSource source : values()) {
            if (source.name().equalsIgnoreCase(value) || source.label.equals(value)) {
                return source;
            }
        }
        return AI;
    }
}
