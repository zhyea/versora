package com.versora.glossary.dto;

import java.util.List;

/**
 * 新增 / 编辑词条。aliases 整体覆盖：改一条别名也是全量提交，避免前端维护差异。
 */
public record GlossarySaveDto(
        String kind,
        String canonical,
        String note,
        List<GlossaryAliasSaveDto> aliases
) {
}
