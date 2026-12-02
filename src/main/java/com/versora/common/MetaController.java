package com.versora.common;

import com.versora.ai.AiProviderConfig;
import com.versora.ai.AiProviderConfigService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/meta")
public class MetaController {

    private final AiProviderConfigService configService;
    private final String version;

    public MetaController(AiProviderConfigService configService,
                          @Value("${versora.version:0.1.0}") String version) {
        this.configService = configService;
        this.version = version;
    }

    @GetMapping
    public ApiResponse<MetaDto> get() {
        AiProviderConfig config = configService.current();
        return ApiResponse.ok(new MetaDto(
                config.getModel(),
                config.getProvider().name(),
                config.getProvider().label(),
                version));
    }

    public record MetaDto(String model, String provider, String providerLabel, String version) {
    }
}
