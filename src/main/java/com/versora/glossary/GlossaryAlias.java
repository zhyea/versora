package com.versora.glossary;

import java.time.LocalDateTime;

/**
 * 标准名的一条别名。handling 决定它是「错写」还是「合法称呼」。
 */
public class GlossaryAlias {

    private Long id;
    private Long entryId;
    private String alias;
    private AliasHandling handling;
    private LocalDateTime createdAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getEntryId() {
        return entryId;
    }

    public void setEntryId(Long entryId) {
        this.entryId = entryId;
    }

    public String getAlias() {
        return alias;
    }

    public void setAlias(String alias) {
        this.alias = alias;
    }

    public AliasHandling getHandling() {
        return handling;
    }

    public void setHandling(AliasHandling handling) {
        this.handling = handling;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }
}
