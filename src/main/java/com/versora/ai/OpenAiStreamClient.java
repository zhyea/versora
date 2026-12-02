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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * OpenAI 兼容 /chat/completions 流式客户端。
 * <p>
 * 覆盖 OpenAI、DeepSeek、Moonshot、阿里百炼兼容模式、智谱、vLLM、LM Studio 等。
 * 推理模型的思考文本按 {@code delta.reasoning_content}（DeepSeek）或
 * {@code delta.reasoning}（OpenRouter 等）透传，前端照旧显示在「思考过程」里。
 */
@Service
public class OpenAiStreamClient implements AiStreamClient {

    private static final Logger log = LoggerFactory.getLogger(OpenAiStreamClient.class);

    @Override
    public Flux<StreamChunk> stream(AiProviderConfig config, String systemPrompt, String userPrompt) {
        String url = AiEndpoints.chat(AiProvider.OPENAI_COMPATIBLE, config.getBaseUrl());

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", config.getModel());
        body.put("messages", List.of(
                Map.of("role", "system", "content", systemPrompt),
                Map.of("role", "user", "content", userPrompt)));
        body.put("stream", true);
        body.put("temperature", config.getTemperature());

        String payload;
        try {
            payload = AiHttpStream.MAPPER.writeValueAsString(body);
        } catch (Exception e) {
            return Flux.error(new BusinessException("构造模型请求失败：" + e.getMessage()));
        }

        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url))
                .header("Content-Type", "application/json")
                .header("Accept", "text/event-stream")
                .POST(HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8));
        if (config.getApiKey() != null && !config.getApiKey().isBlank()) {
            builder.header("Authorization", "Bearer " + config.getApiKey().trim());
        }

        log.debug("openai-compatible stream: url={}, model={}", url, config.getModel());
        Flux<StreamChunk> chunks = AiHttpStream.stream(builder.build(), new Parser());
        return config.isThinking() ? chunks : chunks.filter(chunk -> !chunk.isThinking());
    }

    /**
     * 解析 SSE：data 行可能是增量 JSON，也可能是 [DONE]；event/id/注释行忽略。
     */
    static final class Parser implements AiHttpStream.LineParser {

        @Override
        public List<StreamChunk> parse(String line) throws Exception {
            String data = dataOf(line);
            if (data.isEmpty() || "[DONE]".equals(data)) {
                return List.of();
            }
            JsonNode root = AiHttpStream.MAPPER.readTree(data);
            JsonNode error = root.get("error");
            if (error != null && !error.isNull()) {
                String message = error.isString() ? error.asString() : error.path("message").asString("");
                throw new BusinessException("模型服务返回错误：" + (message.isBlank() ? "未知错误" : message));
            }

            JsonNode choice = root.path("choices").path(0);
            JsonNode delta = choice.has("delta") ? choice.get("delta") : choice.path("message");
            if (delta == null || delta.isNull()) {
                return List.of();
            }

            List<StreamChunk> chunks = new ArrayList<>(2);
            String reasoning = AiStreamClient.firstText(List.of(
                    text(delta, "reasoning_content"),
                    text(delta, "reasoning"),
                    text(delta, "thinking")));
            if (!reasoning.isEmpty()) {
                chunks.add(StreamChunk.thinking(reasoning));
            }
            String content = text(delta, "content");
            if (!content.isEmpty()) {
                chunks.add(StreamChunk.content(content));
            }
            return chunks;
        }

        static String dataOf(String line) {
            if (line == null) {
                return "";
            }
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith(":")) {
                return "";
            }
            if (trimmed.startsWith("data:")) {
                return trimmed.substring(5).trim();
            }
            if (trimmed.startsWith("event:") || trimmed.startsWith("id:") || trimmed.startsWith("retry:")) {
                return "";
            }
            // 少数实现直接吐 JSON 行，兼容一下
            return trimmed.startsWith("{") ? trimmed : "";
        }

        private static String text(JsonNode node, String field) {
            JsonNode value = node.get(field);
            if (value == null || value.isNull() || value.isArray()) {
                return "";
            }
            return value.asString("");
        }
    }
}
