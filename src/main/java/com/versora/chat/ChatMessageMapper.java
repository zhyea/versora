package com.versora.chat;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface ChatMessageMapper {

    List<ChatMessage> findBySessionId(@Param("sessionId") Long sessionId);

    List<ChatMessage> findRecent(@Param("sessionId") Long sessionId, @Param("limit") int limit);

    int insert(ChatMessage message);
}
