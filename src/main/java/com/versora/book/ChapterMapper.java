package com.versora.book;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface ChapterMapper {

    List<Chapter> findByBookId(@Param("bookId") Long bookId);

    Chapter findById(@Param("id") Long id);

    int countByBookId(@Param("bookId") Long bookId);

    int maxSeqNo(@Param("bookId") Long bookId);

    int insert(Chapter chapter);

    int update(Chapter chapter);

    int deleteById(@Param("id") Long id);
}
