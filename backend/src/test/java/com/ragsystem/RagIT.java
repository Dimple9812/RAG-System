package com.ragsystem;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ragsystem.ingest.IngestionRepository;
import com.ragsystem.ingest.IngestionService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The whole application against a real Postgres + pgvector (DB_HOST/DB_NAME etc., default localhost/rag_it),
 * with a stub model gateway. Runs in order on one fresh schema.
 */
@SpringBootTest(properties = {
        "rag.admin-token=" + RagIT.TOKEN,
        "rag.limits.asks-per-minute=3",
        "rag.limits.daily-budget-usd=0.05",
        "rag.eval-concurrency=2",
        "spring.ai.openai.api-key=unused-in-tests",
        "DB_SCHEMA=rag_it_schema"})
@AutoConfigureMockMvc
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class RagIT {

    static final String TOKEN = "it-admin-token-0123456789abcdefghijklmnop";
    static Path corpus;
    static Path questions;

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired IngestionService ingestion;
    @Autowired IngestionRepository repo;
    @Autowired StubModels stub;

    @TestConfiguration
    static class Models {
        @Bean
        @Primary
        StubModels stubModels() {
            return new StubModels(1536);
        }
    }

    @BeforeAll
    static void files() throws Exception {
        corpus = Files.createTempDirectory("corpus");
        Files.createDirectories(corpus.resolve("concepts"));
        write("concepts/cronjob.md", "CronJob", "A CronJob creates Jobs on a repeating schedule.\n\n## Names\n\nA CronJob name must be no longer than 52 characters.");
        write("concepts/service.md", "Service", "A Service exposes Pods.\n\n## NodePort\n\nNodePort Services use ports 30000-32767 by default.");
        write("concepts/secret.md", "Secrets", "Individual Secrets are limited to 1MiB in size.");
        questions = Files.createTempFile("questions", ".json");
        Files.writeString(questions, """
                {"version": "it", "questions": [
                  {"id": "q1", "question": "How long can a CronJob name be?", "gold": ["concepts/cronjob.md"], "must": [["52"]]},
                  {"id": "q2", "question": "Which ports do NodePort services use?", "gold": ["concepts/service.md"], "must": [["30000-32767"]]},
                  {"id": "u1", "question": "What is the capital of France?", "gold": [], "must": []}
                ]}""");
    }

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        r.add("rag.corpus-dir", () -> corpus.toString());
        r.add("rag.eval-questions", () -> questions.toString());
        r.add("DB_NAME", () -> System.getenv().getOrDefault("DB_NAME", "rag_it"));
    }

    static void write(String rel, String title, String body) throws Exception {
        Files.writeString(corpus.resolve(rel), "---\ntitle: " + title + "\n---\n" + body);
    }

    @Test
    @Order(1)
    void ingestsIncrementally() throws Exception {
        jdbc.update("TRUNCATE documents, ingestion_runs, questions, eval_runs CASCADE");
        jdbc.update("DELETE FROM collections WHERE NOT builtin");
        IngestionRepository.IngestionStats first = ingestion.ingestCorpus("TEST");
        assertThat(first.docsAdded).isEqualTo(3);
        assertThat(repo.countChunks()).isEqualTo(5);
        int embedded = stub.embeddedTexts.get();

        IngestionRepository.IngestionStats again = ingestion.ingestCorpus("TEST");
        assertThat(again.docsUnchanged).isEqualTo(3);
        assertThat(stub.embeddedTexts.get()).isEqualTo(embedded); // nothing re-embedded

        // edit one section of one document: only the changed chunk is embedded
        write("concepts/service.md", "Service", "A Service exposes Pods.\n\n## NodePort\n\nNodePort Services use the range 30000-32767 by default.");
        Files.delete(corpus.resolve("concepts/secret.md"));
        IngestionRepository.IngestionStats edit = ingestion.ingestCorpus("TEST");
        assertThat(edit.docsUpdated).isEqualTo(1);
        assertThat(edit.docsDeleted).isEqualTo(1);
        assertThat(edit.chunksReused).isEqualTo(1);
        assertThat(edit.chunksEmbedded).isEqualTo(1);
        assertThat(stub.embeddedTexts.get()).isEqualTo(embedded + 1);
        assertThat(repo.countDocuments()).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ingestion_runs WHERE status = 'SUCCEEDED'", Integer.class)).isEqualTo(3);
    }

    @Test
    @Order(2)
    void everyModeFindsTheRightDocument() throws Exception {
        for (String mode : new String[] {"keyword", "vector", "hybrid", "hybrid_rerank"}) {
            JsonNode r = body(mvc.perform(ip(post("/api/v1/search"), "10.0.0.2").contentType("application/json")
                    .content("{\"question\":\"cronjob name length characters\",\"mode\":\"" + mode + "\"}")).andExpect(status().isOk()).andReturn());
            assertThat(r.path("chunks").get(0).path("source").asText()).as(mode).isEqualTo("k8s:concepts/cronjob.md");
        }
    }

    @Test
    @Order(3)
    void answersWithValidatedCitationsAndLogs() throws Exception {
        JsonNode a = body(mvc.perform(ip(post("/api/v1/ask"), "10.0.0.3").contentType("application/json")
                .content("{\"question\":\"How long can a CronJob name be?\",\"mode\":\"keyword\"}")).andExpect(status().isOk()).andReturn());
        assertThat(a.path("abstained").asBoolean()).isFalse();
        assertThat(a.path("citations")).hasSize(1);
        assertThat(a.path("citations").get(0).path("url").asText()).isEqualTo("https://kubernetes.io/docs/concepts/cronjob/");
        assertThat(a.path("invalidCitations").get(0).asInt()).isEqualTo(9); // stub cites a passage that doesn't exist
        assertThat(a.path("stageMs").has("generate")).isTrue();

        JsonNode u = body(mvc.perform(ip(post("/api/v1/ask"), "10.0.0.3").contentType("application/json")
                .content("{\"question\":\"What is the capital of France?\"}")).andExpect(status().isOk()).andReturn());
        assertThat(u.path("abstained").asBoolean()).isTrue();
        assertThat(u.path("citations")).isEmpty();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM questions", Integer.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM questions WHERE client_hash IS NOT NULL AND question NOT LIKE '10.%'", Integer.class)).isEqualTo(2);
    }

    @Test
    @Order(4)
    void rateLimitsPerClientWithRetryAfter() throws Exception {
        for (int i = 0; i < 3; i++) {
            mvc.perform(ip(post("/api/v1/ask"), "10.0.0.4").contentType("application/json").content("{\"question\":\"secrets size\"}"))
                    .andExpect(status().isOk());
        }
        mvc.perform(ip(post("/api/v1/ask"), "10.0.0.4").contentType("application/json").content("{\"question\":\"secrets size\"}"))
                .andExpect(status().isTooManyRequests()).andExpect(header().exists("Retry-After"));
        // another client is unaffected
        mvc.perform(ip(post("/api/v1/ask"), "10.0.0.5").contentType("application/json").content("{\"question\":\"secrets size\"}"))
                .andExpect(status().isOk());
    }

    @Test
    @Order(5)
    void stopsWhenTheDailyBudgetIsSpent() throws Exception {
        jdbc.update("INSERT INTO questions (question, mode, abstained, answer, citations, retrieved, cost_usd, latency_ms) VALUES ('x', 'HYBRID', false, 'x', '[]', '[]', 0.05, 1)");
        JsonNode r = body(mvc.perform(ip(post("/api/v1/ask"), "10.0.0.6").contentType("application/json").content("{\"question\":\"ports\"}"))
                .andExpect(status().isTooManyRequests()).andReturn());
        assertThat(r.path("code").asText()).isEqualTo("DAILY_BUDGET_EXHAUSTED");
        // keyword search costs nothing and stays available
        mvc.perform(ip(post("/api/v1/search"), "10.0.0.6").contentType("application/json").content("{\"question\":\"ports\",\"mode\":\"keyword\"}"))
                .andExpect(status().isOk());
        jdbc.update("DELETE FROM questions WHERE question = 'x'");
    }

    @Test
    @Order(6)
    void validatesInput() throws Exception {
        assertThat(code(mvc.perform(ip(post("/api/v1/ask"), "10.0.0.7").contentType("application/json").content("{\"question\":\" \"}"))
                .andExpect(status().isBadRequest()).andReturn())).isEqualTo("VALIDATION_FAILED");
        assertThat(code(mvc.perform(ip(post("/api/v1/ask"), "10.0.0.7").contentType("application/json").content("{\"question\":\"x\",\"mode\":\"nope\"}"))
                .andExpect(status().isBadRequest()).andReturn())).isEqualTo("MALFORMED_REQUEST");
        assertThat(code(mvc.perform(ip(post("/api/v1/ask"), "10.0.0.7").contentType("application/json").content("{\"question\":\"" + "a".repeat(501) + "\"}"))
                .andExpect(status().isBadRequest()).andReturn())).isEqualTo("QUESTION_TOO_LONG");
    }

    @Test
    @Order(7)
    void adminEndpointsNeedTheToken() throws Exception {
        mvc.perform(post("/api/v1/admin/ingest")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/admin/ingest").header("Authorization", "Bearer wrong")).andExpect(status().isUnauthorized());
        MockMultipartFile md = new MockMultipartFile("file", "notes.md", "text/markdown", "# Notes\n\nThe build server is named orion.".getBytes());
        MockMultipartFile exe = new MockMultipartFile("file", "x.exe", "application/octet-stream", new byte[] {1});
        JsonNode up = body(mvc.perform(multipart("/api/v1/admin/documents").file(md).file(exe).header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isOk()).andReturn());
        // one bad file doesn't stop the others
        assertThat(up.path("files").get(0).path("status").asText()).isEqualTo("added");
        assertThat(up.path("files").get(1).path("code").asText()).isEqualTo("UNSUPPORTED_FILE");
        jdbc.update("DELETE FROM documents WHERE source LIKE 'upload:%'");
    }

    @Test
    @Order(8)
    void collectionsAreSeparateKnowledgeBases() throws Exception {
        mvc.perform(post("/api/v1/admin/collections").contentType("application/json").content("{\"name\":\"HR\"}"))
                .andExpect(status().isUnauthorized());
        JsonNode c = body(mvc.perform(post("/api/v1/admin/collections").header("Authorization", "Bearer " + TOKEN)
                .contentType("application/json").content("{\"name\":\"HR Handbook\",\"description\":\"Policies\"}"))
                .andExpect(status().isCreated()).andReturn());
        assertThat(c.path("id").asText()).isEqualTo("hr-handbook");
        mvc.perform(post("/api/v1/admin/collections").header("Authorization", "Bearer " + TOKEN)
                .contentType("application/json").content("{\"name\":\"HR Handbook\"}")).andExpect(status().isConflict());

        byte[] docx = com.ragsystem.ingest.ExtractorsTest.docx(com.ragsystem.ingest.ExtractorsTest.p("Heading1", "Leave")
                + com.ragsystem.ingest.ExtractorsTest.p(null, "Employees receive 24 days of annual leave.")
                + "<w:tbl>" + com.ragsystem.ingest.ExtractorsTest.row("Grade", "Days") + com.ragsystem.ingest.ExtractorsTest.row("Senior", "28") + "</w:tbl>");
        MockMultipartFile f1 = new MockMultipartFile("file", "leave policy.docx", "application/octet-stream", docx);
        MockMultipartFile f2 = new MockMultipartFile("file", "offices.csv", "text/csv", "city,manager\nPune,Asha\nDelhi,Ravi\n".getBytes());
        JsonNode up = body(mvc.perform(multipart("/api/v1/admin/documents").file(f1).file(f2).param("collection", "hr-handbook")
                .header("Authorization", "Bearer " + TOKEN)).andExpect(status().isOk()).andReturn());
        assertThat(up.path("files").get(0).path("status").asText()).isEqualTo("added");
        assertThat(up.path("files").get(1).path("status").asText()).isEqualTo("added");

        // search stays inside the chosen collection, in every mode
        for (String mode : new String[] {"keyword", "vector", "hybrid"}) {
            JsonNode r = body(mvc.perform(ip(post("/api/v1/search"), "10.0.0.9").contentType("application/json")
                    .content("{\"question\":\"who manages the Pune office\",\"mode\":\"" + mode + "\",\"collection\":\"hr-handbook\"}"))
                    .andExpect(status().isOk()).andReturn());
            assertThat(r.path("chunks").size()).as(mode).isPositive();
            r.path("chunks").forEach(ch -> assertThat(ch.path("source").asText()).as(mode).startsWith("upload:hr-handbook/"));
        }
        JsonNode k8s = body(mvc.perform(ip(post("/api/v1/search"), "10.0.0.9").contentType("application/json")
                .content("{\"question\":\"annual leave senior days\",\"mode\":\"vector\"}")).andExpect(status().isOk()).andReturn());
        k8s.path("chunks").forEach(ch -> assertThat(ch.path("source").asText()).startsWith("k8s:"));

        JsonNode a = body(mvc.perform(ip(post("/api/v1/ask"), "10.0.0.10").contentType("application/json")
                .content("{\"question\":\"How many leave days do senior staff get?\",\"mode\":\"keyword\",\"collection\":\"hr-handbook\"}"))
                .andExpect(status().isOk()).andReturn());
        assertThat(a.path("context").get(0).path("content").asText()).contains("Grade: Senior; Days: 28");
        assertThat(jdbc.queryForObject("SELECT collection_id FROM questions ORDER BY id DESC LIMIT 1", String.class)).isEqualTo("hr-handbook");

        JsonNode list = body(mvc.perform(get("/api/v1/collections/hr-handbook")).andExpect(status().isOk()).andReturn());
        assertThat(list.path("documents")).hasSize(2);
        assertThat(list.path("documents").get(0).path("fileType").asText()).isEqualTo("docx"); // listed by title
        long docId = list.path("documents").get(1).path("id").asLong();
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete("/api/v1/admin/documents/" + docId)
                .header("Authorization", "Bearer " + TOKEN)).andExpect(status().isNoContent());
        mvc.perform(ip(post("/api/v1/ask"), "10.0.0.10").contentType("application/json")
                .content("{\"question\":\"x\",\"collection\":\"nope\"}")).andExpect(status().isNotFound());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete("/api/v1/admin/collections/kubernetes")
                .header("Authorization", "Bearer " + TOKEN)).andExpect(status().isConflict());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete("/api/v1/admin/collections/hr-handbook")
                .header("Authorization", "Bearer " + TOKEN)).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM documents WHERE source LIKE 'upload:hr-handbook/%'", Integer.class)).isZero();
    }

    @Test
    @Order(9)
    void evaluationRunsInTheBackgroundAndReports() throws Exception {
        mvc.perform(post("/api/v1/admin/eval").header("Authorization", "Bearer " + TOKEN).contentType("application/json")
                .content("{\"mode\":\"hybrid\"}")).andExpect(status().isBadRequest());
        JsonNode started = body(mvc.perform(post("/api/v1/admin/eval").header("Authorization", "Bearer " + TOKEN).contentType("application/json")
                .content("{\"mode\":\"keyword\",\"answers\":true,\"judge\":true,\"maxCostUsd\":1}")).andExpect(status().isAccepted()).andReturn());
        long id = started.path("runId").asLong();
        await().atMost(Duration.ofSeconds(30)).until(() -> !body(mvc.perform(get("/api/v1/eval/runs/" + id)).andReturn())
                .path("run").path("status").asText().equals("RUNNING"));
        JsonNode run = body(mvc.perform(get("/api/v1/eval/runs/" + id)).andReturn());
        assertThat(run.path("run").path("status").asText()).isEqualTo("SUCCEEDED");
        assertThat(run.path("results")).hasSize(3);
        JsonNode m = run.path("metrics");
        assertThat(m.path("recall_at_5").path("value").path("value").asDouble()).isEqualTo(1.0);
        assertThat(m.path("abstain_accuracy").path("value").path("value").asDouble()).isEqualTo(1.0);
        assertThat(m.path("invalid_citation_rate").path("value").path("value").asDouble()).isEqualTo(1.0);
        assertThat(m.path("faithfulness_llm_judged").path("value").path("value").asDouble()).isEqualTo(0.5);
        assertThat(run.path("run").path("config").path("chatModel").asText()).isNotBlank();

        String report = mvc.perform(get("/api/v1/eval/report")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(report).contains("| Recall@5 |").contains("keyword (run " + id + ")").contains("LLM-judged");
    }

    @Test
    @Order(10)
    void securityHeadersAndStatus() throws Exception {
        JsonNode s = body(mvc.perform(get("/api/v1/status")).andExpect(status().isOk())
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().exists("Content-Security-Policy")).andReturn());
        assertThat(s.path("documents").asInt()).isEqualTo(2);
    }

    private static MockHttpServletRequestBuilder ip(MockHttpServletRequestBuilder b, String addr) {
        return b.with(r -> {
            r.setRemoteAddr(addr);
            return r;
        });
    }

    private JsonNode body(MvcResult r) throws Exception {
        return json.readTree(r.getResponse().getContentAsString());
    }

    private String code(MvcResult r) throws Exception {
        return body(r).path("code").asText();
    }
}
