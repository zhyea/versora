package com.versora.ai;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;

/**
 * 模型调用的统一入口：按当前配置分发到 Ollama 原生协议或 OpenAI 兼容协议。
 * <p>
 * 两条链路都直接读原始流，保证 message.thinking / delta.reasoning_content 不被上层封装丢掉。
 */
@Service
public class AiEditingService {

    private static final Logger log = LoggerFactory.getLogger(AiEditingService.class);

    private final AiProviderConfigService configService;
    private final OllamaStreamClient ollamaStreamClient;
    private final OpenAiStreamClient openAiStreamClient;

    public AiEditingService(AiProviderConfigService configService,
                            OllamaStreamClient ollamaStreamClient,
                            OpenAiStreamClient openAiStreamClient) {
        this.configService = configService;
        this.ollamaStreamClient = ollamaStreamClient;
        this.openAiStreamClient = openAiStreamClient;
    }

    public Flux<StreamChunk> stream(String systemPrompt, String userPrompt) {
        AiProviderConfig config = configService.current();
        if (log.isDebugEnabled()) {
            log.debug("模型调用：provider={}, model={}, thinking={}",
                    config.getProvider(), config.getModel(), config.isThinking());
        }
        return switch (config.getProvider()) {
            case OLLAMA -> ollamaStreamClient.stream(config, systemPrompt, userPrompt);
            case OPENAI_COMPATIBLE -> openAiStreamClient.stream(config, systemPrompt, userPrompt);
        };
    }

    /**
     * 保留给单测：Ollama 可能返回累积全文，需要折算成增量。
     */
    static String deltaOf(String previous, String current) {
        return AiStreamClient.deltaOf(previous, current);
    }
}
