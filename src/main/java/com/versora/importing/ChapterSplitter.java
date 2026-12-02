package com.versora.importing;

import com.versora.common.TextMetrics;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 书稿拆章：按标题行切分，超长章节按行二次切分；整篇无标题时按字数兜底切分。
 */
public final class ChapterSplitter {

    public static final Pattern DEFAULT_HEADING_PATTERN = Pattern.compile(
            "^\\s*(?:"
                    + "第\\s*[0-9０-９零〇一二三四五六七八九十百千万两]+\\s*[章节回卷篇部集]"
                    + "|Chapter\\s+[0-9IVXLCivxlc]+"
                    + "|序章|序言|自序|楔子|引子|前言|后记|尾声|终章|结局|番外|附录"
                    + ")\\s*[：:.、·\\-—]?\\s*[^\\n]{0,40}$");

    private static final Pattern MD_PREFIX = Pattern.compile("^#{1,6}\\s+");
    private static final int MAX_HEADING_LENGTH = 60;
    private static final int MAX_TITLE_LENGTH = 200;

    private ChapterSplitter() {
    }

    public static SplitResult split(String text, SplitOptions options) {
        String normalized = normalize(text);
        if (normalized.isBlank()) {
            return new SplitResult(List.of(), false, 0);
        }

        Context context = new Context();
        StringBuilder buffer = new StringBuilder();
        String currentTitle = null;

        String[] lines = normalized.split("\n", -1);
        if (!hasAnyHeading(lines, options.headingPattern())) {
            List<SplitChapter> auto = splitByLength(normalized, options.maxChars());
            return new SplitResult(auto, true, 0);
        }

        for (String line : lines) {
            String trimmed = line.strip();
            if (isHeading(trimmed, options.headingPattern())) {
                flush(context, currentTitle, buffer);
                currentTitle = cleanTitle(trimmed);
            } else {
                buffer.append(line).append('\n');
            }
        }
        flush(context, currentTitle, buffer);

        List<SplitChapter> expanded = expandOversized(context.chapters, options.maxChars());
        return new SplitResult(expanded, false, context.droppedChars);
    }

    private static boolean hasAnyHeading(String[] lines, Pattern pattern) {
        for (String line : lines) {
            if (isHeading(line.strip(), pattern)) {
                return true;
            }
        }
        return false;
    }

    private static void flush(Context context, String title, StringBuilder buffer) {
        String content = buffer.toString().strip();
        buffer.setLength(0);
        if (content.isEmpty()) {
            return;
        }
        String resolved = title;
        if (resolved == null) {
            // 首个标题之前的内容：够长才当"前言"，否则视为书名页/版权信息丢弃
            if (TextMetrics.countChars(content) < SplitOptions.MIN_PREFACE_CHARS) {
                context.droppedChars += TextMetrics.countChars(content);
                return;
            }
            resolved = "前言";
        }
        context.chapters.add(new SplitChapter(resolved, content));
    }

    private static final class Context {
        private final List<SplitChapter> chapters = new ArrayList<>();
        private int droppedChars;
    }

    private static boolean isHeading(String line, Pattern pattern) {
        if (line.isEmpty() || line.length() > MAX_HEADING_LENGTH) {
            return false;
        }
        String candidate = MD_PREFIX.matcher(line).replaceFirst("").strip();
        if (candidate.isEmpty()) {
            return false;
        }
        return pattern.matcher(candidate).matches();
    }

    private static String cleanTitle(String line) {
        String candidate = MD_PREFIX.matcher(line).replaceFirst("").strip()
                .replaceAll("\\s{2,}", " ");
        return candidate.length() > MAX_TITLE_LENGTH ? candidate.substring(0, MAX_TITLE_LENGTH) : candidate;
    }

    private static List<SplitChapter> expandOversized(List<SplitChapter> chapters, int maxChars) {
        List<SplitChapter> result = new ArrayList<>();
        for (SplitChapter chapter : chapters) {
            if (TextMetrics.countChars(chapter.content()) <= maxChars) {
                result.add(chapter);
                continue;
            }
            List<String> parts = chunkByLines(chapter.content(), maxChars);
            if (parts.size() <= 1) {
                result.add(chapter);
                continue;
            }
            for (int i = 0; i < parts.size(); i++) {
                String title = i == 0 ? chapter.title() : chapter.title() + "（" + (i + 1) + "）";
                result.add(new SplitChapter(title, parts.get(i)));
            }
        }
        return result;
    }

    private static List<SplitChapter> splitByLength(String text, int maxChars) {
        List<String> parts = chunkByLines(text, maxChars);
        List<SplitChapter> chapters = new ArrayList<>(parts.size());
        for (int i = 0; i < parts.size(); i++) {
            chapters.add(new SplitChapter("第 " + (i + 1) + " 节", parts.get(i)));
        }
        return chapters;
    }

    /**
     * 按行累加到接近上限，单行超长时按码点硬切，避免切断代理对。
     */
    private static List<String> chunkByLines(String content, int maxChars) {
        List<String> chunks = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        int currentChars = 0;

        for (String line : content.split("\n", -1)) {
            int lineChars = TextMetrics.countChars(line);
            if (lineChars > maxChars) {
                if (currentChars > 0) {
                    chunks.add(current.toString().strip());
                    current.setLength(0);
                    currentChars = 0;
                }
                chunks.addAll(hardWrap(line, maxChars));
                continue;
            }
            if (currentChars > 0 && currentChars + lineChars > maxChars) {
                chunks.add(current.toString().strip());
                current.setLength(0);
                currentChars = 0;
            }
            current.append(line).append('\n');
            currentChars += lineChars;
        }
        if (currentChars > 0) {
            chunks.add(current.toString().strip());
        }
        chunks.removeIf(String::isBlank);
        return chunks;
    }

    private static List<String> hardWrap(String line, int maxChars) {
        List<String> pieces = new ArrayList<>();
        int[] codePoints = line.codePoints().toArray();
        int from = 0;
        while (from < codePoints.length) {
            int to = Math.min(codePoints.length, from + maxChars);
            String piece = new String(codePoints, from, to - from).strip();
            if (!piece.isEmpty()) {
                pieces.add(piece);
            }
            from = to;
        }
        return pieces;
    }

    private static String normalize(String text) {
        return text.replace("\r\n", "\n").replace('\r', '\n');
    }
}
