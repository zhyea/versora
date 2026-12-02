package com.versora.review;

import com.versora.ai.AiEditingService;
import com.versora.ai.AiSettings;
import com.versora.book.Book;
import com.versora.book.BookService;
import com.versora.book.Chapter;
import com.versora.book.ChapterService;
import com.versora.book.dto.ChapterDto;
import com.versora.common.BusinessException;
import com.versora.common.TextMetrics;
import com.versora.review.dto.ChapterApplyResultDto;
import com.versora.review.dto.ChapterIssueDto;
import com.versora.review.dto.ChapterReviewDto;
import com.versora.review.dto.ReviewEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import reactor.core.Disposable;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

@Service
public class ChapterReviewService {

    private static final Logger log = LoggerFactory.getLogger(ChapterReviewService.class);
    private static final int PROGRESS_STEP = 300;

    private final ChapterService chapterService;
    private final BookService bookService;
    private final ChapterIssueMapper issueMapper;
    private final ChapterRevisionMapper revisionMapper;
    private final ChapterIssueMarker issueMarker;
    private final AiEditingService aiEditingService;
    private final AiSettings settings;

    public ChapterReviewService(ChapterService chapterService,
                                BookService bookService,
                                ChapterIssueMapper issueMapper,
                                ChapterRevisionMapper revisionMapper,
                                ChapterIssueMarker issueMarker,
                                AiEditingService aiEditingService,
                                AiSettings settings) {
        this.chapterService = chapterService;
        this.bookService = bookService;
        this.issueMapper = issueMapper;
        this.revisionMapper = revisionMapper;
        this.issueMarker = issueMarker;
        this.aiEditingService = aiEditingService;
        this.settings = settings;
    }

    public SseEmitter proofread(Long chapterId) {
        Chapter chapter = chapterService.requireChapter(chapterId);
        Book book = bookService.requireBook(chapter.getBookId());
        String content = safe(chapter.getContent());
        if (content.isBlank()) {
            throw new BusinessException("章节正文为空，无法校对");
        }

        String clipped = TextMetrics.truncate(content, settings.maxChapterChars());
        String systemPrompt = ProofreadPromptFactory.systemPrompt();
        String userPrompt = ProofreadPromptFactory.userPrompt(
                book, chapter, clipped, clipped.length() < content.length());

        SseEmitter emitter = new SseEmitter(settings.requestTimeoutMs());
        AtomicBoolean closed = new AtomicBoolean(false);
        AtomicReference<Disposable> subscription = new AtomicReference<>();
        StringBuilder answer = new StringBuilder();
        AtomicInteger sentProgress = new AtomicInteger(0);

        Runnable dispose = () -> {
            Disposable disposable = subscription.get();
            if (disposable != null && !disposable.isDisposed()) {
                disposable.dispose();
            }
        };

        emitter.onTimeout(() -> {
            closed.set(true);
            dispose.run();
            emitter.complete();
        });
        emitter.onError(error -> {
            closed.set(true);
            dispose.run();
        });

        subscription.set(aiEditingService.stream(systemPrompt, userPrompt).subscribe(
                chunk -> {
                    if (closed.get()) {
                        return;
                    }
                    if (chunk.isThinking()) {
                        if (!send(emitter, new ReviewEvent("thinking", chunk.text(), null))) {
                            closed.set(true);
                            dispose.run();
                        }
                        return;
                    }
                    answer.append(chunk.text());
                    if (answer.length() - sentProgress.get() >= PROGRESS_STEP) {
                        sentProgress.set(answer.length());
                        if (!send(emitter, new ReviewEvent("progress",
                                "已生成 " + answer.length() + " 字", null))) {
                            closed.set(true);
                            dispose.run();
                        }
                    }
                },
                error -> {
                    log.warn("校对模型调用失败: {}", error.toString());
                    if (!closed.get()) {
                        send(emitter, new ReviewEvent("error", friendlyMessage(error), null));
                    }
                    safeComplete(emitter);
                },
                () -> {
                    try {
                        int count = persist(chapter, content, answer.toString());
                        send(emitter, new ReviewEvent("done", "", count));
                    } catch (Exception e) {
                        log.error("保存校对结果失败", e);
                        send(emitter, new ReviewEvent("error", "校对结果保存失败：" + friendlyMessage(e), null));
                    } finally {
                        safeComplete(emitter);
                    }
                }
        ));

        return emitter;
    }

