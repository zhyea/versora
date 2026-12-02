package com.versora.ai;

public enum EditMode {
    POLISH("润色"),
    REWRITE("改写"),
    CONTINUE("续写"),
    SUMMARY("摘要"),
    PROOFREAD("校对"),
    QA("问答");

    private final String label;

    EditMode(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public static EditMode fromCode(String code) {
        if (code == null || code.isBlank()) {
            return POLISH;
        }
        for (EditMode mode : values()) {
            if (mode.name().equalsIgnoreCase(code.trim())) {
                return mode;
            }
        }
        return QA;
    }
}
