package com.versora.review;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface ReviewWhitelistMapper {

    /** 书级词条 + 全局词条（book_id IS NULL），一次查完。 */
    List<ReviewWhitelistTerm> findApplicable(@Param("bookId") Long bookId);

    ReviewWhitelistTerm findById(@Param("id") Long id);

    int insert(ReviewWhitelistTerm term);

    int deleteById(@Param("id") Long id);
}
