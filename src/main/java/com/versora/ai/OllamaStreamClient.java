package com.versora.ai;

import com.versora.common.BusinessException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import tools.jackson.databind.JsonNode;

import java.net.URI;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Ollama 原生 /api/chat 流式客户端。
 * <p>
 * 不用 Spring AI 的 OllamaChatModel：思考阶段 content 为空、文本在 message.thinking，
 * 上层封装在流式路径会丢掉这一段。直接读原始 NDJSON 最稳。
 */
@Service
public class OllamaStreamClient implements AiStreamClient {

    private static final Logger log = LoggerFactory.getLogger(OllamaStreamClient.class);

    @Override
    public Flux<StreamChunk> stream(AiProviderConfig config, String systemPrompt, String userPrompt) {
        String url = AiEndpoints.chat(AiProvider.OLLAMA, config.getBaseUrl());

        Map<String, Object> options = new LinkedHashMap<>();
        options.put("temperature", config.getTemperature());
        options.put("num_ctx", config.getNumCtx());

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", config.getModel());
        body.put("messages", List.of(
                Map.of("role", "system", "content", systemPrompt),
                Map.of("role", "user", "content", userPrompt)));
        body.put("stream", true);
        body.put("think", config.isThinking());
        body.put("options", options);

        String payload;
        try {
            payload = AiHttpStream.MAPPER.writeValueAsString(body);
        } catch (Exception e) {
            return Flux.error(new BusinessException("构造 Ollama 请求失败：" + e.getMessage()));
        }

        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .header("Content-Type", "application/json")
                .header("Accept", "application/x-ndjson")
                .POST(HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8))
                .build();

        log.debug("ollama stream: url={}, model={}, think={}", url, config.getModel(), config.isThinking());
        return AiHttpStream.stream(request, new Parser());
    }

    /**
     * Ollama 每行一个 JSON；thinking / content 都是增量，但为兼容累积式实现仍做一次折算。
     */
    static final class Parser implements AiHttpStream.LineParser {

        private final StringBuilder sentThinking = new StringBuilder();
        private final StringBuilder sentContent = new StringBuilder();

        @Override
        public List<StreamChunk> parse(String line) throws Exception {
            if (line == null || line.isBlank()) {
                return List.of();
            }
            JsonNode root = AiHttpStream.MAPPER.readTree(line);
            JsonNode error = root.get("error");
            if (error != null && !error.isNull()) {
                String message = error.isString() ? error.asString() : error.path("message").asString("");
                throw new BusinessException("Ollama 返回错误：" + (message.isBlank() ? "未知错误" : message));
            }
            JsonNode message = root.get("message");
            if (message == null || message.isNull()) {
                return List.of();
            }
            List<StreamChunk> chunks = new ArrayList<>(2);
            append(chunks, message, "thinking", sentThinking, true);
            append(chunks, message, "content", sentContent, false);
            return chunks;
        }

        private static void append(List<StreamChunk> chunks, JsonNode message, String field,
                                   StringBuilder sent, boolean thinking) {
            JsonNode value = message.get(field);
            if (value == null || value.isNull()) {
                return;
            }
            String current = value.asString("");
            if (current.isEmpty()) {
                return;
            }
            String delta = AiStreamClient.deltaOf(sent.toString(), current);
            if (delta.isEmpty()) {
                return;
            }
            sent.append(delta);
            chunks.add(thinking ? StreamChunk.thinking(delta) : StreamChunk.content(delta));
        }
    }
}
