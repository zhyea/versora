package com.versora.review;

import com.versora.ai.AiEditingService;
import com.versora.ai.AiSettings;
import com.versora.ai.StreamChunk;
import com.versora.book.Book;
import com.versora.book.BookService;
import com.versora.book.Chapter;
import com.versora.book.ChapterService;
import com.versora.book.dto.ChapterDto;
import com.versora.common.BusinessException;
import com.versora.glossary.AliasHandling;
import com.versora.glossary.GlossaryEntry;
import com.versora.glossary.GlossaryPromptBuilder;
import com.versora.glossary.GlossaryScanner;
import com.versora.glossary.GlossaryService;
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
import reactor.core.publisher.Flux;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

@Service
public class ChapterReviewService {

    private static final Logger log = LoggerFactory.getLogger(ChapterReviewService.class);
    private static final int PROGRESS_STEP = 300;
    /** 分块串行跑，SSE 总超时按块数放大，再多留一点收尾余量。 */
    private static final long EMITTER_SLACK_MS = 30_000L;

    private final ChapterService chapterService;
    private final BookService bookService;
    private final GlossaryService glossaryService;
    private final ReviewWhitelistService whitelistService;
    private final ChapterIssueMapper issueMapper;
    private final ChapterRevisionMapper revisionMapper;
    private final ChapterIssueMarker issueMarker;
    private final AiEditingService aiEditingService;
    private final AiSettings settings;
    private final ReviewSettings reviewSettings;

    public ChapterReviewService(ChapterService chapterService,
                                BookService bookService,
                                GlossaryService glossaryService,
                                ReviewWhitelistService whitelistService,
                                ChapterIssueMapper issueMapper,
                                ChapterRevisionMapper revisionMapper,
                                ChapterIssueMarker issueMarker,
                                AiEditingService aiEditingService,
                                AiSettings settings,
                                ReviewSettings reviewSettings) {
        this.chapterService = chapterService;
        this.bookService = bookService;
        this.glossaryService = glossaryService;
        this.whitelistService = whitelistService;
        this.issueMapper = issueMapper;
        this.revisionMapper = revisionMapper;
        this.issueMarker = issueMarker;
        this.aiEditingService = aiEditingService;
        this.settings = settings;
        this.reviewSettings = reviewSettings;
    }

