package com.versora.glossary;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 把词条拼成提示词里的【本书术语表】。
 * <p>
 * 本章出现过的词条排前面，长书也不至于被一堆无关人物挤掉预算；超出预算的条目直接省略并注明条数。
 * 规则说明放在系统提示里，这里只给数据，避免每本书重复一段话。
 */
public final class GlossaryPromptBuilder {

    public static final int DEFAULT_MAX_CHARS = 1200;

    private GlossaryPromptBuilder() {
    }

    public static String build(List<GlossaryEntry> entries, String content) {
        return build(entries, content, DEFAULT_MAX_CHARS);
    }

    public static String build(List<GlossaryEntry> entries, String content, int maxChars) {
        if (entries == null || entries.isEmpty() || maxChars <= 0) {
            return "";
        }

        List<GlossaryEntry> ordered = new ArrayList<>(entries);
        ordered.sort(Comparator
                .comparingInt((GlossaryEntry entry) -> mentioned(entry, content) ? 0 : 1)
                .thenComparing(entry -> safe(entry.getCanonical())));

        StringBuilder sb = new StringBuilder(256);
        sb.append("【本书术语表】\n");
        int used = 0;
        int omitted = 0;
        for (GlossaryEntry entry : ordered) {
            String line = render(entry);
            if (line.isEmpty()) {
                continue;
            }
            if (used + line.length() > maxChars) {
                omitted++;
                continue;
            }
            sb.append(line).append('\n');
            used += line.length();
        }
        if (used == 0) {
            return "";
        }
        if (omitted > 0) {
            sb.append("- （其余 ").append(omitted).append(" 条已省略）\n");
        }
        return sb.toString();
    }

    private static String render(GlossaryEntry entry) {
        String canonical = safe(entry.getCanonical());
        if (canonical.isEmpty()) {
            return "";
        }
        GlossaryKind kind = entry.getKind() == null ? GlossaryKind.OTHER : entry.getKind();
        List<String> variants = new ArrayList<>();
        List<String> nicknames = new ArrayList<>();
        for (GlossaryAlias alias : entry.getAliases()) {
            String text = safe(alias.getAlias());
            if (text.isEmpty()) {
                continue;
            }
            if (alias.getHandling() == AliasHandling.NICKNAME) {
                nicknames.add(text);
            } else {
                variants.add(text);
            }
        }

        StringBuilder line = new StringBuilder(64);
        line.append("- ").append(canonical).append("（").append(kind.label());
        if (!variants.isEmpty()) {
            line.append("；错写：").append(String.join("、", variants));
        }
        if (!nicknames.isEmpty()) {
            line.append("；合法称呼：").append(String.join("、", nicknames));
        }
        line.append('）');
        return line.toString();
    }

    private static boolean mentioned(GlossaryEntry entry, String content) {
        if (content == null || content.isEmpty()) {
            return false;
        }
        if (content.contains(safe(entry.getCanonical()))) {
            return true;
        }
        for (GlossaryAlias alias : entry.getAliases()) {
            String text = safe(alias.getAlias());
            if (!text.isEmpty() && content.contains(text)) {
                return true;
            }
        }
        return false;
    }

    /** 词条内容来自用户输入，压掉换行，免得一条词条把块结构撑断。 */
    private static String safe(String value) {
        return value == null ? "" : value.replaceAll("\\s+", " ").trim();
    }
}
