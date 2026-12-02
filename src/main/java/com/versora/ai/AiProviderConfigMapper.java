package com.versora.ai;

import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface AiProviderConfigMapper {

    AiProviderConfig find();

    int insert(AiProviderConfig config);

    int update(AiProviderConfig config);
}
