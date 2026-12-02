package com.versora.ai;

import com.versora.common.BusinessException;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * 从供应商拉取可用模型：Ollama 用 /api/tags，OpenAI 兼容用 /models。
 */
@Service
public class AiModelDiscoveryService {

    private static final Duration TIMEOUT = Duration.ofSeconds(15);

    public List<String> list(AiProviderConfig config) {
        String url = AiEndpoints.models(config.getProvider(), config.getBaseUrl());

        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url))
                .timeout(TIMEOUT)
                .header("Accept", "application/json")
                .GET();
        if (config.getProvider() == AiProvider.OPENAI_COMPATIBLE
                && config.getApiKey() != null && !config.getApiKey().isBlank()) {
            builder.header("Authorization", "Bearer " + config.getApiKey().trim());
        }

        try {
            HttpResponse<String> response = AiHttpStream.HTTP.send(
                    builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new BusinessException(AiHttpStream.describeStatus(response.statusCode(), response.body()));
            }
            JsonNode root = AiHttpStream.MAPPER.readTree(response.body());
            return switch (config.getProvider()) {
                case OLLAMA -> names(root.path("models"), "name");
                case OPENAI_COMPATIBLE -> names(root.path("data"), "id");
            };
        } catch (BusinessException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BusinessException("拉取模型列表被中断");
        } catch (Exception e) {
            throw new BusinessException("拉取模型列表失败：" + friendly(e));
        }
    }

    private static List<String> names(JsonNode array, String field) {
        if (array == null || !array.isArray()) {
            return List.of();
        }
        LinkedHashSet<String> names = new LinkedHashSet<>();
        for (JsonNode item : array) {
            String name = item.path(field).asString("");
            if (!name.isBlank()) {
                names.add(name);
            }
        }
        List<String> result = new ArrayList<>(names);
        result.sort(String::compareToIgnoreCase);
        return result;
    }

    private static String friendly(Exception error) {
        String message = error.getMessage();
        return message == null || message.isBlank() ? error.getClass().getSimpleName() : message;
    }
}
