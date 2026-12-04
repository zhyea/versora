package com.versora.review;

import com.versora.glossary.GlossaryKind;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 专名候选的清洗与过滤。纯函数，不碰模型也不碰数据库，方便单测。
 * <p>
 * 模型只负责「按形态认出这像个人名/地名」并给个类型，不负责判断写法对错（它不知道「八思巴」的正确写法）。
 * 所以这里只做五件事：拆出「专名|类型」、去掉编号与书名号、剪掉粘连的虚词、
 * 要求候选确实出现在正文里、排除已知词。正确写法一律由人确认，机器不猜。
 */
public final class ProperNounFilter {

    static final int MIN_LEN = 2;
    static final int MAX_LEN = 8;

    /** 只收「明显是虚词/连词」的字，避免把「长安」的「长」、「年羹尧」的「年」误剪。 */
    private static final String LEADING_NOISE = "昔故而其遂乃即又亦皆因复则且但唯惟盖夫";

    private ProperNounFilter() {
    }

    /** 一条候选：正文里的实际写法 + 模型给的类型。 */
    public record Candidate(String term, GlossaryKind kind) {
    }

    /** 因与词典里的词太像而没提出的候选：term 是模型给的写法，duplicateOf 是词典里已有的那个。 */
    public record Skipped(String term, GlossaryKind kind, String duplicateOf) {
    }

    /** 一次整理的结果。 */
    public record Scan(List<Candidate> items, List<Skipped> skipped) {
    }

    /**
     * @param rawLines 模型逐行输出，格式「专名|类型」；没有类型时按 OTHER 处理
     * @param content  本章正文，用于校验候选确实出现过
     * @param known    已收录的词（词典标准名/别名、白名单、已忽略）
     */
    public static List<Candidate> cleanCandidates(List<String> rawLines, String content,
                                                  Collection<String> known) {
        return scan(rawLines, content, known).items();
    }

    /**
     * 与词典比对后分流：完全一样的不提；只在首尾多出 ≤2 个字的近似词（八思巴 → 八思巴大师）
     * 也不提，但记进 skipped 让调用方告诉用户「我跳过了什么」，不做无声丢弃。
     */
    public static Scan scan(List<String> rawLines, String content, Collection<String> known) {
        if (rawLines == null || rawLines.isEmpty()) {
            return new Scan(List.of(), List.of());
        }
        String body = content == null ? "" : content;
        Set<String> excluded = normalizedKnown(known);

        Map<String, GlossaryKind> result = new LinkedHashMap<>();
        Map<String, String> skipped = new LinkedHashMap<>();
        Map<String, GlossaryKind> skippedKinds = new LinkedHashMap<>();
        for (String line : rawLines) {
            String term = normalize(termPart(line));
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
            GlossaryKind kind = parseKind(line);
            String near = nearDuplicate(term, excluded);
            if (near != null) {
                skipped.putIfAbsent(term, near);
                skippedKinds.putIfAbsent(term, kind);
                continue;
            }
            GlossaryKind previous = result.get(term);
            // 同一专名出现两次时，用更具体的类型覆盖 OTHER
            if (previous == null || (previous == GlossaryKind.OTHER && kind != GlossaryKind.OTHER)) {
                result.put(term, kind);
            }
        }
        List<Candidate> candidates = new ArrayList<>(result.size());
        for (Map.Entry<String, GlossaryKind> entry : result.entrySet()) {
            candidates.add(new Candidate(entry.getKey(), entry.getValue()));
        }
        List<Skipped> skippedList = new ArrayList<>(skipped.size());
        for (Map.Entry<String, String> entry : skipped.entrySet()) {
            skippedList.add(new Skipped(entry.getKey(),
                    skippedKinds.getOrDefault(entry.getKey(), GlossaryKind.OTHER), entry.getValue()));
        }
        return new Scan(candidates, skippedList);
    }

