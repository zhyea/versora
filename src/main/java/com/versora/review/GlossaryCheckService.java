package com.versora.review;

import com.versora.glossary.AliasHandling;
import com.versora.glossary.GlossaryEntry;
import com.versora.glossary.GlossaryScanner;
import com.versora.glossary.GlossaryService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 词典扫描落库。单独成 bean 有两个原因：
 * 一是有自己的事务边界（同类内部调用 @Transactional 不走代理，删了旧的却没插入新的就麻烦了）；
 * 二是让「校对」和「只跑词典」共用同一条写入路径，不出现两套逻辑各写一半。
 */
@Service
public class GlossaryCheckService {

    private final GlossaryService glossaryService;
    private final ChapterIssueMapper issueMapper;

    public GlossaryCheckService(GlossaryService glossaryService, ChapterIssueMapper issueMapper) {
        this.glossaryService = glossaryService;
        this.issueMapper = issueMapper;
    }

    /**
     * 扫描本章并按词典落库，返回新增的意见条数。
     * 词典为空、正文为空都返回 0 而不是抛错——校对流程不该因为没建词典就中断。
     */
    @Transactional
    public int scan(Long chapterId, Long bookId, String content) {
        if (content == null || content.isBlank()) {
            return 0;
        }
        List<GlossaryEntry> entries = glossaryService.list(bookId);
        if (entries.isEmpty()) {
            return 0;
        }

        List<GlossaryScanner.Hit> hits = GlossaryScanner.scan(content, entries).stream()
                .filter(hit -> hit.handling() == AliasHandling.VARIANT)
                .toList();

        // 同一处已经被采纳或忽略过的，本轮不再重复报，避免反复打扰
        Set<String> settled = new HashSet<>();
        for (ChapterIssue issue : issueMapper.findByChapterId(chapterId)) {
            if (issue.getSource() == IssueSource.GLOSSARY
                    && (issue.getStatus() == ChapterIssueStatus.APPLIED
                    || issue.getStatus() == ChapterIssueStatus.IGNORED)) {
                settled.add(occurrenceKey(issue.getStartOffset(), issue.getEndOffset(), issue.getQuote()));
            }
        }

        issueMapper.deleteUnresolved(chapterId, IssueSource.GLOSSARY.name());
        int inserted = 0;
        for (GlossaryScanner.Hit hit : hits) {
            if (settled.contains(occurrenceKey(hit.start(), hit.end(), hit.text()))) {
                continue;
            }
            ChapterIssue issue = new ChapterIssue();
            issue.setChapterId(chapterId);
            issue.setQuote(hit.text());
            issue.setStartOffset(hit.start());
            issue.setEndOffset(hit.end());
            issue.setCategory(IssueCategory.TERM);
            issue.setSeverity(IssueSeverity.MEDIUM);
            issue.setSuggestion(hit.canonical());
            issue.setReason("应与词典统一为「" + hit.canonical() + "」（" + hit.kind().label() + "）");
            issue.setStatus(ChapterIssueStatus.OPEN);
            issue.setSource(IssueSource.GLOSSARY);
            issueMapper.insert(issue);
            inserted++;
        }
        return inserted;
    }

    private static String occurrenceKey(int start, int end, String quote) {
        return start + ":" + end + ":" + (quote == null ? "" : quote);
    }
}
