package com.versora.review;

import com.versora.ai.AiEditingService;
import com.versora.ai.StreamChunk;
import com.versora.book.Book;
import com.versora.book.BookService;
import com.versora.book.Chapter;
import com.versora.book.ChapterService;
import com.versora.common.BusinessException;
import com.versora.common.TextMetrics;
import com.versora.glossary.GlossaryAlias;
import com.versora.glossary.GlossaryEntry;
import com.versora.glossary.GlossaryService;
import com.versora.review.dto.ProperNounDto;
import com.versora.review.dto.ProperNounScanDto;
import com.versora.review.dto.ProperNounSkippedDto;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 专名体检：让模型按形态把专名捞出来，交给人工确认写法。
 * <p>
 * 解决的漏报是「模型根本不知道这个词写错了」——发思巴、长安霸桥这类，
 * 提示词和复核都救不了，只能先把词找出来，再靠人补一条词典，之后由词典扫描确定性命中。
 * <p>
 * 只认本章正文，不做全书聚合：出现次数在书里跨章统计意义不大，反而会拖慢一次体检。
 */
@Service
public class ProperNounService {

    private static final Logger log = LoggerFactory.getLogger(ProperNounService.class);

    /** 单次体检送进模型的正文上限；再长就截断，体检本来就是给本章看的。 */
    private static final int MAX_CONTENT_CHARS = 12000;
    private static final Duration MODEL_TIMEOUT = Duration.ofSeconds(180);
    private static final int SNIPPET_RADIUS = 14;

    private final ChapterService chapterService;
    private final BookService bookService;
    private final GlossaryService glossaryService;
    private final ReviewWhitelistService whitelistService;
    private final ProperNounIgnoreMapper ignoreMapper;
    private final AiEditingService aiEditingService;

    public ProperNounService(ChapterService chapterService,
                             BookService bookService,
                             GlossaryService glossaryService,
                             ReviewWhitelistService whitelistService,
                             ProperNounIgnoreMapper ignoreMapper,
                             AiEditingService aiEditingService) {
        this.chapterService = chapterService;
        this.bookService = bookService;
        this.glossaryService = glossaryService;
        this.whitelistService = whitelistService;
        this.ignoreMapper = ignoreMapper;
        this.aiEditingService = aiEditingService;
    }

    public ProperNounScanDto scan(Long chapterId) {
        Chapter chapter = chapterService.requireChapter(chapterId);
        Book book = bookService.requireBook(chapter.getBookId());
        String content = chapter.getContent() == null ? "" : chapter.getContent();
        if (content.isBlank()) {
            throw new BusinessException("章节正文为空，无法做专名体检");
        }

        String payload = TextMetrics.truncate(content, MAX_CONTENT_CHARS);
        String raw = ask(book, chapter, payload);

        ProperNounFilter.Scan cleaned = ProperNounFilter.scan(
                splitLines(raw), payload, knownTerms(book.getId()));
        List<ProperNounDto> candidates = new ArrayList<>();
        for (ProperNounFilter.Candidate candidate : cleaned.items()) {
            candidates.add(new ProperNounDto(candidate.term(),
                    candidate.kind().name(),
                    candidate.kind().label(),
                    ProperNounFilter.count(content, candidate.term()),
                    ProperNounFilter.snippet(content, candidate.term(), SNIPPET_RADIUS)));
        }
        List<ProperNounSkippedDto> skipped = cleaned.skipped().stream()
                .map(item -> new ProperNounSkippedDto(item.term(), item.duplicateOf()))
                .toList();
        log.info("专名体检：章节 {} 抽出 {} 个候选，跳过 {} 个与词典近似",
                chapterId, candidates.size(), skipped.size());
        return new ProperNounScanDto(candidates, skipped);
    }

    /** 已忽略的词，忽略一次之后不再出现在体检结果里。 */
    public List<String> listIgnored(Long bookId) {
        bookService.requireBook(bookId);
        return ignoreMapper.findTermsByBookId(bookId);
    }

    public void ignore(Long bookId, String term) {
        bookService.requireBook(bookId);
        String value = term == null ? "" : term.strip();
        if (value.isEmpty() || value.length() > 60) {
            throw new BusinessException("忽略的词不能为空，且最长 60 字");
        }
        if (ignoreMapper.findTermsByBookId(bookId).contains(value)) {
            return;
        }
        ignoreMapper.insert(bookId, value);
    }

    public void unignore(Long bookId, String term) {
        bookService.requireBook(bookId);
        ignoreMapper.delete(bookId, term == null ? "" : term.strip());
    }

    private String ask(Book book, Chapter chapter, String content) {
        StringBuilder collected;
        try {
            collected = aiEditingService.stream(ProperNounPromptFactory.systemPrompt(),
                            ProperNounPromptFactory.userPrompt(book, chapter, content))
                    .filter(chunk -> !chunk.isThinking())
                    .map(StreamChunk::text)
                    .collect(StringBuilder::new, StringBuilder::append)
                    .block(MODEL_TIMEOUT);
        } catch (Exception e) {
            log.warn("专名体检调用模型失败：{}", e.toString());
            throw new BusinessException("专名体检失败：" + friendly(e));
        }
        return collected == null ? "" : collected.toString();
    }

    private List<String> splitLines(String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        return List.of(raw.split("\\R"));
    }

    /** 词典标准名与别名、白名单、已忽略的词，都算「已知」，不再提示。 */
    private Set<String> knownTerms(Long bookId) {
        Set<String> known = new LinkedHashSet<>();
        for (GlossaryEntry entry : glossaryService.list(bookId)) {
            if (entry.getCanonical() != null) {
                known.add(entry.getCanonical());
            }
            for (GlossaryAlias alias : entry.getAliases()) {
                if (alias.getAlias() != null) {
                    known.add(alias.getAlias());
                }
            }
        }
        for (ReviewWhitelistTerm term : whitelistService.listApplicable(bookId)) {
            known.add(term.getTerm());
        }
        known.addAll(ignoreMapper.findTermsByBookId(bookId));
        return known;
    }

    private static String friendly(Throwable error) {
        String message = error.getMessage();
        if (message == null || message.isBlank()) {
            message = error.getClass().getSimpleName();
        }
        return message.length() > 200 ? message.substring(0, 200) + "..." : message;
    }
}
