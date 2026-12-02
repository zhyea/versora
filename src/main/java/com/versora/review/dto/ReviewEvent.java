package com.versora.review.dto;

/**
 * 校对 SSE 事件。
 * type: thinking（思考增量）/ progress（已生成字数）/ done（完成，issueCount 为条数）/ error
 */
public record ReviewEvent(String type, String text, Integer issueCount) {
}
