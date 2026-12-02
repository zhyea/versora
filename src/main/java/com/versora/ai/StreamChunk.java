package com.versora.ai;

/**
 * 模型流式输出的一个片段：正文（content）或思考过程（thinking）。
 */
public record StreamChunk(String type, String text) {

    public static final String THINKING = "thinking";
    public static final String CONTENT = "content";

    public static StreamChunk thinking(String text) {
        return new StreamChunk(THINKING, text);
    }

    public static StreamChunk content(String text) {
        return new StreamChunk(CONTENT, text);
    }

    public boolean isThinking() {
        return THINKING.equals(type);
    }
}
