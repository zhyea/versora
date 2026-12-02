package com.versora.glossary.dto;

import java.util.List;

public record GlossaryEntryDto(
        Long id,
        String kind,
        String kindLabel,
        String canonical,
        String note,
        List<GlossaryAliasDto> aliases
) {
}
