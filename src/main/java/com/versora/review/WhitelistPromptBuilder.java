package com.versora.review;

import java.util.List;

/**
 * 把白名单拼成系统提示里的一段。超出预算的条目直接省略并注明条数，避免挤掉术语表。
 */
public final class WhitelistPromptBuilder {

    public static final int DEFAULT_MAX_CHARS = 600;

    private WhitelistPromptBuilder() {
    }

    public static String build(List<ReviewWhitelistTerm> terms) {
        return build(terms, DEFAULT_MAX_CHARS);
    }

    public static String build(List<ReviewWhitelistTerm> terms, int maxChars) {
        if (terms == null || terms.isEmpty() || maxChars <= 0) {
            return "";
        }
        StringBuilder sb = new StringBuilder(128);
        sb.append("【本书合法用词】\n");
        sb.append("下列词语是方言、古语、专名或固定搭配，属于正常行文；")
                .append("不要判为错别字，也不要改写：\n");
        int used = sb.length();
        int omitted = 0;
        for (ReviewWhitelistTerm term : terms) {
            if (term == null) {
                continue;
            }
            String word = IssueVeto.squash(term.getTerm());
            if (word.isEmpty()) {
                continue;
            }
            WhitelistKind kind = term.getKind() == null ? WhitelistKind.DIALECT : term.getKind();
            String line = "- " + word + "（" + kind.label() + "）\n";
            if (used + line.length() > maxChars) {
                omitted++;
                continue;
            }
            sb.append(line);
            used += line.length();
        }
        if (omitted > 0) {
            sb.append("- （其余 ").append(omitted).append(" 条已省略）\n");
        }
        return sb.toString();
    }
}