    /** 只要词、不要类型的旧入口。 */
    public static List<String> clean(List<String> rawLines, String content, Collection<String> known) {
        return cleanCandidates(rawLines, content, known).stream()
                .map(Candidate::term)
                .toList();
    }

    /**
     * 词典里的词也过一遍 normalize：登记时存了「灞桥。」「《临江镇志》」这种带标点的写法，
     * 不归一化就永远匹配不上候选，去重会静默失效。原串一并保留，避免归一化剪掉不该剪的字。
     */
    private static Set<String> normalizedKnown(Collection<String> known) {
        Set<String> excluded = new LinkedHashSet<>();
        if (known == null) {
            return excluded;
        }
        for (String item : known) {
            if (item == null || item.isBlank()) {
                continue;
            }
            excluded.add(item.strip());
            String normalized = normalize(item);
            if (normalized != null) {
                excluded.add(normalized);
            }
        }
        return excluded;
    }

    /**
     * 近似重复：只在首尾多出 1~2 个字（八思巴 / 八思巴大师、长安 / 长安城）才算，
     * 中间包含不算，避免「临江镇」把「临江镇志」之外的东西一并吞掉。
     */
    private static String nearDuplicate(String term, Set<String> known) {
        if (known.isEmpty()) {
            return null;
        }
        for (String item : known) {
            if (item.length() < MIN_LEN || item.equals(term)) {
                continue;
            }
            int diff = Math.abs(item.length() - term.length());
            if (diff < 1 || diff > 2) {
                continue;
            }
            if (term.startsWith(item) || term.endsWith(item)
                    || item.startsWith(term) || item.endsWith(term)) {
                return item;
            }
        }
        return null;
    }

    private static String termPart(String line) {
        if (line == null) {
            return null;
        }
        String[] parts = line.split("[|｜]", 2);
        String head = parts.length == 0 ? null : parts[0];
        if (head == null) {
            return null;
        }
        // 模型偶尔写「发思巴（人物）」而不用竖线：把行尾那段类型说明剥掉，否则去重对不上
        String tail = head.strip();
        int open = tail.lastIndexOf('（') >= 0 ? tail.lastIndexOf('（') : tail.lastIndexOf('(');
        if (open > 0) {
            String inner = tail.substring(open).replaceAll("^[（(]|[）)]$", "");
            if (inner.contains("人物") || inner.contains("地名") || inner.contains("术语")
                    || inner.contains("其他") || "PERSON".equalsIgnoreCase(inner)
                    || "PLACE".equalsIgnoreCase(inner) || "TERM".equalsIgnoreCase(inner)
                    || "OTHER".equalsIgnoreCase(inner)) {
                return tail.substring(0, open);
            }
        }
        return head;
    }

    static GlossaryKind parseKind(String line) {
        if (line == null) {
            return GlossaryKind.OTHER;
        }
        String[] parts = line.split("[|｜]", 2);
        String raw;
        if (parts.length >= 2) {
            raw = parts[1];
        } else {
            // 没有竖线，但行尾带类型：「发思巴（人物）」
            String tail = line.strip();
            int open = tail.lastIndexOf('（') >= 0 ? tail.lastIndexOf('（') : tail.lastIndexOf('(');
            if (open <= 0) {
                return GlossaryKind.OTHER;
            }
            raw = tail.substring(open);
        }
        String token = raw
                .replaceAll("[（）()\\[\\]【】]", " ")
                .strip();
        int space = token.indexOf(' ');
        if (space > 0) {
            token = token.substring(0, space);
        }
        if (token.isEmpty()) {
            return GlossaryKind.OTHER;
        }
        GlossaryKind direct = GlossaryKind.fromCode(token);
        if (direct != GlossaryKind.OTHER) {
            return direct;
        }
        for (GlossaryKind kind : GlossaryKind.values()) {
            if (token.contains(kind.name()) || token.contains(kind.label())) {
                return kind;
            }
        }
        return GlossaryKind.OTHER;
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
