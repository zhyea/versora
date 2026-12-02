package com.versora.review;

import java.util.ArrayList;
import java.util.List;

/**
 * 把长章节切成带重叠的校对块。
 * <p>
 * 切点按「段落 → 换行 → 句末标点 → 硬切」四级回退，尽量避免把一句话劈成两半；
 * 相邻块保留 overlap 字符，让跨越边界的那处错误至少有一次被完整看到。
 * 所有 start/end 都是全文 UTF-16 坐标，定位时据此限定搜索窗口。
 */
public final class ChapterChunker {

    /**
     * 单块。start/end 为全文坐标，text 就是 [start, end) 的原文。
     */
    public record Chunk(int index, int start, int end, String text) {
    }

    /** 切点至少要落到块长的这个比例之后，防止为凑边界把块切得稀碎。 */
    private static final double MIN_FILL_RATIO = 0.6;

    private static final String PARAGRAPH_BREAK = "\n\n";
    private static final String LINE_BREAK = "\n";
    private static final String SENTENCE_END = "。！？…；!?;”’》】)";

    private ChapterChunker() {
    }

    public static List<Chunk> split(String content, int chunkChars, int overlap, int maxChunks) {
        List<Chunk> chunks = new ArrayList<>();
        if (content == null || content.isEmpty()) {
            return chunks;
        }

        int limit = Math.max(1, chunkChars);
        int length = content.length();
        if (length <= limit) {
            chunks.add(new Chunk(0, 0, length, content));
            return chunks;
        }

        int keep = Math.max(0, Math.min(overlap, limit - 1));
        int cap = Math.max(1, maxChunks);

        int start = 0;
        int index = 0;
        while (start < length && chunks.size() < cap) {
            int hardEnd = Math.min(start + limit, length);
            int end = hardEnd >= length ? length : alignBoundary(content, start, hardEnd);
            chunks.add(new Chunk(index++, start, end, content.substring(start, end)));
            if (end >= length) {
                break;
            }
            // 下一块从 end 往回让出 keep 个字符，形成重叠区
            int next = Math.max(end - keep, start + 1);
            start = alignStart(content, next, length);
        }
        return chunks;
    }

    /**
     * 在 [start, hardEnd] 里找一个语义完整的切点；找不到就硬切。
     */
    private static int alignBoundary(String content, int start, int hardEnd) {
        int minEnd = start + Math.max(1, (int) ((hardEnd - start) * MIN_FILL_RATIO));

        int cut = lastBreak(content, PARAGRAPH_BREAK, minEnd, hardEnd);
        if (cut < 0) {
            cut = lastBreak(content, LINE_BREAK, minEnd, hardEnd);
        }
        if (cut < 0) {
            cut = lastSentenceEnd(content, minEnd, hardEnd);
        }
        if (cut < 0) {
            cut = hardEnd;
        }

        // 切点落在代理对中间时退一位，否则 substring 会留下半个字符。
        // 硬切分支（cut == hardEnd）同样要检查，否则 bug 正好藏在这里。
        if (cut < content.length() && Character.isLowSurrogate(content.charAt(cut))) {
            cut -= 1;
        }
        return cut > start ? cut : hardEnd;
    }

    private static int lastBreak(String content, String mark, int minEnd, int hardEnd) {
        int at = content.lastIndexOf(mark, hardEnd);
        if (at < minEnd) {
            return -1;
        }
        return Math.min(at + mark.length(), content.length());
    }

    private static int lastSentenceEnd(String content, int minEnd, int hardEnd) {
        for (int i = hardEnd - 1; i >= minEnd; i--) {
            if (SENTENCE_END.indexOf(content.charAt(i)) >= 0) {
                return i + 1;
            }
        }
        return -1;
    }

    private static int alignStart(String content, int start, int length) {
        if (start <= 0) {
            return 0;
        }
        if (start >= length) {
            return length;
        }
        return Character.isLowSurrogate(content.charAt(start)) ? start - 1 : start;
    }
}
