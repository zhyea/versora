package com.versora.glossary;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface GlossaryAliasMapper {

    List<GlossaryAlias> findByEntryId(@Param("entryId") Long entryId);

    /** 一次取全书的别名，供装配词条和扫描使用。 */
    List<GlossaryAlias> findByBookId(@Param("bookId") Long bookId);

    int insert(GlossaryAlias alias);

    int deleteByEntryId(@Param("entryId") Long entryId);
}
