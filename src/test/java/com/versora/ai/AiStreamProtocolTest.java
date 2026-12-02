package com.versora.ai;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 双协议的端点推导与流解析。用纯函数单测，不依赖网络和数据库。
 */
class AiStreamProtocolTest {

    @Test
    void buildsOllamaEndpoints() {
        assertThat(AiEndpoints.chat(AiProvider.OLLAMA, "http://localhost:11434/"))
                .isEqualTo("http://localhost:11434/api/chat");
        assertThat(AiEndpoints.models(AiProvider.OLLAMA, "http://192.168.1.10:11434"))
                .isEqualTo("http://192.168.1.10:11434/api/tags");
    }

    @Test
    void buildsOpenAiCompatibleEndpoints() {
        assertThat(AiEndpoints.chat(AiProvider.OPENAI_COMPATIBLE, "https://api.openai.com"))
                .isEqualTo("https://api.openai.com/v1/chat/completions");
        assertThat(AiEndpoints.chat(AiProvider.OPENAI_COMPATIBLE, "https://api.deepseek.com/v1/"))
                .isEqualTo("https://api.deepseek.com/v1/chat/completions");
        assertThat(AiEndpoints.chat(AiProvider.OPENAI_COMPATIBLE, "https://open.bigmodel.cn/api/paas/v4"))
                .isEqualTo("https://open.bigmodel.cn/api/paas/v4/chat/completions");
        assertThat(AiEndpoints.chat(AiProvider.OPENAI_COMPATIBLE, "https://x.example.com/v1/chat/completions"))
                .isEqualTo("https://x.example.com/v1/chat/completions");
        assertThat(AiEndpoints.models(AiProvider.OPENAI_COMPATIBLE, "https://api.moonshot.cn/v1"))
                .isEqualTo("https://api.moonshot.cn/v1/models");
        assertThat(AiEndpoints.models(AiProvider.OPENAI_COMPATIBLE, "https://api.openai.com"))
                .isEqualTo("https://api.openai.com/v1/models");
    }

    @Test
    void parsesOllamaThinkingAndContent() throws Exception {
        OllamaStreamClient.Parser parser = new OllamaStreamClient.Parser();

        assertThat(parser.parse("{\"message\":{\"role\":\"assistant\",\"thinking\":\"用户\",\"content\":\"\"}}"))
                .containsExactly(StreamChunk.thinking("用户"));
        assertThat(parser.parse("{\"message\":{\"thinking\":\"用户想\",\"content\":\"\"},\"done\":false}"))
                .containsExactly(StreamChunk.thinking("想"));
        assertThat(parser.parse("{\"message\":{\"content\":\"第一段\"},\"done\":false}"))
                .containsExactly(StreamChunk.content("第一段"));
        assertThat(parser.parse("{\"done\":true}")).isEmpty();
    }

    @Test
    void ollamaParserAlsoAcceptsCumulativeSnapshots() throws Exception {
        OllamaStreamClient.Parser parser = new OllamaStreamClient.Parser();

        assertThat(parser.parse("{\"message\":{\"thinking\":\"先\"}}"))
                .containsExactly(StreamChunk.thinking("先"));
        assertThat(parser.parse("{\"message\":{\"thinking\":\"先想\"}}"))
                .containsExactly(StreamChunk.thinking("想"));
        assertThat(parser.parse("{\"message\":{\"content\":\"我\"}}"))
                .containsExactly(StreamChunk.content("我"));
        assertThat(parser.parse("{\"message\":{\"content\":\"我想\"}}"))
                .containsExactly(StreamChunk.content("想"));
    }

    @Test
    void parsesOpenAiSseDeltas() throws Exception {
        OpenAiStreamClient.Parser parser = new OpenAiStreamClient.Parser();

        assertThat(parser.parse("data: {\"choices\":[{\"delta\":{\"reasoning_content\":\"分析\"}}]}"))
                .containsExactly(StreamChunk.thinking("分析"));
        assertThat(parser.parse("data: {\"choices\":[{\"delta\":{\"content\":\"正文\"}}]}"))
                .containsExactly(StreamChunk.content("正文"));
        assertThat(parser.parse("data: {\"choices\":[{\"delta\":{\"role\":\"assistant\"}}]}")).isEmpty();
        assertThat(parser.parse("data: [DONE]")).isEmpty();
        assertThat(parser.parse(": keep-alive")).isEmpty();
        assertThat(parser.parse("event: message")).isEmpty();
        assertThat(parser.parse("")).isEmpty();
    }

    @Test
    void supportsOpenRouterReasoningField() throws Exception {
        OpenAiStreamClient.Parser parser = new OpenAiStreamClient.Parser();

        assertThat(parser.parse("data: {\"choices\":[{\"delta\":{\"reasoning\":\"思考\"}}]}"))
                .containsExactly(StreamChunk.thinking("思考"));
    }

    @Test
    void extractsErrorMessageFromProviderBodies() {
        assertThat(AiHttpStream.extractMessage("{\"error\":{\"message\":\"model not found\"}}"))
                .isEqualTo("model not found");
        assertThat(AiHttpStream.extractMessage("{\"error\":\"invalid api key\"}"))
                .isEqualTo("invalid api key");
        assertThat(AiHttpStream.extractMessage("<html>502</html>"))
                .isEqualTo("<html>502</html>");
        assertThat(AiHttpStream.extractMessage("")).isEmpty();
    }

    @Test
    void reportsHttpStatusWithDetail() {
        assertThat(AiHttpStream.describeStatus(401, "{\"error\":{\"message\":\"bad key\"}}"))
                .isEqualTo("模型服务返回 HTTP 401：bad key");
        assertThat(AiHttpStream.describeStatus(500, ""))
                .isEqualTo("模型服务返回 HTTP 500");
    }
}
