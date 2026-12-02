package com.versora.chat;

import com.versora.ai.AiEditingService;
import com.versora.ai.AiSettings;
import com.versora.ai.EditMode;
import com.versora.ai.PromptFactory;
import com.versora.book.Book;
import com.versora.book.BookService;
import com.versora.book.Chapter;
import com.versora.book.ChapterService;
import com.versora.chat.dto.ChatAskDto;
import com.versora.chat.dto.ChatHistoryDto;
import com.versora.chat.dto.ChatMessageDto;
import com.versora.chat.dto.StreamEvent;
import com.versora.common.BusinessException;
import com.versora.glossary.GlossaryPromptBuilder;
import com.versora.glossary.GlossaryService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import reactor.core.Disposable;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

@Service
public class ChatService {

    private static final Logger log = LoggerFactory.getLogger(ChatService.class);

    private final ChatSessionMapper sessionMapper;
    private final ChatMessageMapper messageMapper;
    private final BookService bookService;
    private final ChapterService chapterService;
    private final GlossaryService glossaryService;
    private final AiEditingService aiEditingService;
    private final AiSettings settings;

    public ChatService(ChatSessionMapper sessionMapper,
                       ChatMessageMapper messageMapper,
                       BookService bookService,
                       ChapterService chapterService,
                       GlossaryService glossaryService,
                       AiEditingService aiEditingService,
                       AiSettings settings) {
        this.sessionMapper = sessionMapper;
        this.messageMapper = messageMapper;
        this.bookService = bookService;
        this.chapterService = chapterService;
        this.glossaryService = glossaryService;
        this.aiEditingService = aiEditingService;
        this.settings = settings;
    }

    public ChatHistoryDto history(Long chapterId) {
        chapterService.requireChapter(chapterId);
        ChatSession session = sessionMapper.findLatestByChapter(chapterId);
        if (session == null) {
            return new ChatHistoryDto(null, List.of());
        }
        List<ChatMessageDto> messages = messageMapper.findBySessionId(session.getId()).stream()
                .map(m -> new ChatMessageDto(m.getRole(), m.getContent(), m.getCreatedAt()))
                .toList();
        return new ChatHistoryDto(session.getId(), messages);
    }

    public SseEmitter streamAsk(ChatAskDto dto) {
        Chapter chapter = chapterService.requireChapter(dto.chapterId());
        Book book = bookService.requireBook(chapter.getBookId());
        EditMode mode = EditMode.fromCode(dto.mode());
        String instruction = dto.instruction() == null ? "" : dto.instruction().trim();
        if (instruction.isEmpty() && mode == EditMode.QA) {
            throw new BusinessException("问答模式需要先输入问题");
        }

        ChatSession session = resolveSession(dto.sessionId(), chapter);
        List<ChatMessage> history = messageMapper.findRecent(session.getId(), settings.historyLimit());
        saveMessage(session.getId(), "user", instruction.isEmpty()
                ? "请按" + mode.label() + "模式处理本章正文。"
                : instruction);

        String systemPrompt = PromptFactory.systemPrompt(mode);
        // 问答只读不写，不必带术语表；改写/续写类任务必须知道标准名，否则会造出第三种写法
        String glossaryBlock = mode == EditMode.QA
                ? ""
                : GlossaryPromptBuilder.build(glossaryService.list(book.getId()), chapter.getContent());
        String userPrompt = PromptFactory.userPrompt(
                book, chapter, mode, history, instruction, settings.maxChapterChars(), glossaryBlock);

        SseEmitter emitter = new SseEmitter(settings.requestTimeoutMs());
        StringBuilder answer = new StringBuilder();
        AtomicBoolean closed = new AtomicBoolean(false);
        AtomicReference<Disposable> subscription = new AtomicReference<>();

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
                        if (!send(emitter, new StreamEvent("thinking", chunk.text(), session.getId(), null))) {
                            closed.set(true);
                            dispose.run();
                        }
                        return;
                    }
                    answer.append(chunk.text());
                    if (!send(emitter, new StreamEvent("delta", chunk.text(), session.getId(), null))) {
                        closed.set(true);
                        dispose.run();
                    }
                },
                error -> {
                    log.warn("模型流式调用失败: {}", error.toString());
                    if (!closed.get()) {
                        send(emitter, new StreamEvent("error", friendlyMessage(error), session.getId(), null));
                    }
                    safeComplete(emitter);
                },
                () -> {
                    Long messageId = null;
                    try {
                        if (!answer.isEmpty()) {
                            messageId = saveMessage(session.getId(), "assistant", answer.toString());
                        }
                        send(emitter, new StreamEvent("done", "", session.getId(), messageId));
                    } catch (Exception e) {
                        log.error("保存 AI 回复失败", e);
                    } finally {
                        safeComplete(emitter);
                    }
                }
        ));

        return emitter;
    }

    private ChatSession resolveSession(Long sessionId, Chapter chapter) {
        if (sessionId != null) {
            ChatSession existing = sessionMapper.findById(sessionId);
            if (existing != null && chapter.getId().equals(existing.getChapterId())) {
                return existing;
            }
        }
        ChatSession latest = sessionMapper.findLatestByChapter(chapter.getId());
        if (latest != null) {
            return latest;
        }
        ChatSession session = new ChatSession();
        session.setBookId(chapter.getBookId());
        session.setChapterId(chapter.getId());
        session.setTitle(chapter.getTitle() + " · AI 编辑");
        sessionMapper.insert(session);
        return session;
    }

    private Long saveMessage(Long sessionId, String role, String content) {
        ChatMessage message = new ChatMessage();
        message.setSessionId(sessionId);
        message.setRole(role);
        message.setContent(content);
        messageMapper.insert(message);
        return message.getId();
    }

    private static boolean send(SseEmitter emitter, StreamEvent event) {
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
}
