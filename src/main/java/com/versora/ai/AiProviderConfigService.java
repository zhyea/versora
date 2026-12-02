package com.versora.ai;

import com.versora.ai.dto.AiSettingsDto;
import com.versora.ai.dto.AiSettingsSaveDto;
import com.versora.common.BusinessException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.URI;

/**
 * 模型供应商配置的读写。
 * <p>
 * 单行表（id=1），首次启动用 application.yml 里的 Ollama 默认值播种，之后以抽屉保存的值为准。
 * 配置在内存里缓存一份，保存时整体替换；流式请求使用启动瞬间的快照，不会中途换模型。
 */
@Service
public class AiProviderConfigService {

    private static final Logger log = LoggerFactory.getLogger(AiProviderConfigService.class);
    private static final int SETTING_ID = 1;
    private static final int MAX_BASE_URL = 500;
    private static final int MAX_MODEL = 200;
    private static final int MAX_API_KEY = 1000;
    private static final int MIN_NUM_CTX = 512;
    private static final int MAX_NUM_CTX = 1_048_576;

    private final AiProviderConfigMapper mapper;
    private final String defaultBaseUrl;
    private final String defaultModel;
    private final double defaultTemperature;
    private final int defaultNumCtx;
    private final boolean defaultThinking;

    private volatile AiProviderConfig cache;

    public AiProviderConfigService(AiProviderConfigMapper mapper,
                                   @Value("${spring.ai.ollama.base-url:http://localhost:11434}") String defaultBaseUrl,
                                   @Value("${spring.ai.ollama.chat.model:qwen3.8:27b}") String defaultModel,
                                   @Value("${spring.ai.ollama.chat.temperature:0.7}") double defaultTemperature,
                                   @Value("${spring.ai.ollama.chat.num-ctx:32768}") int defaultNumCtx,
                                   @Value("${versora.ai.thinking:true}") boolean defaultThinking) {
        this.mapper = mapper;
        this.defaultBaseUrl = defaultBaseUrl;
        this.defaultModel = defaultModel;
        this.defaultTemperature = defaultTemperature;
        this.defaultNumCtx = defaultNumCtx;
        this.defaultThinking = defaultThinking;
    }

    public AiProviderConfig current() {
        AiProviderConfig snapshot = cache;
        if (snapshot != null) {
            return snapshot;
        }
        synchronized (this) {
            if (cache == null) {
                cache = loadOrSeed();
            }
            return cache;
        }
    }

    public AiSettingsDto view() {
        return toDto(current());
    }

    public AiSettingsDto save(AiSettingsSaveDto dto) {
        if (dto == null) {
            throw new BusinessException("配置不能为空");
        }
        AiProviderConfig current = current();
        AiProvider provider = AiProvider.fromCode(dto.provider());

        AiProviderConfig next = new AiProviderConfig();
        next.setId(SETTING_ID);
        next.setProvider(provider);
        next.setBaseUrl(normalizeBaseUrl(dto.baseUrl(), provider));
        next.setModel(normalizeModel(dto.model()));
        next.setTemperature(normalizeTemperature(dto.temperature(), current.getTemperature()));
        next.setNumCtx(normalizeNumCtx(dto.numCtx(), current.getNumCtx()));
        next.setThinking(dto.thinking() == null ? current.isThinking() : dto.thinking());
        next.setApiKey(resolveApiKey(dto, current));

        mapper.update(next);
        AiProviderConfig saved = mapper.find();
        if (saved == null) {
            throw new BusinessException("保存模型配置失败");
        }
        cache = saved;
        log.info("模型配置已更新：provider={}, model={}, baseUrl={}, thinking={}",
                saved.getProvider(), saved.getModel(), saved.getBaseUrl(), saved.isThinking());
        return toDto(saved);
    }

