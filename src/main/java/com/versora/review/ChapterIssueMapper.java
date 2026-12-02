package com.versora.review;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface ChapterIssueMapper {

    List<ChapterIssue> findByChapterId(@Param("chapterId") Long chapterId);

    ChapterIssue findById(@Param("id") Long id);

    int insert(ChapterIssue issue);

    int updateStatus(@Param("id") Long id, @Param("status") String status);

    int updateOffsets(@Param("id") Long id,
                      @Param("startOffset") int startOffset,
                      @Param("endOffset") int endOffset,
                      @Param("quote") String quote);

    /** 重新校对时只清掉同一来源的待处理/失效意见，已采纳与已忽略保留。 */
    int deleteUnresolved(@Param("chapterId") Long chapterId, @Param("source") String source);
}
