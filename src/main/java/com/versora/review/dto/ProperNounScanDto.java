package com.versora.review.dto;

import java.util.List;

/**
 * 一次专名整理的结果。items 是待确认的候选；skipped 是因为词典里已有近似词而没提出的，
 * 单独返回是为了让界面能说清「跳过了什么」，而不是无声丢弃。
 */
public record ProperNounScanDto(
        List<ProperNounDto> items,
        List<ProperNounSkippedDto> skipped
) {
}
