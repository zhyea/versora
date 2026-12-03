package com.versora.review.eval;

import com.versora.review.IssueVeto;
import com.versora.review.ProofreadPayloadParser;
import com.versora.review.ReviewWhitelistTerm;
import com.versora.review.WhitelistKind;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * 校对质量诊断，不是门禁。
 * <p>
 * 默认被 surefire 排除（tag = model），手动跑：
 * <pre>
 *   mvn -B test -Dtest=ProofreadEval -Dtest.excludedGroups=none -Dgroups=model
 *   mvn -B test -Dtest=ProofreadEval -Dtest.excludedGroups=none -Dgroups=model -Dversora.eval.model=gemma4:26b
 * </pre>
 * 输出「命中 / 漏报 / 误触」表；只有模型连不上或返回空正文才判失败（那是环境问题，不是质量问题）。
 * <p>
 * 用例文件格式（src/test/resources/review/cases/*.txt）：
 * <pre>
 *   # case: 名字
 *   # must-report: 八思巴|长安        ← 至少要命中的词，竖线分隔
 *   # must-absent: 颜斗              ← 出现即算误报
 *   # whitelist: 颜斗                ← 可选，模拟已登记的白名单，走 IssueVeto 后统计
 *   ---
 *   正文……
 * </pre>
 */
@Tag("model")
class ProofreadEval {

    private static final Path CASE_DIR = Path.of("src/test/resources/review/cases");
    private static final String ENDPOINT = System.getProperty("versora.eval.endpoint", "http://localhost:11434");
    private static final String MODEL = System.getProperty("versora.eval.model", "gemma4:latest");
    private static final int NUM_CTX = Integer.getInteger("versora.eval.numCtx", 65536);
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    @Test
    void reportsRecallAndFalsePositives() throws Exception {
        assumeTrue(ollamaReachable(), "Ollama 未启动，跳过质量诊断");
        List<Case> cases = loadCases();
        assertThat(cases).isNotEmpty();

        System.out.println();
        System.out.printf("校对质量诊断 · 模型 %s · %d 个用例%n", MODEL, cases.size());
        System.out.println("-".repeat(88));
        System.out.printf("%-18s %6s %6s %-24s %-12s %6s%n",
                "用例", "报出", "否决", "漏报", "误触", "耗时");

        List<String> broken = new ArrayList<>();
        for (Case item : cases) {
            long started = System.currentTimeMillis();
            String raw = call(item.content());
            long cost = System.currentTimeMillis() - started;
            if (raw.isBlank()) {
                broken.add(item.name());
                continue;
            }

            List<ProofreadPayloadParser.ParsedIssue> issues = ProofreadPayloadParser.parse(raw);
            int vetoed = 0;
            if (!item.whitelist().isEmpty()) {
                List<ProofreadPayloadParser.ParsedIssue> kept = new ArrayList<>();
                for (ProofreadPayloadParser.ParsedIssue issue : issues) {
                    if (IssueVeto.check(issue.quote(), issue.suggestion(), whitelistTerms(item.whitelist()))
                            .vetoed()) {
                        vetoed++;
                    } else {
                        kept.add(issue);
                    }
                }
                issues = kept;
            }

            StringBuilder reported = new StringBuilder();
            for (ProofreadPayloadParser.ParsedIssue issue : issues) {
                reported.append(issue.quote()).append("→").append(issue.suggestion()).append(' ');
            }

            List<String> missed = new ArrayList<>();
            for (String expected : item.mustReport()) {
                boolean hit = issues.stream().anyMatch(issue -> contains(issue, expected));
                if (!hit) {
                    missed.add(expected);
                }
            }
            List<String> falseHits = new ArrayList<>();
            for (String forbidden : item.mustAbsent()) {
                boolean hit = issues.stream().anyMatch(issue -> contains(issue, forbidden));
                if (hit) {
                    falseHits.add(forbidden);
                }
            }

            System.out.printf("%-18s %6d %6d %-24s %-12s %5.1fs%n",
                    item.name(), issues.size(), vetoed,
                    missed.isEmpty() ? "—" : String.join(",", missed),
                    falseHits.isEmpty() ? "—" : String.join(",", falseHits),
                    cost / 1000.0);
            System.out.println("    报出：" + (reported.isEmpty() ? "（无）" : reported.toString().trim()));
        }
        System.out.println("-".repeat(88));

        assertThat(broken)
                .as("模型返回空正文，检查模型名与 num_ctx：%s", MODEL)
                .isEmpty();
    }

    private static boolean contains(ProofreadPayloadParser.ParsedIssue issue, String term) {
        return (issue.suggestion() != null && issue.suggestion().contains(term))
                || (issue.quote() != null && issue.quote().contains(term));
    }

