package com.versora.review;

import java.util.List;

/**
 * 意见否决闸：模型给出的修改只要动到白名单里的词，整条意见丢弃。
 * <p>
 * 之所以放在落库前而不是提示词里：7.5B 对「宁缺毋滥」「合法称呼不要报」这类指令的服从度很低，
 * 实测仍会把方言、古语当错别字改掉。提示词只是降概率，这里才是硬保证。
 * <p>
 * 判定方式是最长公共前后缀，拿到「真正被替换的那一段」：
 * <pre>
 *   颜斗 → 颜窦     被替换段 = 「斗」附近，与白名单「颜斗」相交 → 否决
 *   正函 → 正中     被替换段 = 「函」，白名单里没有 → 放行
 *   折柳者然。 → 折柳者。  被替换段 = 「然」，与白名单「者然」相交 → 否决
 * </pre>
 * 这样只按「被改字」判，不会因为同一句里出现过白名单词就误杀别处的真实错误。
 */
public final class IssueVeto {

    /** 白名单词最短两个字：单字太容易误杀（比如登记「然」会把所有「然」字的修改都挡掉）。 */
    static final int MIN_TERM_LENGTH = 2;

    private IssueVeto() {
    }

    public record Decision(boolean vetoed, String term, String kindLabel) {

        static Decision pass() {
            return new Decision(false, null, null);
        }
    }

    /**
     * @param quote      正文里的真实片段（不是模型原话，落库前已按正文切片）
     * @param suggestion 模型给出的替换文本
     * @param terms      本书 + 全局的白名单词条，可为空
     */
    public static Decision check(String quote, String suggestion, List<ReviewWhitelistTerm> terms) {
        if (terms == null || terms.isEmpty() || quote == null || suggestion == null) {
            return Decision.pass();
        }
        String source = squash(quote);
        String target = squash(suggestion);
        if (source.isEmpty() || source.equals(target)) {
            return Decision.pass();
        }

        int[] span = changedSpan(source, target);
        int from = span[0];
        int to = span[1];

        for (ReviewWhitelistTerm item : terms) {
            if (item == null) {
                continue;
            }
            String word = squash(item.getTerm());
            if (word.length() < MIN_TERM_LENGTH) {
                continue;
            }
            int index = source.indexOf(word);
            while (index >= 0) {
                int end = index + word.length();
                // 纯插入（from == to）时要求落点严格在词内部，避免「颜斗」后面加个逗号也被否决
                boolean hit = from == to
                        ? index < from && end > from
                        : index < to && end > from;
                if (hit) {
                    WhitelistKind kind = item.getKind() == null ? WhitelistKind.DIALECT : item.getKind();
                    return new Decision(true, word, kind.label());
                }
                index = source.indexOf(word, index + 1);
            }
        }
        return Decision.pass();
    }

    /**
     * 只差一个字、等长的替换。
     * <p>
     * 这是「猜出来的错答案」最集中的形态（正函→正中、颜斗→颜窦），也是采纳后最难察觉的改动：
     * 一个字之差，一句话读起来仍然通顺。前端据此要求二次确认。
     * 插入、删除、多字改动都不算——它们的错误通常能被通读发现。
     */
    public record SingleCharEdit(boolean single, String from, String to) {

        static SingleCharEdit none() {
            return new SingleCharEdit(false, null, null);
        }
    }

    public static SingleCharEdit singleCharEdit(String quote, String suggestion) {
        if (quote == null || suggestion == null) {
            return SingleCharEdit.none();
        }
        String source = squash(quote);
        String target = squash(suggestion);
        if (source.isEmpty() || source.length() != target.length()) {
            return SingleCharEdit.none();
        }
        int diff = -1;
        for (int i = 0; i < source.length(); i++) {
            if (source.charAt(i) == target.charAt(i)) {
                continue;
            }
            if (diff >= 0) {
                return SingleCharEdit.none();
            }
            diff = i;
        }
        if (diff < 0) {
            return SingleCharEdit.none();
        }
        return new SingleCharEdit(true,
                String.valueOf(source.charAt(diff)), String.valueOf(target.charAt(diff)));
    }

    /**
     * 最长公共前缀 + 最长公共后缀，返回 source 里被改动区间 [start, end)。
     * 前后缀不重叠：纯插入时 start == end。
     */
    static int[] changedSpan(String source, String target) {        int limit = Math.min(source.length(), target.length());
        int prefix = 0;
        while (prefix < limit && source.charAt(prefix) == target.charAt(prefix)) {
            prefix++;
        }
        int suffix = 0;
        while (suffix < limit - prefix
                && source.charAt(source.length() - 1 - suffix) == target.charAt(target.length() - 1 - suffix)) {
            suffix++;
        }
        return new int[]{prefix, source.length() - suffix};
    }

    /** 与落库侧的 squash 保持一致：空白不参与比较，避免「颜 斗」这类排版差异漏判。 */
    static String squash(String value) {
        return value == null ? "" : value.replaceAll("\\s+", "");
    }
}
