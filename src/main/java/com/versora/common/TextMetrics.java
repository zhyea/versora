package com.versora.common;

public final class TextMetrics {

    private TextMetrics() {
    }

    /**
     * 中文写作场景按非空白字符计数，避免按空格切词把中文算成一个词。
     */
    public static int countChars(String text) {
        if (text == null || text.isEmpty()) {
            return 0;
        }
        int count = 0;
        for (int i = 0; i < text.length(); i++) {
            if (!Character.isWhitespace(text.charAt(i))) {
                count++;
            }
        }
        return count;
    }

    public static String truncate(String text, int maxChars) {
        if (text == null || text.length() <= maxChars) {
            return text;
        }
        return text.substring(0, maxChars);
    }
}
