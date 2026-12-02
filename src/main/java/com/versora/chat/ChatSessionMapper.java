package com.versora.chat;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface ChatSessionMapper {

    ChatSession findById(@Param("id") Long id);

    ChatSession findLatestByChapter(@Param("chapterId") Long chapterId);

    int insert(ChatSession session);
}