    /**
     * 整章校对。章节超过 chunk-chars 就切成带重叠的块串行跑，合并后再统一落库。
     * <p>
     * 之所以不逐块落库：去重、区间重叠丢弃、已忽略/已采纳屏蔽这三件事都在 {@link #persistSegments} 里，
     * 只有把所有块的结果拿到一起排序，才能保证同一处错报不会重复入库、高亮也不会重叠。
     * 代价是中途取消等于全丢——重新校对可以补，比留下半套错位的高亮好。
     */
    public SseEmitter proofread(Long chapterId) {
        Chapter chapter = chapterService.requireChapter(chapterId);
        Book book = bookService.requireBook(chapter.getBookId());
        String content = safe(chapter.getContent());
        if (content.isBlank()) {
            throw new BusinessException("章节正文为空，无法校对");
        }

        List<ChapterChunker.Chunk> plan = ChapterChunker.split(
                content, reviewSettings.chunkChars(), reviewSettings.chunkOverlap(), reviewSettings.maxChunks());
        boolean truncatedTail = plan.get(plan.size() - 1).end() < content.length();
        boolean multiChunk = plan.size() > 1;

        SseEmitter emitter = new SseEmitter(timeoutFor(plan.size()));
        AtomicBoolean closed = new AtomicBoolean(false);
        AtomicReference<Disposable> subscription = new AtomicReference<>();
        Map<Integer, List<ProofreadPayloadParser.ParsedIssue>> collected = new ConcurrentHashMap<>();
        AtomicInteger failedChunks = new AtomicInteger();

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

        List<GlossaryEntry> glossary = glossaryService.list(book.getId());
        // 白名单只在系统提示里提示一次；落库前的硬否决在 persistSegments 里按书重新读一遍
        String systemPrompt = ProofreadPromptFactory.systemPrompt(
                ReviewWhitelistService.promptBlock(whitelistService.listApplicable(book.getId())));

        Flux<StreamChunk> pipeline = Flux.fromIterable(plan).concatMap(chunk -> {
            if (closed.get()) {
                return Flux.empty();
            }
            int position = chunk.index() + 1;
            String prefix = multiChunk ? "第 " + position + "/" + plan.size() + " 块 · " : "";
            if (multiChunk) {
                send(emitter, ReviewEvent.thinking(
                        "\n\n—— 第 " + position + "/" + plan.size() + " 块 ——\n\n"));
            }
            send(emitter, ReviewEvent.progress(prefix + "开始校对", position, plan.size()));

            // 术语表按块重建：只把本块真的出现过的词条排在前面，长书也不会挤爆预算
            String glossaryBlock = GlossaryPromptBuilder.build(glossary, chunk.text());
            String userPrompt = ProofreadPromptFactory.userPrompt(
                    book, chapter, chunk.text(),
                    new ProofreadPromptFactory.ChunkContext(
                            chunk.index(), plan.size(), chunk.start(), chunk.end(), truncatedTail),
                    glossaryBlock);

            StringBuilder buffer = new StringBuilder();
            AtomicInteger sent = new AtomicInteger(0);

            return aiEditingService.stream(systemPrompt, userPrompt)
                    .doOnNext(item -> {
                        if (closed.get()) {
                            return;
                        }
                        if (item.isThinking()) {
                            if (!send(emitter, ReviewEvent.thinking(item.text()))) {
                                closed.set(true);
                                dispose.run();
                            }
                            return;
                        }
                        buffer.append(item.text());
                        if (buffer.length() - sent.get() >= PROGRESS_STEP) {
                            sent.set(buffer.length());
                            send(emitter, ReviewEvent.progress(
                                    prefix + "已生成 " + buffer.length() + " 字", position, plan.size()));
                        }
                    })
                    .doOnComplete(() -> collected.put(chunk.index(), ProofreadPayloadParser.parse(buffer.toString())))
                    // 单块失败不连坐：其余块照常跑，done 事件里用 failed 告知结果是残缺的
                    .onErrorResume(error -> {
                        failedChunks.incrementAndGet();
                        log.warn("第 {}/{} 块校对失败：{}", position, plan.size(), error.toString());
                        return Flux.empty();
                    });
        });

        subscription.set(pipeline.subscribe(
                ignored -> {
                },
                error -> {
                    log.warn("校对模型调用失败: {}", error.toString());
                    if (!closed.get()) {
                        send(emitter, ReviewEvent.error(friendlyMessage(error)));
                    }
                    safeComplete(emitter);
                },
                () -> {
                    if (closed.get()) {
                        safeComplete(emitter);
                        return;
                    }
                    try {
                        int count = persist(chapter, content, plan, collected);
                        String note = truncatedTail
                                ? "本章过长，仅校对前 " + plan.size() + " 块"
                                : null;
                        send(emitter, ReviewEvent.done(count, failedChunks.get(), note));
                    } catch (Exception e) {
                        log.error("保存校对结果失败", e);
                        send(emitter, ReviewEvent.error("校对结果保存失败：" + friendlyMessage(e)));
                    } finally {
                        safeComplete(emitter);
                    }
                }
        ));

        return emitter;
    }

    private long timeoutFor(int chunkCount) {
        long budget = (long) chunkCount * reviewSettings.chunkTimeoutMs() + EMITTER_SLACK_MS;
        return Math.max(settings.requestTimeoutMs(), budget);
    }

    /**
     * 单段入口：整章一次送的情况，等价于「一个覆盖全文的窗口」。
     */
    int persist(Chapter chapter, String content, String raw) {
        return persistSegments(chapter, content,
                List.of(new Segment(0, content.length(), ProofreadPayloadParser.parse(raw))));
    }

    /**
     * 分块入口：把每块的解析结果与它的定位窗口绑在一起。
     * 窗口外扩一个 overlap，保证跨块边界的片段也能落到正确位置。
     */
    int persist(Chapter chapter, String content, List<ChapterChunker.Chunk> plan,
                Map<Integer, List<ProofreadPayloadParser.ParsedIssue>> collected) {
        int overlap = reviewSettings.chunkOverlap();
        List<Segment> segments = new ArrayList<>(plan.size());
        for (ChapterChunker.Chunk chunk : plan) {
            List<ProofreadPayloadParser.ParsedIssue> issues = collected.get(chunk.index());
            if (issues == null || issues.isEmpty()) {
                continue;
            }
            int from = Math.max(0, chunk.start() - overlap);
            int to = Math.min(content.length(), chunk.end() + overlap);
            segments.add(new Segment(from, to, issues));
        }
        return persistSegments(chapter, content, segments);
    }

