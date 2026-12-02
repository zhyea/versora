package com.versora.ai;

import java.util.List;

/**
 * 流式客户端统一入口：Ollama 原生协议与 OpenAI 兼容协议各一个实现。
 */
public interface AiStreamClient {

    reactor.core.publisher.Flux<StreamChunk> stream(AiProviderConfig config, String systemPrompt, String userPrompt);

    /**
     * 便于处理 Ollama 可能返回累积全文的实现：把「当前文本」折算成增量。
     */
    static String deltaOf(String previous, String current) {
        if (current == null || current.isEmpty()) {
            return "";
        }
        if (previous == null || previous.isEmpty()) {
            return current;
        }
        if (current.startsWith(previous)) {
            return current.substring(previous.length());
        }
        return current;
    }

    /**
     * 从候选字段里取第一个非空值。
     */
    static String firstText(List<String> candidates) {
        for (String candidate : candidates) {
            if (candidate != null && !candidate.isEmpty()) {
                return candidate;
            }
        }
        return "";
    }
}
