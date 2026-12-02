package com.versora.review;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface ChapterRevisionMapper {

    int insert(ChapterRevision revision);

    ChapterRevision findLatestByChapterId(@Param("chapterId") Long chapterId);

    int deleteById(@Param("id") Long id);

    int countByChapterId(@Param("chapterId") Long chapterId);
}