    /**
     * 落库前重新定位一遍：模型给的片段可能夹带空格或标点差异，不能直接按字符串长度算偏移。
     */
    private int persistSegments(Chapter chapter, String content, List<Segment> segments) {
        List<ChapterIssue> existing = issueMapper.findByChapterId(chapter.getId());
        List<ReviewWhitelistTerm> whitelist = whitelistService.listApplicable(chapter.getBookId());
        Set<String> settledQuotes = new HashSet<>();
        for (ChapterIssue issue : existing) {
            // 只参考模型自己上一轮的结论；词典意见的采纳/忽略不应影响 AI 校对
            if (issue.getSource() != IssueSource.AI) {
                continue;
            }
            if (issue.getStatus() == ChapterIssueStatus.APPLIED
                    || issue.getStatus() == ChapterIssueStatus.IGNORED) {
                settledQuotes.add(squash(issue.getQuote()));
            }
        }

        issueMapper.deleteUnresolved(chapter.getId(), IssueSource.AI.name());

        List<Located> located = new ArrayList<>();
        for (Segment segment : segments) {
            for (ProofreadPayloadParser.ParsedIssue item : segment.issues()) {
                ChapterIssueLocator.Location location = ChapterIssueLocator.locate(
                        content, item.quote(), segment.windowStart(), segment.windowEnd());
                if (location.found()) {
                    located.add(new Located(item, location));
                }
            }
        }
        if (located.isEmpty()) {
            return 0;
        }
        located.sort(Comparator.comparingInt((Located item) -> item.location().start())
                .thenComparingInt(item -> item.location().end()));

        int saved = 0;
        int coveredUntil = -1;
        for (Located item : located) {
            ChapterIssueLocator.Location location = item.location();
            String actual = location.slice(content);
            String contentKey = squash(actual);
            if (actual.isBlank() || contentKey.isEmpty() || settledQuotes.contains(contentKey)) {
                continue;
            }
            if (actual.length() > 400 || item.parsed().suggestion().length() > 2000) {
                continue;
            }
            // 白名单硬否决：模型动到方言 / 古语 / 专名就直接丢，不落库也不占高亮位
            IssueVeto.Decision veto = IssueVeto.check(actual, item.parsed().suggestion(), whitelist);
            if (veto.vetoed()) {
                log.info("白名单否决：{} → {}（命中「{}」·{}）", actual, item.parsed().suggestion(),
                        veto.term(), veto.kindLabel());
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
            issue.setSource(IssueSource.AI);
            issueMapper.insert(issue);

            coveredUntil = location.end();
            saved++;
        }
        return saved;
    }

    /**
     * 词典检查：确定性扫描，不调用模型。
     * <p>
     * 只重建 OPEN / STALE 的 GLOSSARY 意见，已采纳 / 已忽略的记录保留；
     * 同一位置同一片段如果已经被忽略或采纳过，本轮不再重复报，避免反复打扰。
     */
    @Transactional
    public ChapterReviewDto checkGlossary(Long chapterId) {
        Chapter chapter = chapterService.requireChapter(chapterId);
        Book book = bookService.requireBook(chapter.getBookId());
        String content = safe(chapter.getContent());
        if (content.isBlank()) {
            throw new BusinessException("章节正文为空，无法做词典检查");
        }

        List<GlossaryEntry> entries = glossaryService.list(book.getId());
        if (entries.isEmpty()) {
            throw new BusinessException("本书词典为空，先添加人物、地名或术语");
        }

        List<GlossaryScanner.Hit> hits = GlossaryScanner.scan(content, entries).stream()
                .filter(hit -> hit.handling() == AliasHandling.VARIANT)
                .toList();

        Set<String> settled = new HashSet<>();
        for (ChapterIssue issue : issueMapper.findByChapterId(chapterId)) {
            if (issue.getSource() == IssueSource.GLOSSARY
                    && (issue.getStatus() == ChapterIssueStatus.APPLIED
                    || issue.getStatus() == ChapterIssueStatus.IGNORED)) {
                settled.add(occurrenceKey(issue.getStartOffset(), issue.getEndOffset(), issue.getQuote()));
            }
        }

        issueMapper.deleteUnresolved(chapterId, IssueSource.GLOSSARY.name());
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
        }
        return review(chapterId);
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
        revision.setSource(issue.getSource() == null ? "PROOFREAD" : issue.getSource().name());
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
        // 单字替换标记现算：库里不存，正文改动后自动随之更新
        IssueVeto.SingleCharEdit edit = IssueVeto.singleCharEdit(issue.getQuote(), issue.getSuggestion());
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
                issue.getStatus() == null ? ChapterIssueStatus.OPEN.name() : issue.getStatus().name(),
                issue.getSource() == null ? IssueSource.AI.name() : issue.getSource().name(),
                edit.single(),
                edit.from(),
                edit.to()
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

    private static String occurrenceKey(int start, int end, String quote) {
        return start + ":" + end + ":" + (quote == null ? "" : quote);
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

    /**
     * 一段待定位的意见集合，windowStart/windowEnd 限定它们的搜索范围。
     */
    private record Segment(int windowStart, int windowEnd,
                           List<ProofreadPayloadParser.ParsedIssue> issues) {
    }
}
