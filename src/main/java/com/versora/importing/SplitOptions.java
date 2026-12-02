package com.versora.importing;

import com.versora.common.BusinessException;

import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

public record SplitOptions(int maxChars, Pattern headingPattern) {

    public static final int DEFAULT_MAX_CHARS = 12000;
    public static final int MIN_CHAPTER_CHARS = 1;
    public static final int MIN_PREFACE_CHARS = 30;

    public static SplitOptions of(Integer maxChars, String customPattern) {
        int limit = maxChars == null ? DEFAULT_MAX_CHARS : maxChars;
        if (limit < 500) {
            throw new BusinessException("单章字数上限不能小于 500");
        }
        if (limit > 100_000) {
            throw new BusinessException("单章字数上限不能大于 100000");
        }
        if (customPattern == null || customPattern.isBlank()) {
            return new SplitOptions(limit, ChapterSplitter.DEFAULT_HEADING_PATTERN);
        }
        try {
            return new SplitOptions(limit, Pattern.compile(customPattern));
        } catch (PatternSyntaxException e) {
            throw new BusinessException("标题正则无效：" + e.getDescription());
        }
    }
}
