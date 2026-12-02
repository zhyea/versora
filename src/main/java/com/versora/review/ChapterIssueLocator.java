package com.versora.review;

import java.util.ArrayList;
import java.util.List;

/**
 * 把模型给出的原文片段重新定位到正文的字符区间。
 * <p>
 * 模型经常会「顺手」改标点或漏掉空格，直接 indexOf 很容易失败，所以按三档降级：
 * 1. 逐字匹配；2. 忽略空白匹配；3. 再忽略中英文引号/破折号差异匹配。
 * 无论用哪一档命中，最终都返回正文里的真实区间，保证高亮与替换不漂移。
 */
public final class ChapterIssueLocator {

    private ChapterIssueLocator() {
    }

    public record Location(int start, int end) {

        public static Location missing() {
            return new Location(-1, -1);
        }

        public boolean found() {
            return start >= 0 && end > start;
        }

        public String slice(String content) {
            if (!found() || content == null || end > content.length()) {
                return "";
            }
            return content.substring(start, end);
        }
    }

    public static Location locate(String content, String quote) {
        if (content == null || content.isEmpty() || quote == null || quote.isEmpty()) {
            return Location.missing();
        }

        int exact = content.indexOf(quote);
        if (exact >= 0) {
            return new Location(exact, exact + quote.length());
        }

        String trimmed = quote.strip();
        if (!trimmed.isEmpty() && !trimmed.equals(quote)) {
            int hit = content.indexOf(trimmed);
            if (hit >= 0) {
                return new Location(hit, hit + trimmed.length());
            }
        }

        Location loose = locateNormalized(content, trimmed.isEmpty() ? quote : trimmed, false);
        if (loose.found()) {
            return loose;
        }
        return locateNormalized(content, trimmed.isEmpty() ? quote : trimmed, true);
    }

    /**
     * 只在 [windowStart, windowEnd) 里定位，结果换算回全文坐标。
     * <p>
     * 分块校对必须用这个重载：像「他说」这种高频片段在全文里第一次出现的位置
     * 往往不在当前块内，直接全文 indexOf 会把高亮标到别的段落去。
     * 窗口内找不到就返回 missing，宁可不报，也不跨块乱指。
     */
    public static Location locate(String content, String quote, int windowStart, int windowEnd) {
        if (content == null || content.isEmpty() || quote == null || quote.isEmpty()) {
            return Location.missing();
        }

        int from = Math.max(0, Math.min(windowStart, content.length()));
        int to = Math.max(from, Math.min(windowEnd, content.length()));
        if (from == 0 && to == content.length()) {
            return locate(content, quote);
        }

        Location local = locate(content.substring(from, to), quote);
        if (!local.found()) {
            return Location.missing();
        }
        return new Location(local.start() + from, local.end() + from);
    }

    /**
     * @param normalizePunctuation true 时把引号、破折号、全角标点折算成统一形式再比较
     */
    private static Location locateNormalized(String content, String quote, boolean normalizePunctuation) {
        MappedText source = normalize(content, normalizePunctuation);
        MappedText target = normalize(quote, normalizePunctuation);
        if (target.text.isEmpty()) {
            return Location.missing();
        }
        int index = source.text.indexOf(target.text);
        if (index < 0) {
            return Location.missing();
        }
        int start = source.positions.get(index);
        int end = source.positions.get(index + target.text.length() - 1) + 1;
        return new Location(start, end);
    }

    private static MappedText normalize(String value, boolean normalizePunctuation) {
        StringBuilder text = new StringBuilder(value.length());
        List<Integer> positions = new ArrayList<>(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (Character.isWhitespace(c)) {
                continue;
            }
            if (normalizePunctuation) {
                c = foldPunctuation(c);
                // “——” 与 “-”、“……” 与 “...” 经常被模型写成不同长度，折叠成单字符再比
                if (c == '-' && !text.isEmpty() && text.charAt(text.length() - 1) == '-') {
                    continue;
                }
                if (c == '.' && !text.isEmpty() && text.charAt(text.length() - 1) == '.') {
                    continue;
                }
            }
            text.append(c);
            positions.add(i);
        }
        return new MappedText(text.toString(), positions);
    }

    private static char foldPunctuation(char c) {
        return switch (c) {
            case '“', '”', '„', '‟', '＂' -> '"';
            case '‘', '’', '‚', '‛', '＇' -> '\'';
            case '—', '–', '―', '－' -> '-';
            case '…', '⋯' -> '.';
            case '，' -> ',';
            case '。' -> '.';
            case '！' -> '!';
            case '？' -> '?';
            case '：' -> ':';
            case '；' -> ';';
            case '（' -> '(';
            case '）' -> ')';
            case '《', '〈' -> '<';
            case '》', '〉' -> '>';
            default -> c;
        };
    }

    private record MappedText(String text, List<Integer> positions) {
    }
}