    /**
     * 拉取模型列表时的探测配置：优先用抽屉里尚未保存的值，其次回退到已保存的配置。
     */
    public AiProviderConfig probeConfig(AiProvider provider, String baseUrl, String apiKey) {
        AiProviderConfig current = current();
        AiProviderConfig probe = new AiProviderConfig();
        probe.setProvider(provider);

        if (baseUrl != null && !baseUrl.isBlank()) {
            probe.setBaseUrl(normalizeBaseUrl(baseUrl, provider));
        } else if (current.getProvider() == provider) {
            probe.setBaseUrl(current.getBaseUrl());
        } else if (provider == AiProvider.OLLAMA) {
            probe.setBaseUrl(defaultBaseUrl);
        } else {
            throw new BusinessException("请先填写服务地址");
        }

        boolean useNewKey = apiKey != null && !apiKey.isBlank();
        if (useNewKey) {
            probe.setApiKey(normalizeApiKey(apiKey));
        } else if (current.getProvider() == provider) {
            probe.setApiKey(current.getApiKey());
        }
        return probe;
    }

    private AiProviderConfig loadOrSeed() {
        AiProviderConfig found = mapper.find();
        if (found != null) {
            return found;
        }
        AiProviderConfig seed = new AiProviderConfig();
        seed.setId(SETTING_ID);
        seed.setProvider(AiProvider.OLLAMA);
        seed.setBaseUrl(defaultBaseUrl);
        seed.setModel(defaultModel);
        seed.setTemperature(defaultTemperature);
        seed.setNumCtx(defaultNumCtx);
        seed.setThinking(defaultThinking);
        mapper.insert(seed);
        log.info("已用 application.yml 默认值初始化模型配置：model={}", defaultModel);

        AiProviderConfig reloaded = mapper.find();
        return reloaded != null ? reloaded : seed;
    }

    private AiSettingsDto toDto(AiProviderConfig config) {
        return new AiSettingsDto(
                config.getProvider().name(),
                config.getProvider().label(),
                config.getBaseUrl(),
                config.getModel(),
                config.getTemperature(),
                config.getNumCtx(),
                config.isThinking(),
                config.getApiKey() != null && !config.getApiKey().isBlank(),
                config.getUpdatedAt());
    }

    private String normalizeBaseUrl(String raw, AiProvider provider) {
        String value = raw == null ? "" : raw.trim();
        if (value.isEmpty()) {
            if (provider == AiProvider.OLLAMA) {
                return trimTrailingSlash(defaultBaseUrl);
            }
            throw new BusinessException("请填写服务地址");
        }
        if (!value.startsWith("http://") && !value.startsWith("https://")) {
            throw new BusinessException("服务地址需以 http:// 或 https:// 开头");
        }
        if (value.length() > MAX_BASE_URL) {
            throw new BusinessException("服务地址过长");
        }
        try {
            URI.create(value);
        } catch (IllegalArgumentException e) {
            throw new BusinessException("服务地址格式不正确");
        }
        return trimTrailingSlash(value);
    }

    private static String trimTrailingSlash(String url) {
        String value = url.trim();
        while (value.endsWith("/")) {
            value = value.substring(0, value.length() - 1);
        }
        return value;
    }

    private static String normalizeModel(String raw) {
        String value = raw == null ? "" : raw.trim();
        if (value.isEmpty()) {
            throw new BusinessException("模型不能为空");
        }
        if (value.length() > MAX_MODEL) {
            throw new BusinessException("模型名过长");
        }
        return value;
    }

    private static double normalizeTemperature(Double raw, double fallback) {
        double value = raw == null ? fallback : raw;
        if (value < 0 || value > 2) {
            throw new BusinessException("温度需在 0 到 2 之间");
        }
        return value;
    }

    private static int normalizeNumCtx(Integer raw, int fallback) {
        int value = raw == null ? fallback : raw;
        if (value < MIN_NUM_CTX || value > MAX_NUM_CTX) {
            throw new BusinessException("上下文长度需在 " + MIN_NUM_CTX + " 到 " + MAX_NUM_CTX + " 之间");
        }
        return value;
    }

    private static String resolveApiKey(AiSettingsSaveDto dto, AiProviderConfig current) {
        if (Boolean.TRUE.equals(dto.clearApiKey())) {
            return null;
        }
        if (dto.apiKey() != null && !dto.apiKey().isBlank()) {
            return normalizeApiKey(dto.apiKey());
        }
        return current.getApiKey();
    }

    private static String normalizeApiKey(String raw) {
        String value = raw.trim();
        if (value.length() > MAX_API_KEY) {
            throw new BusinessException("API Key 过长");
        }
        return value;
    }
}
