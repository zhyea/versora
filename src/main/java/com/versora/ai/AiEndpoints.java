package com.versora.ai;

import com.versora.common.BusinessException;

import java.net.URI;

/**
 * 供应商端点推导。用户可以只填域名，也可以填到 /v1；这里统一补全。
 */
final class AiEndpoints {

    private AiEndpoints() {
    }

    static String chat(AiProvider provider, String baseUrl) {
        String base = trimBase(baseUrl);
        if (provider == AiProvider.OLLAMA) {
            return base + "/api/chat";
        }
        if (base.endsWith("/chat/completions")) {
            return base;
        }
        return hasPath(base) ? base + "/chat/completions" : base + "/v1/chat/completions";
    }

    static String models(AiProvider provider, String baseUrl) {
        String base = trimBase(baseUrl);
        if (provider == AiProvider.OLLAMA) {
            return base + "/api/tags";
        }
        if (base.endsWith("/models")) {
            return base;
        }
        return hasPath(base) ? base + "/models" : base + "/v1/models";
    }

    static String trimBase(String baseUrl) {
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new BusinessException("服务地址不能为空");
        }
        String base = baseUrl.trim();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        if (base.isEmpty()) {
            throw new BusinessException("服务地址不能为空");
        }
        return base;
    }

    /**
     * 根域名（无路径）按各家约定补 /v1；已带路径的（/v1、/api/paas/v4、/compatible-mode/v1）只补端点。
     */
    private static boolean hasPath(String base) {
        try {
            String path = URI.create(base).getRawPath();
            return path != null && !path.isEmpty() && !"/".equals(path);
        } catch (IllegalArgumentException e) {
            throw new BusinessException("服务地址格式不正确：" + base);
        }
    }
}
