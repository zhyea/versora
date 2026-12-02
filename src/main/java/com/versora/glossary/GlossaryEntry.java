package com.versora.glossary;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 图书词典的一条标准名。aliases 不是表字段，由查询时按需装配。
 */
public class GlossaryEntry {

    private Long id;
    private Long bookId;
    private GlossaryKind kind;
    private String canonical;
    private String note;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    /** 非表字段：装配后的别名列表 */
    private List<GlossaryAlias> aliases = new ArrayList<>();

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getBookId() {
        return bookId;
    }

    public void setBookId(Long bookId) {
        this.bookId = bookId;
    }

    public GlossaryKind getKind() {
        return kind;
    }

    public void setKind(GlossaryKind kind) {
        this.kind = kind;
    }

    public String getCanonical() {
        return canonical;
    }

    public void setCanonical(String canonical) {
        this.canonical = canonical;
    }

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = note;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(LocalDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }

    public List<GlossaryAlias> getAliases() {
        return aliases;
    }

    public void setAliases(List<GlossaryAlias> aliases) {
        this.aliases = aliases == null ? new ArrayList<>() : aliases;
    }
}
