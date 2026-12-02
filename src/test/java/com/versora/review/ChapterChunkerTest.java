package com.versora.review;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ChapterChunkerTest {

    @Test
    void keepsShortContentInSingleChunk() {
        String content = "他既使很累，也走进了屋里。";

        List<ChapterChunker.Chunk> chunks = ChapterChunker.split(content, 8000, 200, 40);

        assertThat(chunks).hasSize(1);
        assertThat(chunks.get(0).index()).isZero();
        assertThat(chunks.get(0).start()).isZero();
        assertThat(chunks.get(0).end()).isEqualTo(content.length());
        assertThat(chunks.get(0).text()).isEqualTo(content);
    }

    @Test
    void returnsNothingForBlankContent() {
        assertThat(ChapterChunker.split("", 8000, 200, 40)).isEmpty();
        assertThat(ChapterChunker.split(null, 8000, 200, 40)).isEmpty();
    }

    @Test
    void coversWholeContentAcrossChunks() {
        String content = "第一段里有一句话。\n\n".repeat(600);

        List<ChapterChunker.Chunk> chunks = ChapterChunker.split(content, 800, 100, 40);

        assertThat(chunks.size()).isGreaterThan(1);
        assertThat(chunks.get(0).start()).isZero();
        assertThat(chunks.get(chunks.size() - 1).end()).isEqualTo(content.length());
        for (int i = 0; i < chunks.size(); i++) {
            ChapterChunker.Chunk chunk = chunks.get(i);
            assertThat(chunk.index()).isEqualTo(i);
            assertThat(chunk.start()).isLessThan(chunk.end());
            assertThat(chunk.text()).isEqualTo(content.substring(chunk.start(), chunk.end()));
            if (i > 0) {
                // 相邻块必须重叠或紧邻，不允许出现空洞
                assertThat(chunk.start()).isLessThanOrEqualTo(chunks.get(i - 1).end());
            }
        }
    }

    @Test
    void cutsAfterSentenceMarksInsteadOfSplittingSentence() {
        String content = "这是一句完整的话。".repeat(300);

        List<ChapterChunker.Chunk> chunks = ChapterChunker.split(content, 400, 0, 40);

        assertThat(chunks.size()).isGreaterThan(1);
        for (ChapterChunker.Chunk chunk : chunks) {
            String text = chunk.text();
            assertThat(text.endsWith("。")).isTrue();
        }
    }

    @Test
    void overlapsAdjacentChunks() {
        String content = "这是一句完整的话。".repeat(300);

        List<ChapterChunker.Chunk> chunks = ChapterChunker.split(content, 400, 120, 40);

        assertThat(chunks.size()).isGreaterThan(1);
        ChapterChunker.Chunk first = chunks.get(0);
        ChapterChunker.Chunk second = chunks.get(1);
        assertThat(second.start()).isEqualTo(first.end() - 120);
        assertThat(second.text()).startsWith(content.substring(first.end() - 120, first.end()));
    }

    @Test
    void neverSplitsSurrogatePair() {
        // 让硬切点正好落在 emoji 的高低位之间：7999 是高代理，8000 是低代理
        String content = "a".repeat(7999) + "😀" + "b".repeat(500);

        List<ChapterChunker.Chunk> chunks = ChapterChunker.split(content, 8000, 0, 40);

        assertThat(chunks.size()).isGreaterThan(1);
        for (ChapterChunker.Chunk chunk : chunks) {
            assertThat(Character.isLowSurrogate(chunk.text().charAt(0))).isFalse();
            assertThat(Character.isHighSurrogate(chunk.text().charAt(chunk.text().length() - 1))).isFalse();
        }
        assertThat(chunks.get(0).end()).isEqualTo(7999);
    }

    @Test
    void hardCutsWhenNoBreakAvailable() {
        String content = "无标点无换行的超长文本".repeat(400);

        List<ChapterChunker.Chunk> chunks = ChapterChunker.split(content, 500, 50, 40);

        assertThat(chunks.size()).isGreaterThan(1);
        assertThat(chunks.get(0).end()).isEqualTo(500);
        assertThat(chunks.get(chunks.size() - 1).end()).isEqualTo(content.length());
    }

    @Test
    void stopsAtMaxChunksAndLeavesTailUncovered() {
        String content = "这是一句完整的话。".repeat(3000);

        List<ChapterChunker.Chunk> chunks = ChapterChunker.split(content, 500, 0, 3);

        assertThat(chunks).hasSize(3);
        assertThat(chunks.get(chunks.size() - 1).end()).isLessThan(content.length());
    }
}
