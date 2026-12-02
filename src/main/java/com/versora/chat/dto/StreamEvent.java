package com.versora.chat.dto;

/**
 * SSE 事件负载。
 * type: delta（增量文本）/ done（结束）/ error（失败）
 */
public record StreamEvent(String type, String text, Long sessionId, Long messageId) {
}
