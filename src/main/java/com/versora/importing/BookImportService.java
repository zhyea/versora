package com.versora.importing;

import com.versora.book.Book;
import com.versora.book.BookMapper;
import com.versora.book.BookStatus;
import com.versora.book.Chapter;
import com.versora.book.ChapterMapper;
import com.versora.book.ChapterStatus;
import com.versora.common.BusinessException;
import com.versora.common.TextMetrics;
import com.versora.importing.dto.ImportChapterDto;
import com.versora.importing.dto.ImportPreviewDto;
import com.versora.importing.dto.ImportResultDto;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Service
public class BookImportService {

    private static final Set<String> ALLOWED_EXTENSIONS = Set.of("txt", "md", "markdown");
    private static final int PREVIEW_LIMIT = 800;
    private static final int PREVIEW_SNIPPET_CHARS = 60;

    private final BookMapper bookMapper;
    private final ChapterMapper chapterMapper;

    public BookImportService(BookMapper bookMapper, ChapterMapper chapterMapper) {
        this.bookMapper = bookMapper;
        this.chapterMapper = chapterMapper;
    }

    public ImportPreviewDto preview(MultipartFile file, Integer maxChars, String pattern) {
        Parsed parsed = parse(file, maxChars, pattern);

        List<ImportChapterDto> chapters = new ArrayList<>();
        for (int i = 0; i < parsed.result().chapters().size() && i < PREVIEW_LIMIT; i++) {
            SplitChapter chapter = parsed.result().chapters().get(i);
            chapters.add(new ImportChapterDto(
                    i + 1,
                    chapter.title(),
                    TextMetrics.countChars(chapter.content()),
                    snippet(chapter.content())
            ));
        }

        List<String> warnings = new ArrayList<>(parsed.warnings());
        int total = parsed.result().chapters().size();
        if (total > PREVIEW_LIMIT) {
            warnings.add("共 " + total + " 章，预览只展示前 " + PREVIEW_LIMIT + " 章，导入会包含全部");
        }
        if (total > 300) {
            warnings.add("章节较多，导入与写入需要数秒，请勿重复提交");
        }

        return new ImportPreviewDto(
                parsed.fileName(),
                parsed.charset(),
                parsed.totalChars(),
                total,
                chapters,
                warnings
        );
    }

    @Transactional
    public ImportResultDto commit(MultipartFile file, String title, String author, String genre,
                                  Integer maxChars, String pattern) {
        Parsed parsed = parse(file, maxChars, pattern);
        List<SplitChapter> chapters = parsed.result().chapters();
        if (chapters.isEmpty()) {
            throw new BusinessException("没有解析出可导入的章节");
        }

        Book book = new Book();
        book.setTitle(resolveTitle(title, parsed.fileName()));
        book.setAuthor(trimToNull(author));
        book.setGenre(trimToNull(genre));
        book.setSummary("由《" + parsed.fileName() + "》导入，共 " + chapters.size() + " 章");
        book.setStatus(BookStatus.DRAFT);
        book.setSourceFile(parsed.fileName());
        bookMapper.insert(book);

        int seqNo = 1;
        for (SplitChapter split : chapters) {
            Chapter chapter = new Chapter();
            chapter.setBookId(book.getId());
            chapter.setTitle(split.title());
            chapter.setSeqNo(seqNo++);
            chapter.setContent(split.content());
            chapter.setWordCount(TextMetrics.countChars(split.content()));
            chapter.setStatus(ChapterStatus.DRAFT);
            chapterMapper.insert(chapter);
        }

        return new ImportResultDto(book.getId(), book.getTitle(), chapters.size(), parsed.totalChars());
    }

    private Parsed parse(MultipartFile file, Integer maxChars, String pattern) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException("请选择要导入的文件");
        }
        String fileName = safeFileName(file.getOriginalFilename());
        assertExtension(fileName);

        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw new BusinessException("读取文件失败：" + e.getMessage());
        }

        SourceTextReader.Decoded decoded = SourceTextReader.decode(bytes);
        if (decoded.text().isBlank()) {
            throw new BusinessException("文件内容为空");
        }

        SplitOptions options = SplitOptions.of(maxChars, pattern);
        SplitResult result = ChapterSplitter.split(decoded.text(), options);
        int totalChars = TextMetrics.countChars(decoded.text());

        List<String> warnings = new ArrayList<>();
        if (result.autoSplit()) {
            warnings.add("未识别到章节标题，已按每章不超过 " + options.maxChars() + " 字自动切分");
        }
        if (result.droppedPrefaceChars() > 0) {
            warnings.add("正文前有 " + result.droppedPrefaceChars()
                    + " 字过短内容（疑似书名页/版权信息），已跳过");
        }
        if (!"UTF-8".equals(decoded.charset())) {
            warnings.add("文件按 " + decoded.charset() + " 解码，若出现乱码请转存为 UTF-8 后重试");
        }

        return new Parsed(fileName, decoded.charset(), totalChars, result, warnings);
    }

    private static String safeFileName(String originalFilename) {
        if (originalFilename == null || originalFilename.isBlank()) {
            return "未命名书稿.txt";
        }
        String normalized = originalFilename.replace('\\', '/');
        String name = normalized.substring(normalized.lastIndexOf('/') + 1).strip();
        return name.isEmpty() ? "未命名书稿.txt" : name;
    }

    private static void assertExtension(String fileName) {
        int dot = fileName.lastIndexOf('.');
        String extension = dot < 0 ? "" : fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
        if (!ALLOWED_EXTENSIONS.contains(extension)) {
            throw new BusinessException("仅支持 " + ALLOWED_EXTENSIONS + " 格式，当前文件：" + fileName);
        }
    }

    private static String resolveTitle(String title, String fileName) {
        String trimmed = trimToNull(title);
        if (trimmed != null) {
            return trimmed.length() > 200 ? trimmed.substring(0, 200) : trimmed;
        }
        int dot = fileName.lastIndexOf('.');
        String base = dot > 0 ? fileName.substring(0, dot) : fileName;
        return base.isBlank() ? "导入书稿" : base;
    }

    private static String snippet(String content) {
        String flat = content.replace('\n', ' ').replaceAll("\\s{2,}", " ").strip();
        return flat.length() <= PREVIEW_SNIPPET_CHARS
                ? flat
                : flat.substring(0, PREVIEW_SNIPPET_CHARS) + "…";
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.strip();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private record Parsed(String fileName, String charset, int totalChars,
                          SplitResult result, List<String> warnings) {
    }
}
