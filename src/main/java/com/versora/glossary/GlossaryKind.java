package com.versora.glossary;

/**
 * 词条类型。影响前端分组与提示词里的表述，不参与扫描逻辑。
 */
public enum GlossaryKind {

    PERSON("人物"),
    PLACE("地名"),
    TERM("术语"),
    OTHER("其他");

    private final String label;

    GlossaryKind(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public static GlossaryKind fromCode(String code) {
        if (code == null || code.isBlank()) {
            return OTHER;
        }
        String value = code.trim();
        for (GlossaryKind kind : values()) {
            if (kind.name().equalsIgnoreCase(value) || kind.label.equals(value)) {
                return kind;
            }
        }
        return OTHER;
    }
}
