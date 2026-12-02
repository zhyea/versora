package com.versora.ai;

import com.versora.common.BusinessException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.FluxSink;
import reactor.core.scheduler.Schedulers;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 基于 JDK HttpClient 的行流式读取：Ollama 的 NDJSON 与 OpenAI 兼容服务的 SSE 共用。
 * <p>
 * 每次订阅在 boundedElastic 上打开一条独立连接；取消订阅时关闭响应流，避免线程悬挂。
 */
final class AiHttpStream {

    static final JsonMapper MAPPER = JsonMapper.builder().build();

    static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    /** 一行响应 → 0 到多个片段。 */
    interface LineParser {
        List<StreamChunk> parse(String line) throws Exception;
    }

    private AiHttpStream() {
    }

    static Flux<StreamChunk> stream(HttpRequest request, LineParser parser) {
        return Flux.<StreamChunk>create(sink -> {
            AtomicReference<InputStream> bodyRef = new AtomicReference<>();
            sink.onCancel(() -> closeQuietly(bodyRef.get()));
            try {
                HttpResponse<InputStream> response = HTTP.send(request, HttpResponse.BodyHandlers.ofInputStream());
                InputStream body = response.body();
                bodyRef.set(body);

                if (response.statusCode() < 200 || response.statusCode() >= 300) {
                    sink.error(new BusinessException(describeStatus(response.statusCode(), readSnippet(body))));
                    return;
                }

                BufferedReader reader = new BufferedReader(new InputStreamReader(body, StandardCharsets.UTF_8));
                String line;
                while ((line = reader.readLine()) != null) {
                    if (sink.isCancelled()) {
                        return;
                    }
                    for (StreamChunk chunk : parser.parse(line)) {
                        if (chunk.text() != null && !chunk.text().isEmpty()) {
                            sink.next(chunk);
                        }
                    }
                }
                sink.complete();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                if (!sink.isCancelled()) {
                    sink.error(new BusinessException("模型调用被中断"));
                }
            } catch (Exception e) {
                if (!sink.isCancelled()) {
                    sink.error(e);
                }
            } finally {
                closeQuietly(bodyRef.get());
            }
        }, FluxSink.OverflowStrategy.BUFFER).subscribeOn(Schedulers.boundedElastic());
    }

    static String describeStatus(int status, String body) {
        String detail = extractMessage(body);
        return detail.isBlank()
                ? "模型服务返回 HTTP " + status
                : "模型服务返回 HTTP " + status + "：" + detail;
    }

    static String extractMessage(String body) {
        if (body == null || body.isBlank()) {
            return "";
        }
        String text = body.trim();
        try {
            JsonNode root = MAPPER.readTree(text);
            JsonNode error = root.get("error");
            if (error != null && !error.isNull()) {
                if (error.isString()) {
                    return truncate(error.asString());
                }
                String message = error.path("message").asString("");
                if (!message.isBlank()) {
                    return truncate(message);
                }
            }
            String message = root.path("message").asString("");
            if (!message.isBlank()) {
                return truncate(message);
            }
        } catch (Exception ignored) {
            // 非 JSON 错误体，退回原始文本
        }
        return truncate(text.replaceAll("\\s+", " "));
    }

    private static String readSnippet(InputStream body) {
        try {
            byte[] bytes = body.readNBytes(8192);
            return new String(bytes, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    private static String truncate(String text) {
        return text.length() > 300 ? text.substring(0, 300) + "…" : text;
    }

    private static void closeQuietly(InputStream body) {
        if (body == null) {
            return;
        }
        try {
            body.close();
        } catch (Exception ignored) {
            // 关闭失败不影响主流程
        }
    }
}
