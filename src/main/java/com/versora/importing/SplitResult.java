package com.versora.importing;

import java.util.List;

/**
 * @param autoSplit          是否因未识别到标题而走了字数兜底切分
 * @param droppedPrefaceChars 首个标题之前被判定为书名页/版权页而跳过的字数
 */
public record SplitResult(List<SplitChapter> chapters, boolean autoSplit, int droppedPrefaceChars) {
}