    /**
     * 落库前重新定位一遍：模型给的片段可能夹带空格或标点差异，不能直接按字符串长度算偏移。
     */
    int persist(Chapter chapter, String content, String raw) {
        List<ProofreadPayloadParser.ParsedIssue> parsed = ProofreadPayloadParser.parse(raw);
        List<ChapterIssue> existing = issueMapper.findByChapterId(chapter.getId());
        Set<String> settledQuotes = new HashSet<>();
        for (ChapterIssue issue : existing) {
            if (issue.getStatus() == ChapterIssueStatus.APPLIED
                    || issue.getStatus() == ChapterIssueStatus.IGNORED) {
                settledQuotes.add(squash(issue.getQuote()));
            }
        }

        issueMapper.deleteUnresolved(chapter.getId());
        if (parsed.isEmpty()) {
            return 0;
        }

        List<Located> located = new ArrayList<>();
        for (ProofreadPayloadParser.ParsedIssue item : parsed) {
            ChapterIssueLocator.Location location = ChapterIssueLocator.locate(content, item.quote());
            if (location.found()) {
                located.add(new Located(item, location));
            }
        }
        located.sort(Comparator.comparingInt((Located item) -> item.location().start())
                .thenComparingInt(item -> item.location().end()));

        int saved = 0;
        int coveredUntil = -1;
        Set<String> seen = new HashSet<>();
        for (Located item : located) {
            ChapterIssueLocator.Location location = item.location();
            String actual = location.slice(content);
            String key = squash(actual);
            if (actual.isBlank() || key.isEmpty() || seen.contains(key) || settledQuotes.contains(key)) {
                continue;
            }
            if (actual.length() > 400 || item.parsed().suggestion().length() > 2000) {
                continue;
            }
            // 意见区间重叠会让高亮错位，保留靠前的一条
            if (location.start() < coveredUntil) {
                continue;
            }

            ChapterIssue issue = new ChapterIssue();
            issue.setChapterId(chapter.getId());
            issue.setQuote(actual);
            issue.setStartOffset(location.start());
            issue.setEndOffset(location.end());
            issue.setCategory(item.parsed().category());
            issue.setSeverity(item.parsed().severity());
            issue.setSuggestion(item.parsed().suggestion());
            issue.setReason(shorten(item.parsed().reason(), 1000));
            issue.setStatus(ChapterIssueStatus.OPEN);
            issueMapper.insert(issue);

            seen.add(key);
            coveredUntil = location.end();
            saved++;
        }
        return saved;
    }

    public ChapterReviewDto review(Long chapterId) {
        List<ChapterIssueDto> issues = issueMapper.findByChapterId(chapterId).stream()
                .map(ChapterReviewService::toDto)
                .toList();
        int open = 0;
        int handled = 0;
        for (ChapterIssueDto issue : issues) {
            if (ChapterIssueStatus.OPEN.name().equals(issue.status())) {
                open++;
            } else if (!ChapterIssueStatus.STALE.name().equals(issue.status())) {
                handled++;
            }
        }
        return new ChapterReviewDto(issues, revisionMapper.countByChapterId(chapterId) > 0, open, handled);
    }

    @Transactional
    public ChapterApplyResultDto apply(Long issueId) {
        ChapterIssue issue = requireIssue(issueId);
        if (issue.getStatus() == ChapterIssueStatus.APPLIED) {
            throw new BusinessException("这条意见已经采纳过了");
        }
        if (issue.getSuggestion() == null || issue.getSuggestion().isBlank()) {
            throw new BusinessException("这条意见没有给出修改文本，无法采纳");
        }

        Chapter chapter = chapterService.requireChapter(issue.getChapterId());
        String content = safe(chapter.getContent());
        ChapterIssueLocator.Location location = resolve(issue, content);
        if (!location.found()) {
            issueMarker.markStale(issue.getId());
            throw new BusinessException(409, "正文已改动，找不到「" + shortQuote(issue.getQuote()) + "」，请重新校对");
        }

        String updatedContent = content.substring(0, location.start())
                + issue.getSuggestion()
                + content.substring(location.end());

        ChapterRevision revision = new ChapterRevision();
        revision.setChapterId(chapter.getId());
        revision.setContentBefore(content);
        revision.setContentAfter(updatedContent);
        revision.setSource("PROOFREAD");
        revision.setIssueId(issue.getId());
        revisionMapper.insert(revision);

        ChapterDto updated = chapterService.updateContent(chapter.getId(), updatedContent);
        issueMapper.updateStatus(issue.getId(), ChapterIssueStatus.APPLIED.name());
        relocateOpenIssues(chapter.getId(), updatedContent, issue.getId());

        return new ChapterApplyResultDto(updated, review(chapter.getId()));
    }

    /**
     * 只允许 IGNORED / OPEN 两个方向：采纳与失效由 apply / relocate 自己维护。
     */
    @Transactional
    public ChapterReviewDto changeStatus(Long issueId, String statusCode) {
        ChapterIssueStatus target = ChapterIssueStatus.fromCode(statusCode);
        if (target != ChapterIssueStatus.OPEN && target != ChapterIssueStatus.IGNORED) {
            throw new BusinessException("不支持把意见状态改成 " + statusCode);
        }
        ChapterIssue issue = requireIssue(issueId);
        if (issue.getStatus() == ChapterIssueStatus.APPLIED) {
            throw new BusinessException("已采纳的意见不能改状态，请用撤销");
        }

        if (target == ChapterIssueStatus.OPEN) {
            Chapter chapter = chapterService.requireChapter(issue.getChapterId());
            ChapterIssueLocator.Location location = ChapterIssueLocator.locate(
                    safe(chapter.getContent()), issue.getQuote());
            if (!location.found()) {
                issueMarker.markStale(issueId);
                throw new BusinessException(409, "正文已改动，找不到原文片段，无法重新打开");
            }
            issueMapper.updateOffsets(issueId, location.start(), location.end(),
                    location.slice(safe(chapter.getContent())));
        }
        issueMapper.updateStatus(issueId, target.name());
        return review(issue.getChapterId());
    }

