package com.versora.review;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 失败路径上的状态落库。
 * <p>
 * apply/changeStatus 抛 BusinessException 时当前事务会回滚，直接 updateStatus 会被一起回滚，
 * 所以「标记失效」必须走独立事务，才能让前端看到 STALE 而不是一直挂着一条无法定位的待处理意见。
 */
@Component
class ChapterIssueMarker {

    private final ChapterIssueMapper issueMapper;

    ChapterIssueMarker(ChapterIssueMapper issueMapper) {
        this.issueMapper = issueMapper;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markStale(Long issueId) {
        issueMapper.updateStatus(issueId, ChapterIssueStatus.STALE.name());
    }
}
