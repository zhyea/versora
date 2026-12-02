package com.versora.glossary;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface GlossaryEntryMapper {

    List<GlossaryEntry> findByBookId(@Param("bookId") Long bookId);

    GlossaryEntry findById(@Param("id") Long id);

    int insert(GlossaryEntry entry);

    int update(GlossaryEntry entry);

    int deleteById(@Param("id") Long id);
}
