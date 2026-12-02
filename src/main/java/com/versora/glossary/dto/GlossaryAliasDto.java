package com.versora.glossary.dto;

public record GlossaryAliasDto(
        Long id,
        String alias,
        String handling,
        String handlingLabel
) {
}
