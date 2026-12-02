package com.versora.glossary;

import com.versora.book.BookService;
import com.versora.common.BusinessException;
import com.versora.glossary.dto.GlossaryAliasDto;
import com.versora.glossary.dto.GlossaryAliasSaveDto;
import com.versora.glossary.dto.GlossaryEntryDto;
import com.versora.glossary.dto.GlossarySaveDto;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 词典的增删改查与装配。
 * <p>
 * 校验放在写入口而不是扫描器：别名冲突一旦进库，扫描结果就不可复现，
 * 所以在保存时就把「同一别名挂两个词条」「别名等于标准名」「单字错写」全部挡掉。
 */
@Service
public class GlossaryService {

    private final BookService bookService;
    private final GlossaryEntryMapper entryMapper;
    private final GlossaryAliasMapper aliasMapper;

    public GlossaryService(BookService bookService,
                           GlossaryEntryMapper entryMapper,
                           GlossaryAliasMapper aliasMapper) {
        this.bookService = bookService;
        this.entryMapper = entryMapper;
        this.aliasMapper = aliasMapper;
    }

    /** 全书词条（含别名），供扫描与提示词注入使用。 */
    public List<GlossaryEntry> list(Long bookId) {
        bookService.requireBook(bookId);
        return assemble(bookId);
    }

    public List<GlossaryEntryDto> listDtos(Long bookId) {
        return list(bookId).stream().map(GlossaryService::toDto).toList();
    }

    @Transactional
    public GlossaryEntryDto create(Long bookId, GlossarySaveDto dto) {
        bookService.requireBook(bookId);
        Validated validated = validate(bookId, null, dto);

        GlossaryEntry entry = new GlossaryEntry();
        entry.setBookId(bookId);
        entry.setKind(validated.kind());
        entry.setCanonical(validated.canonical());
        entry.setNote(validated.note());
        entryMapper.insert(entry);
        insertAliases(entry.getId(), validated.aliases());

        return toDto(requireEntry(entry.getId()));
    }

    @Transactional
    public GlossaryEntryDto update(Long entryId, GlossarySaveDto dto) {
        GlossaryEntry entry = requireEntry(entryId);
        Validated validated = validate(entry.getBookId(), entryId, dto);

        entry.setKind(validated.kind());
        entry.setCanonical(validated.canonical());
        entry.setNote(validated.note());
        entryMapper.update(entry);

        aliasMapper.deleteByEntryId(entryId);
        insertAliases(entryId, validated.aliases());

        return toDto(requireEntry(entryId));
    }

    @Transactional
    public void delete(Long entryId) {
        requireEntry(entryId);
        entryMapper.deleteById(entryId);
    }

    private List<GlossaryEntry> assemble(Long bookId) {
        List<GlossaryEntry> entries = entryMapper.findByBookId(bookId);
        Map<Long, List<GlossaryAlias>> aliases = aliasMapper.findByBookId(bookId).stream()
                .collect(Collectors.groupingBy(GlossaryAlias::getEntryId));
        for (GlossaryEntry entry : entries) {
            entry.setAliases(aliases.getOrDefault(entry.getId(), List.of()));
        }
        return entries;
    }

    private GlossaryEntry requireEntry(Long entryId) {
        GlossaryEntry entry = entryMapper.findById(entryId);
        if (entry == null) {
            throw new BusinessException(404, "词条不存在：" + entryId);
        }
        entry.setAliases(aliasMapper.findByEntryId(entryId));
        return entry;
    }

    private void insertAliases(Long entryId, List<AliasInput> aliases) {
        for (AliasInput input : aliases) {
            GlossaryAlias alias = new GlossaryAlias();
            alias.setEntryId(entryId);
            alias.setAlias(input.text());
            alias.setHandling(input.handling());
            aliasMapper.insert(alias);
        }
    }

    private Validated validate(Long bookId, Long selfId, GlossarySaveDto dto) {
        if (dto == null) {
            throw new BusinessException("词条内容不能为空");
        }
        String canonical = trim(dto.canonical());
        if (canonical.isEmpty()) {
            throw new BusinessException("标准名不能为空");
        }
        if (canonical.length() > 120) {
            throw new BusinessException("标准名最长 120 字");
        }
        String note = trim(dto.note());
        if (note.length() > 500) {
            throw new BusinessException("备注最长 500 字");
        }
        GlossaryKind kind = GlossaryKind.fromCode(dto.kind());
        List<AliasInput> aliases = normalizeAliases(canonical, dto.aliases());

        Map<String, String> otherCanonicals = new HashMap<>();
        Map<String, String> otherAliases = new HashMap<>();
        for (GlossaryEntry other : assemble(bookId)) {
            if (selfId != null && selfId.equals(other.getId())) {
                continue;
            }
            otherCanonicals.put(other.getCanonical(), other.getCanonical());
            for (GlossaryAlias alias : other.getAliases()) {
                otherAliases.put(alias.getAlias(), other.getCanonical());
            }
        }
        if (otherCanonicals.containsKey(canonical)) {
            throw new BusinessException("「" + canonical + "」已经是本书的另一个词条");
        }
        if (otherAliases.containsKey(canonical)) {
            throw new BusinessException("「" + canonical + "」已经是「" + otherAliases.get(canonical) + "」的别名");
        }
        for (AliasInput alias : aliases) {
            if (otherCanonicals.containsKey(alias.text())) {
                throw new BusinessException("「" + alias.text() + "」已经是本书的标准名，不能再当别名");
            }
            String owner = otherAliases.get(alias.text());
            if (owner != null) {
                throw new BusinessException("「" + alias.text() + "」已经是「" + owner + "」的别名");
            }
        }

        return new Validated(kind, canonical, note, aliases);
    }

    private static List<AliasInput> normalizeAliases(String canonical, List<GlossaryAliasSaveDto> raw) {
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        Set<String> seen = new LinkedHashSet<>();
        List<AliasInput> aliases = new ArrayList<>();
        for (GlossaryAliasSaveDto item : raw) {
            if (item == null) {
                continue;
            }
            String text = trim(item.alias());
            if (text.isEmpty()) {
                continue;
            }
            if (text.length() > 120) {
                throw new BusinessException("别名最长 120 字");
            }
            if (text.equals(canonical)) {
                throw new BusinessException("别名「" + text + "」与标准名相同，不用重复登记");
            }
            AliasHandling handling = AliasHandling.fromCode(item.handling());
            if (handling == AliasHandling.VARIANT && text.length() < 2) {
                throw new BusinessException("错写别名「" + text + "」至少两个字；单字称呼请登记为「合法称呼」");
            }
            // 同一别名重复提交时保留第一条，避免把一串重复项存进库
            if (seen.add(text)) {
                aliases.add(new AliasInput(text, handling));
            }
        }
        return aliases;
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }

    private static GlossaryEntryDto toDto(GlossaryEntry entry) {
        GlossaryKind kind = entry.getKind() == null ? GlossaryKind.OTHER : entry.getKind();
        List<GlossaryAliasDto> aliases = entry.getAliases().stream()
                .map(alias -> new GlossaryAliasDto(
                        alias.getId(),
                        alias.getAlias(),
                        alias.getHandling().name(),
                        alias.getHandling().label()))
                .toList();
        return new GlossaryEntryDto(
                entry.getId(), kind.name(), kind.label(),
                entry.getCanonical(), entry.getNote(), aliases);
    }

    private record AliasInput(String text, AliasHandling handling) {
    }

    private record Validated(GlossaryKind kind, String canonical, String note,
                             List<AliasInput> aliases) {
    }
}