    @Transactional
    public ChapterApplyResultDto undo(Long chapterId) {
        ChapterRevision revision = revisionMapper.findLatestByChapterId(chapterId);
        if (revision == null) {
            throw new BusinessException(409, "没有可撤销的采纳记录");
        }
        Chapter chapter = chapterService.requireChapter(chapterId);
        String current = safe(chapter.getContent());
        if (!current.equals(safe(revision.getContentAfter()))) {
            throw new BusinessException(409, "正文在采纳后又被修改，无法撤销");
        }

        String restored = safe(revision.getContentBefore());
        ChapterDto updated = chapterService.updateContent(chapterId, restored);
        revisionMapper.deleteById(revision.getId());
        if (revision.getIssueId() != null) {
            issueMapper.updateStatus(revision.getIssueId(), ChapterIssueStatus.OPEN.name());
        }
        relocateOpenIssues(chapterId, restored, null);
        return new ChapterApplyResultDto(updated, review(chapterId));
    }

    private void relocateOpenIssues(Long chapterId, String content, Long skipIssueId) {
        for (ChapterIssue other : issueMapper.findByChapterId(chapterId)) {
            if (other.getStatus() != ChapterIssueStatus.OPEN) {
                continue;
            }
            if (skipIssueId != null && skipIssueId.equals(other.getId())) {
                continue;
            }
            ChapterIssueLocator.Location location = ChapterIssueLocator.locate(content, other.getQuote());
            if (location.found()) {
                issueMapper.updateOffsets(other.getId(), location.start(), location.end(),
                        location.slice(content));
            } else {
                issueMapper.updateStatus(other.getId(), ChapterIssueStatus.STALE.name());
            }
        }
    }

    private ChapterIssueLocator.Location resolve(ChapterIssue issue, String content) {
        int start = issue.getStartOffset();
        int end = issue.getEndOffset();
        if (start >= 0 && end > start && end <= content.length()
                && content.substring(start, end).equals(issue.getQuote())) {
            return new ChapterIssueLocator.Location(start, end);
        }
        return ChapterIssueLocator.locate(content, issue.getQuote());
    }

    private ChapterIssue requireIssue(Long issueId) {
        ChapterIssue issue = issueMapper.findById(issueId);
        if (issue == null) {
            throw new BusinessException(404, "校对意见不存在：" + issueId);
        }
        return issue;
    }

    private static ChapterIssueDto toDto(ChapterIssue issue) {
        return new ChapterIssueDto(
                issue.getId(),
                issue.getChapterId(),
                issue.getQuote(),
                issue.getStartOffset(),
                issue.getEndOffset(),
                issue.getCategory() == null ? IssueCategory.OTHER.name() : issue.getCategory().name(),
                issue.getCategory() == null ? IssueCategory.OTHER.label() : issue.getCategory().label(),
                issue.getSeverity() == null ? IssueSeverity.MEDIUM.name() : issue.getSeverity().name(),
                issue.getSuggestion(),
                issue.getReason(),
                issue.getStatus() == null ? ChapterIssueStatus.OPEN.name() : issue.getStatus().name()
        );
    }

    private static boolean send(SseEmitter emitter, ReviewEvent event) {
        try {
            emitter.send(SseEmitter.event().data(event, MediaType.APPLICATION_JSON));
            return true;
        } catch (IOException | IllegalStateException e) {
            return false;
        }
    }

    private static void safeComplete(SseEmitter emitter) {
        try {
            emitter.complete();
        } catch (IllegalStateException ignored) {
            // 客户端已断开
        }
    }

    private static String friendlyMessage(Throwable error) {
        String message = error.getMessage();
        if (message == null || message.isBlank()) {
            message = error.getClass().getSimpleName();
        }
        return message.length() > 300 ? message.substring(0, 300) + "..." : message;
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    private static String squash(String value) {
        return value == null ? "" : value.replaceAll("\\s+", "");
    }

    private static String shorten(String value, int max) {
        if (value == null) {
            return "";
        }
        return value.length() <= max ? value : value.substring(0, max);
    }

    private static String shortQuote(String quote) {
        if (quote == null) {
            return "";
        }
        return quote.length() > 20 ? quote.substring(0, 20) + "…" : quote;
    }

    private record Located(ProofreadPayloadParser.ParsedIssue parsed,
                           ChapterIssueLocator.Location location) {
    }
}
