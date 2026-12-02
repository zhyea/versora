package com.versora.review;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ReviewSettingsTest {

    @Test
    void fallsBackToDefaultsWhenUnset() {
        ReviewSettings settings = new ReviewSettings(0, 0, 0, 0);

        assertThat(settings.chunkChars()).isEqualTo(ReviewSettings.DEFAULT_CHUNK_CHARS);
        assertThat(settings.chunkOverlap()).isEqualTo(ReviewSettings.DEFAULT_CHUNK_OVERLAP);
        assertThat(settings.maxChunks()).isEqualTo(ReviewSettings.DEFAULT_MAX_CHUNKS);
        assertThat(settings.chunkTimeoutMs()).isEqualTo(ReviewSettings.DEFAULT_CHUNK_TIMEOUT_MS);
    }

    @Test
    void honoursExplicitValues() {
        ReviewSettings settings = new ReviewSettings(4000, 150, 12, 90_000L);

        assertThat(settings.chunkChars()).isEqualTo(4000);
        assertThat(settings.chunkOverlap()).isEqualTo(150);
        assertThat(settings.maxChunks()).isEqualTo(12);
        assertThat(settings.chunkTimeoutMs()).isEqualTo(90_000L);
    }

    @Test
    void shrinksOverlapWhenItWouldEatWholeChunk() {
        ReviewSettings settings = new ReviewSettings(1000, 1000, 5, 60_000L);

        assertThat(settings.chunkOverlap()).isEqualTo(100);
    }
}
