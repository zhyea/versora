package com.versora.review;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface ProperNounIgnoreMapper {

    List<String> findTermsByBookId(@Param("bookId") Long bookId);

    int insert(@Param("bookId") Long bookId, @Param("term") String term);

    int delete(@Param("bookId") Long bookId, @Param("term") String term);
}
