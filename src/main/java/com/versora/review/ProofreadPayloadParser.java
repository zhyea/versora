package com.versora.review;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 解析模型的校对输出。
 * <p>
 * 之所以不用 JSON：中文书稿里引号、书名号、换行都很常见，模型漏转义一个引号整段就废了。
 * 这里用逐行块格式，字段值里可以自由出现引号，解析也更可控：
 * <pre>
 * #ISSUE
 * QUOTE: 原文片段
 * SUGGESTION: 修改后的片段
 * CATEGORY: TYPO
 * SEVERITY: HIGH
 * REASON: 一句话说明
 * #END
 * </pre>
 */
public final class ProofreadPayloadParser {

    private ProofreadPayloadParser() {
    }

    public record ParsedIssue(String quote, String suggestion, String reason,
                              IssueCategory category, IssueSeverity severity) {
    }

    public static List<ParsedIssue> parse(String raw) {
        List<ParsedIssue> issues = new ArrayList<>();
        if (raw == null || raw.isBlank()) {
            return issues;
        }

        Map<String, String> fields = new LinkedHashMap<>();
        for (String line : raw.split("\\R")) {
            String trimmed = line.strip();
            if (trimmed.isEmpty() || trimmed.startsWith("```")) {
                continue;
            }
            if (isStart(trimmed)) {
                flush(fields, issues);
                continue;
            }
            if (isEnd(trimmed)) {
                flush(fields, issues);
                continue;
            }
            int colon = firstColon(trimmed);
            if (colon <= 0) {
                continue;
            }
            String key = normalizeKey(trimmed.substring(0, colon));
            String value = cleanValue(trimmed.substring(colon + 1));
            if (key != null && !value.isEmpty()) {
                fields.put(key, value);
            }
        }
        flush(fields, issues);
        return issues;
    }

    private static void flush(Map<String, String> fields, List<ParsedIssue> issues) {
        if (fields.isEmpty()) {
            return;
        }
        String quote = fields.get("quote");
        String suggestion = fields.get("suggestion");
        if (quote != null && suggestion != null && !quote.isBlank() && !suggestion.isBlank()
                && !quote.equals(suggestion) && quote.length() <= 400) {
            issues.add(new ParsedIssue(
                    quote,
                    suggestion,
                    fields.getOrDefault("reason", ""),
                    IssueCategory.fromCode(fields.get("category")),
                    IssueSeverity.fromCode(fields.get("severity"))
            ));
        }
        fields.clear();
    }

    private static boolean isStart(String line) {
        String value = line.replace("*", "").strip();
        return value.equalsIgnoreCase("#ISSUE") || value.equalsIgnoreCase("ISSUE:")
                || value.equals("【问题】") || value.equals("【意见】");
    }

    private static boolean isEnd(String line) {
        String value = line.replace("*", "").strip();
        return value.equalsIgnoreCase("#END") || value.equals("---")
                || value.equals("【结束】");
    }

    private static int firstColon(String line) {
        int en = line.indexOf(':');
        int cn = line.indexOf('：');
        if (en < 0) {
            return cn;
        }
        if (cn < 0) {
            return en;
        }
        return Math.min(en, cn);
    }

    /**
     * @return 统一后的字段名；无法识别的行返回 null，直接忽略。
     */
    private static String normalizeKey(String rawKey) {
        String key = rawKey.replace("*", "").replace("`", "")
                .replace("-", "").replace("•", "").strip()
                .toUpperCase(Locale.ROOT);
        return switch (key) {
            case "QUOTE", "原文", "原句", "片段" -> "quote";
            case "SUGGESTION", "建议", "改为", "修改", "修改后" -> "suggestion";
            case "REASON", "原因", "说明", "理由" -> "reason";
            case "CATEGORY", "类别", "类型" -> "category";
            case "SEVERITY", "严重程度", "优先级" -> "severity";
            default -> null;
        };
    }

    private static String cleanValue(String raw) {
        String value = raw.strip();
        if (value.length() >= 2) {
            char first = value.charAt(0);
            char last = value.charAt(value.length() - 1);
            // 只剥模型可能加的 ASCII 包裹引号；中文引号、书名号属于正文内容，必须保留
            boolean paired = (first == '"' && last == '"')
                    || (first == '\'' && last == '\'')
                    || (first == '`' && last == '`');
            if (paired) {
                value = value.substring(1, value.length() - 1).strip();
            }
        }
        return value;
    }
}
