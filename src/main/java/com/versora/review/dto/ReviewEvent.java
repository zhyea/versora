package com.versora.review.dto;

/**
 * 校对 SSE 事件。
 * <p>
 * type:
 * <ul>
 *   <li>{@code thinking} — 思考增量，text 为片段</li>
 *   <li>{@code progress} — 进度文案，chunk/total 表示当前块与总块数</li>
 *   <li>{@code done} — 完成，issueCount 为落库条数，failed 为失败块数</li>
 *   <li>{@code error} — 失败，text 为原因</li>
 * </ul>
 * failed &gt; 0 表示有块没跑成，结果是残缺的，前端不能当全量成功展示。
 */
public record ReviewEvent(String type, String text, Integer issueCount,
                          Integer chunk, Integer total, Integer failed) {

    public static ReviewEvent thinking(String text) {
        return new ReviewEvent("thinking", text, null, null, null, null);
    }

    public static ReviewEvent progress(String text, int chunk, int total) {
        return new ReviewEvent("progress", text, null, chunk, total, null);
    }

    public static ReviewEvent done(int issueCount, int failed) {
        return done(issueCount, failed, null);
    }

    /**
     * @param note 补充说明，例如「本章过长，仅校对前 N 块」；无补充时传 null
     */
    public static ReviewEvent done(int issueCount, int failed, String note) {
        return new ReviewEvent("done", note, issueCount, null, null, failed);
    }

    public static ReviewEvent error(String text) {
        return new ReviewEvent("error", text, null, null, null, null);
    }
}
