package com.versora.chat.dto;

/**
 * SSE 事件负载。
 * type: delta（正文增量）/ thinking（思考过程增量）/ done（结束）/ error（失败）
 */
public record StreamEvent(String type, String text, Long sessionId, Long messageId) {
}
