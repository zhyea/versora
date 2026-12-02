package com.versora.common;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/meta")
public class MetaController {

    private final String model;
    private final String version;

    public MetaController(@Value("${spring.ai.ollama.chat.model:unknown}") String model,
                          @Value("${versora.version:0.1.0}") String version) {
        this.model = model;
        this.version = version;
    }

    @GetMapping
    public ApiResponse<MetaDto> get() {
        return ApiResponse.ok(new MetaDto(model, version));
    }

    public record MetaDto(String model, String version) {
    }
}