    private static List<ReviewWhitelistTerm> whitelistTerms(List<String> words) {
        List<ReviewWhitelistTerm> terms = new ArrayList<>();
        for (String word : words) {
            ReviewWhitelistTerm term = new ReviewWhitelistTerm();
            term.setTerm(word);
            term.setKind(WhitelistKind.DIALECT);
            terms.add(term);
        }
        return terms;
    }

    private String call(String content) throws Exception {
        String system = """
                你是一位资深的中文图书校对编辑，只做纠错，不做风格改写。
                通读正文，找出确定的错别字、标点误用、语法错误、前后矛盾与明显冗余，按下面的块格式逐条输出。

                #ISSUE
                QUOTE: 原文片段
                SUGGESTION: 修改后的文本
                CATEGORY: TYPO
                SEVERITY: HIGH
                REASON: 一句话说明
                #END

                规则：
                1. QUOTE 必须从正文中逐字复制，长度 2-60 字，单行，不含换行；同一处只报一次。
                2. SUGGESTION 是替换 QUOTE 的最终文本，只改必要部分，保持原意、人称与语气。
                3. CATEGORY 只能是 TYPO / PUNCT / GRAMMAR / FACT / TERM / REDUNDANT / OTHER 之一。
                4. SEVERITY 只能是 HIGH / MEDIUM / LOW；把握不大用 LOW，宁缺毋滥。
                5. 最多 20 条，按正文出现顺序排列。
                6. 只输出上述块，不要开场白、总结、编号列表或 Markdown 代码块。
                7. 没有发现确定错误时，只输出一行：NO_ISSUES
                """;
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", MODEL);
        body.put("messages", List.of(
                Map.of("role", "system", "content", system),
                Map.of("role", "user", "content", "【正文】\n" + content + "\n请校对以上正文，按系统提示的块格式输出。")));
        body.put("stream", false);
        body.put("options", Map.of("temperature", 0, "num_ctx", NUM_CTX, "num_predict", 2000));

        HttpRequest request = HttpRequest.newBuilder(URI.create(ENDPOINT + "/api/chat"))
                .header("Content-Type", "application/json")
                .timeout(Duration.ofMinutes(10))
                .POST(HttpRequest.BodyPublishers.ofString(
                        MAPPER.writeValueAsString(body), StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> response = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5)).build()
                .send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        JsonNode root = MAPPER.readTree(response.body());
        if (root.has("error")) {
            throw new IllegalStateException("Ollama 返回错误：" + root.path("error").asString(""));
        }
        return root.path("message").path("content").asString("");
    }

    private static boolean ollamaReachable() {
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(ENDPOINT + "/api/tags"))
                    .timeout(Duration.ofSeconds(3)).GET().build();
            return HttpClient.newHttpClient()
                    .send(request, HttpResponse.BodyHandlers.discarding()).statusCode() == 200;
        } catch (Exception e) {
            return false;
        }
    }

    private static List<Case> loadCases() throws Exception {
        try (Stream<Path> files = Files.list(CASE_DIR)) {
            List<Case> cases = new ArrayList<>();
            for (Path file : files.filter(path -> path.toString().endsWith(".txt")).sorted().toList()) {
                cases.add(parseCase(file));
            }
            return cases;
        }
    }

    private static Case parseCase(Path file) throws Exception {
        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        String name = file.getFileName().toString().replace(".txt", "");
        List<String> mustReport = List.of();
        List<String> mustAbsent = List.of();
        List<String> whitelist = List.of();
        int index = 0;
        for (; index < lines.size(); index++) {
            String line = lines.get(index).strip();
            if (line.equals("---")) {
                index++;
                break;
            }
            if (!line.startsWith("#")) {
                continue;
            }
            String body = line.substring(1).strip();
            int colon = body.indexOf(':');
            if (colon < 0) {
                name = body;
                continue;
            }
            String key = body.substring(0, colon).strip();
            String value = body.substring(colon + 1).strip();
            switch (key) {
                case "case" -> name = value;
                case "must-report" -> mustReport = splitValues(value);
                case "must-absent" -> mustAbsent = splitValues(value);
                case "whitelist" -> whitelist = splitValues(value);
                default -> {
                    // note 等描述性字段不参与计算
                }
            }
        }
        String content = String.join("\n", lines.subList(index, lines.size())).strip();
        return new Case(name, content, mustReport, mustAbsent, whitelist);
    }

    private static List<String> splitValues(String value) {
        if (value == null || value.isBlank()) {
            return List.of();
        }
        return Stream.of(value.split("\\|")).map(String::strip).filter(item -> !item.isEmpty()).toList();
    }

    private record Case(String name, String content,
                        List<String> mustReport, List<String> mustAbsent, List<String> whitelist) {
    }
}
