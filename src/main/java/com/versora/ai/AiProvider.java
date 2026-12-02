package com.versora.ai;

import com.versora.common.BusinessException;

/**
 * 支持的模型供应商协议。
 * <p>
 * OLLAMA 走 Ollama 原生 /api/chat（能拿到 message.thinking）；
 * OPENAI_COMPATIBLE 走 OpenAI /v1/chat/completions 协议，覆盖 OpenAI、DeepSeek、
 * Moonshot、百炼、智谱、vLLM、LM Studio 等服务。
 */
public enum AiProvider {

    OLLAMA("Ollama"),
    OPENAI_COMPATIBLE("OpenAI 兼容");

    private final String label;

    AiProvider(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public static AiProvider fromCode(String code) {
        if (code == null || code.isBlank()) {
            return OLLAMA;
        }
        for (AiProvider provider : values()) {
            if (provider.name().equalsIgnoreCase(code.trim())) {
                return provider;
            }
        }
        throw new BusinessException("不支持的模型供应商：" + code);
    }
}
