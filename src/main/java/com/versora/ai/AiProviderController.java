package com.versora.ai;

import com.versora.ai.dto.AiModelQueryDto;
import com.versora.ai.dto.AiSettingsDto;
import com.versora.ai.dto.AiSettingsSaveDto;
import com.versora.common.ApiResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/ai")
public class AiProviderController {

    private final AiProviderConfigService configService;
    private final AiModelDiscoveryService discoveryService;

    public AiProviderController(AiProviderConfigService configService,
                                AiModelDiscoveryService discoveryService) {
        this.configService = configService;
        this.discoveryService = discoveryService;
    }

    @GetMapping("/settings")
    public ApiResponse<AiSettingsDto> settings() {
        return ApiResponse.ok(configService.view());
    }

    @PutMapping("/settings")
    public ApiResponse<AiSettingsDto> save(@RequestBody AiSettingsSaveDto dto) {
        return ApiResponse.ok(configService.save(dto));
    }

    @PostMapping("/models")
    public ApiResponse<List<String>> models(@RequestBody(required = false) AiModelQueryDto dto) {
        AiProvider provider = AiProvider.fromCode(dto == null ? null : dto.provider());
        AiProviderConfig probe = configService.probeConfig(provider,
                dto == null ? null : dto.baseUrl(),
                dto == null ? null : dto.apiKey());
        return ApiResponse.ok(discoveryService.list(probe));
    }
}
