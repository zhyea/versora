package com.versora.review;

import java.time.LocalDateTime;

/**
 * 一条合法用词。bookId 为 null 表示全书通用。
 */
public class ReviewWhitelistTerm {

    private Long id;
    private Long bookId;
    private String term;
    private WhitelistKind kind;
    private String note;
    private LocalDateTime createdAt;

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

    public String getTerm() {
        return term;
    }

    public void setTerm(String term) {
        this.term = term;
    }

    public WhitelistKind getKind() {
        return kind;
    }

    public void setKind(WhitelistKind kind) {
        this.kind = kind;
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
}
