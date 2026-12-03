package com.versora.review;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 专名候选的清洗与过滤。纯函数，不碰模型也不碰数据库，方便单测。
 * <p>
 * 模型只负责「按形态认出这像个人名/地名」，不负责判断写法对错（它不知道「八思巴」的正确写法）。
 * 所以这里只做四件事：去掉编号与书名号、剪掉粘连的虚词、要求候选确实出现在正文里、排除已知词。
 * 正确写法一律由人给，机器不猜。
 */
public final class ProperNounFilter {

    static final int MIN_LEN = 2;
    static final int MAX_LEN = 8;

    /** 只收「明显是虚词/连词」的字，避免把「长安」的「长」、「年羹尧」的「年」误剪。 */
    private static final String LEADING_NOISE = "昔故而其遂乃即又亦皆因复则且但唯惟盖夫";

    private ProperNounFilter() {
    }

    /**
     * @param rawLines 模型逐行输出
     * @param content  本章正文，用于校验候选确实出现过
     * @param known    已收录的词（词典标准名/别名、白名单、已忽略），精确匹配即排除
     */
    public static List<String> clean(List<String> rawLines, String content, Collection<String> known) {
        if (rawLines == null || rawLines.isEmpty()) {
            return List.of();
        }
        String body = content == null ? "" : content;
        Set<String> excluded = new LinkedHashSet<>();
        if (known != null) {
            for (String item : known) {
                if (item != null && !item.isBlank()) {
                    excluded.add(item.strip());
                }
            }
        }

        Set<String> result = new LinkedHashSet<>();
        for (String line : rawLines) {
            String term = normalize(line);
            if (term == null) {
                continue;
            }
            if (term.equals("NONE") || term.equals("无") || term.equals("没有")) {
                continue;
            }
            if (term.length() < MIN_LEN || term.length() > MAX_LEN) {
                continue;
            }
            if (!isChinese(term)) {
                continue;
            }
            if (!body.contains(term)) {
                continue;
            }
            if (excluded.contains(term)) {
                continue;
            }
            result.add(term);
        }
        return new ArrayList<>(result);
    }

    /**
     * 去掉行号、项目符号、编号、书名号与首尾虚词。返回 null 表示这行不可用。
     */
    static String normalize(String line) {
        if (line == null) {
            return null;
        }
        String value = line.strip();
        if (value.isEmpty()) {
            return null;
        }
        // 「1. 」「- 」「• 」「1、」
        value = value.replaceFirst("^[\\s\\-*•·]+", "");
        value = value.replaceFirst("^\\d+[.、)）]\\s*", "");
        value = value.replaceFirst("^（\\d+）", "");
        // 《临江镇志》→ 临江镇志；「张三」→ 张三
        // 先去尾标点再拆括号：「霸桥」，要先掉逗号才认得出一对引号
        value = trimTailPunctuation(value);
        value = stripWrapping(value, '《', '》');
        value = stripWrapping(value, '「', '」');
        value = stripWrapping(value, '“', '”');
        value = stripWrapping(value, '"', '"');
        value = trimTailPunctuation(value);
        while (value.length() > MIN_LEN && LEADING_NOISE.indexOf(value.charAt(0)) >= 0) {
            value = value.substring(1);
        }
        return value.isEmpty() ? null : value;
    }

    private static String trimTailPunctuation(String value) {
        return value.replaceAll("[，。、；：！？…\\s]+$", "").strip();
    }

    private static String stripWrapping(String value, char open, char close) {
        if (value.length() >= 2 && value.charAt(0) == open && value.charAt(value.length() - 1) == close) {
            return value.substring(1, value.length() - 1).strip();
        }
        return value;
    }

    /** 只接受纯汉字：混了拉丁字母、数字、标点的一律不要。 */
    static boolean isChinese(String value) {
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c < '\u4e00' || c > '\u9fff') {
                return false;
            }
        }
        return true;
    }

    public static int count(String content, String term) {
        if (content == null || term == null || term.isEmpty()) {
            return 0;
        }
        int count = 0;
        int index = content.indexOf(term);
        while (index >= 0) {
            count++;
            index = content.indexOf(term, index + term.length());
        }
        return count;
    }

    /** 首次出现位置前后各取 radius 个字符，给用户判断这是哪一处。 */
    public static String snippet(String content, String term, int radius) {
        if (content == null || term == null) {
            return "";
        }
        int index = content.indexOf(term);
        if (index < 0) {
            return "";
        }
        int from = Math.max(0, index - radius);
        int to = Math.min(content.length(), index + term.length() + radius);
        String text = content.substring(from, to).replaceAll("\\s+", " ").strip();
        return (from > 0 ? "…" : "") + text + (to < content.length() ? "…" : "");
    }
}
