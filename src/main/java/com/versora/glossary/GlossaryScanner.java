package com.versora.glossary;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/**
 * 词典扫描：纯函数，不碰数据库。
 * <p>
 * 三条规则直接决定误报率：
 * <ol>
 *   <li><b>标准名也参与遮挡</b>：先把「李明轩」占掉，才不会在里面再报一条「李明」。
 *       标准名本身不生成命中，只占位。</li>
 *   <li><b>长词优先</b>：别名按长度倒序匹配，避免短别名吃掉长别名的一部分。</li>
 *   <li><b>单字错写不报</b>：VARIANT 别名至少两个字。单字变体（明、华）在中文里几乎必然误伤，
 *       真需要提示的单字称呼请登记为 NICKNAME。</li>
 * </ol>
 * NICKNAME 命中照常返回（带 handling），是否生成意见由调用方决定——扫描器只负责匹配。
 * 同一别名挂到两个词条时按 entryId 升序取第一个，保证结果可复现；这类数据应该在写入口拦掉。
 */
public final class GlossaryScanner {

    private GlossaryScanner() {
    }

    public record Hit(int start, int end, String text, Long entryId,
                      String canonical, GlossaryKind kind, AliasHandling handling) {
    }

    public static List<Hit> scan(String content, List<GlossaryEntry> entries) {
        if (content == null || content.isEmpty() || entries == null || entries.isEmpty()) {
            return List.of();
        }

        List<Term> terms = collectTerms(entries);
        if (terms.isEmpty()) {
            return List.of();
        }

        boolean[] masked = new boolean[content.length()];
        List<Hit> hits = new ArrayList<>();
        for (Term term : terms) {
            int from = 0;
            while (from <= content.length() - term.text().length()) {
                int start = content.indexOf(term.text(), from);
                if (start < 0) {
                    break;
                }
                int end = start + term.text().length();
                if (isFree(masked, start, end)) {
                    Arrays.fill(masked, start, end, true);
                    if (term.report()) {
                        hits.add(new Hit(start, end, term.text(), term.entry().getId(),
                                term.canonical(), term.kind(), term.handling()));
                    }
                }
                from = start + 1;
            }
        }

        hits.sort(Comparator.comparingInt(Hit::start));
        return hits;
    }

    private static List<Term> collectTerms(List<GlossaryEntry> entries) {
        List<Term> terms = new ArrayList<>();
        for (GlossaryEntry entry : entries) {
            if (entry == null || entry.getCanonical() == null || entry.getCanonical().isBlank()) {
                continue;
            }
            String canonical = entry.getCanonical().trim();
            GlossaryKind kind = entry.getKind() == null ? GlossaryKind.OTHER : entry.getKind();
            terms.add(new Term(canonical, entry, canonical, kind, AliasHandling.VARIANT, false));

            for (GlossaryAlias alias : entry.getAliases()) {
                if (alias == null || alias.getAlias() == null) {
                    continue;
                }
                String text = alias.getAlias().trim();
                if (text.isEmpty() || text.equals(canonical)) {
                    continue;
                }
                AliasHandling handling = alias.getHandling() == null
                        ? AliasHandling.VARIANT : alias.getHandling();
                if (handling == AliasHandling.VARIANT && text.length() < 2) {
                    continue;
                }
                terms.add(new Term(text, entry, canonical, kind, handling, true));
            }
        }

        terms.sort(Comparator.comparingInt((Term term) -> term.text().length()).reversed()
                .thenComparing(term -> !term.report())
                .thenComparing(term -> term.entry().getId() == null ? Long.MAX_VALUE : term.entry().getId())
                .thenComparing(Term::text));
        return terms;
    }

    private static boolean isFree(boolean[] masked, int start, int end) {
        for (int i = start; i < end; i++) {
            if (masked[i]) {
                return false;
            }
        }
        return true;
    }

    private record Term(String text, GlossaryEntry entry, String canonical,
                        GlossaryKind kind, AliasHandling handling, boolean report) {
    }
}
