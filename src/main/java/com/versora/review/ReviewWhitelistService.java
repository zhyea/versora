package com.versora.review;

import com.versora.book.BookService;
import com.versora.common.BusinessException;
import com.versora.review.dto.ReviewWhitelistDto;
import com.versora.review.dto.WhitelistSaveDto;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

/**
 * 合法用词白名单。与图书词典分工不同：
 * <ul>
 *   <li>词典管「同一个东西该写哪个名字」（张三 / 张山），命中会生成 TERM 意见；</li>
 *   <li>白名单管「这个词本身是对的，别动它」，命中直接丢弃模型意见，不生成任何东西。</li>
 * </ul>
 * 两者不能合并：白名单里的词往往没有「标准名」可填（方言词、古语虚词），硬塞进词典会要求用户编一个。
 */
@Service
public class ReviewWhitelistService {

    private static final int MAX_TERM_LENGTH = 60;
    private static final int MAX_NOTE_LENGTH = 500;

    private final BookService bookService;
    private final ReviewWhitelistMapper mapper;

    public ReviewWhitelistService(BookService bookService, ReviewWhitelistMapper mapper) {
        this.bookService = bookService;
        this.mapper = mapper;
    }

    /** 校对链路的入口：书级 + 全局，一次取回。 */
    public List<ReviewWhitelistTerm> listApplicable(Long bookId) {
        return mapper.findApplicable(bookId);
    }

    public List<ReviewWhitelistDto> listDtos(Long bookId) {
        bookService.requireBook(bookId);
        return listApplicable(bookId).stream().map(ReviewWhitelistService::toDto).toList();
    }

    public ReviewWhitelistDto createBookTerm(Long bookId, WhitelistSaveDto dto) {
        bookService.requireBook(bookId);
        return create(bookId, dto);
    }

    public ReviewWhitelistDto createGlobalTerm(WhitelistSaveDto dto) {
        return create(null, dto);
    }

    @Transactional
    public void delete(Long id) {
        if (mapper.findById(id) == null) {
            throw new BusinessException(404, "白名单词条不存在：" + id);
        }
        mapper.deleteById(id);
    }

    private ReviewWhitelistDto create(Long bookId, WhitelistSaveDto dto) {
        if (dto == null) {
            throw new BusinessException("词条内容不能为空");
        }
        String term = IssueVeto.squash(dto.term()).trim();
        if (term.isEmpty()) {
            throw new BusinessException("词语不能为空");
        }
        if (term.length() < IssueVeto.MIN_TERM_LENGTH) {
            throw new BusinessException("白名单词至少两个字；单字会把大量正常修改一并挡掉");
        }
        if (term.length() > MAX_TERM_LENGTH) {
            throw new BusinessException("词语最长 " + MAX_TERM_LENGTH + " 字");
        }
        String note = dto.note() == null ? null : dto.note().trim();
        if (note != null && note.length() > MAX_NOTE_LENGTH) {
            throw new BusinessException("备注最长 " + MAX_NOTE_LENGTH + " 字");
        }

        for (ReviewWhitelistTerm existing : listApplicable(bookId)) {
            if (IssueVeto.squash(existing.getTerm()).equals(term)) {
                String scope = existing.getBookId() == null ? "全局白名单" : "本书白名单";
                throw new BusinessException("「" + term + "」已在" + scope + "中，不用重复登记");
            }
        }

        ReviewWhitelistTerm entity = new ReviewWhitelistTerm();
        entity.setBookId(bookId);
        entity.setTerm(term);
        entity.setKind(WhitelistKind.fromCode(dto.kind()));
        entity.setNote(note);
        mapper.insert(entity);

        ReviewWhitelistTerm saved = mapper.findById(entity.getId());
        return toDto(saved == null ? entity : saved);
    }

    private static ReviewWhitelistDto toDto(ReviewWhitelistTerm term) {
        WhitelistKind kind = term.getKind() == null ? WhitelistKind.DIALECT : term.getKind();
        return new ReviewWhitelistDto(term.getId(), term.getBookId(), term.getTerm(),
                kind.name(), kind.label(), term.getNote(), term.getBookId() == null);
    }

    /** 提示词注入用：只给词，规则说明放在系统提示里。 */
    public static String promptBlock(List<ReviewWhitelistTerm> terms) {
        return WhitelistPromptBuilder.build(terms);
    }

    static List<ReviewWhitelistTerm> copyOf(List<ReviewWhitelistTerm> terms) {
        return terms == null ? List.of() : new ArrayList<>(terms);
    }
}
