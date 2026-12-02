package com.versora.glossary;

/**
 * 别名的处理方式。
 * <p>
 * VARIANT 是错写，命中即报，可采纳替换；NICKNAME 是合法称呼（老张、三哥、沪），
 * 只注入提示词告诉模型「这不算前后不一致」，不生成意见。
 */
public enum AliasHandling {

    VARIANT("错写，需统一"),
    NICKNAME("合法称呼");

    private final String label;

    AliasHandling(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /** 未知值按错写处理：宁可多报一条，也不要静默把真错误当成合法称呼。 */
    public static AliasHandling fromCode(String code) {
        if (code == null || code.isBlank()) {
            return VARIANT;
        }
        String value = code.trim();
        for (AliasHandling handling : values()) {
            if (handling.name().equalsIgnoreCase(value) || handling.label.equals(value)) {
                return handling;
            }
        }
        return VARIANT;
    }
}
