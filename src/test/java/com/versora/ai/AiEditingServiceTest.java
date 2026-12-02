package com.versora.ai;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AiEditingServiceTest {

    @Test
    void handlesIncrementalFragments() {
        String previous = "";
        String[] fragments = {"我", "想", "先看", "结构"};

        StringBuilder sent = new StringBuilder();
        for (String fragment : fragments) {
            String delta = AiEditingService.deltaOf(previous, fragment);
            sent.append(delta);
            previous = sent.toString();
        }

        assertThat(sent.toString()).isEqualTo("我想先看结构");
    }

    @Test
    void handlesCumulativeSnapshots() {
        String[] snapshots = {"我", "我想", "我想先看", "我想先看结构"};

        String previous = "";
        StringBuilder sent = new StringBuilder();
        for (String snapshot : snapshots) {
            String delta = AiEditingService.deltaOf(previous, snapshot);
            sent.append(delta);
            previous = snapshot;
        }

        assertThat(sent.toString()).isEqualTo("我想先看结构");
    }

    @Test
    void returnsFullTextWhenPreviousIsEmpty() {
        assertThat(AiEditingService.deltaOf("", "思考内容")).isEqualTo("思考内容");
    }
}
