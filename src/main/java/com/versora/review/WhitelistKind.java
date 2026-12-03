package com.versora.review;

/**
 * 白名单词条的类型。只影响提示词里的说明文字与前端分组，不参与否决判定。
 */
public enum WhitelistKind {

    DIALECT("方言"),
    ARCHAIC("古语"),
    ENTITY("专名"),
    FIXED("固定搭配");

    private final String label;

    WhitelistKind(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /** 未知值按方言处理：最宽松的解释，宁可少报一条也不误改。 */
    public static WhitelistKind fromCode(String code) {
        if (code == null || code.isBlank()) {
            return DIALECT;
        }
        String value = code.trim();
        for (WhitelistKind kind : values()) {
            if (kind.name().equalsIgnoreCase(value) || kind.label.equals(value)) {
                return kind;
            }
        }
        return DIALECT;
    }
}
