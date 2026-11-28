package com.ragsystem.retrieval;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ragsystem.ai.ModelGateway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Listwise re-ranking with the chat model: it sees the question and numbered candidate passages and
 * returns the numbers of the relevant ones, best first. Candidates it leaves out keep their fused
 * order after the ones it picked, so a bad or empty reply can only reorder, never lose, results.
 */
@Component
public class LlmReranker {

    private static final Logger log = LoggerFactory.getLogger(LlmReranker.class);
    private static final int PASSAGE_CHARS = 700;
    private static final Pattern JSON_ARRAY = Pattern.compile("\\[[\\d,\\s]*]");

    static final String SYSTEM = """
            You rank documentation passages by how useful they are for answering a question.
            Reply with only a JSON array of passage numbers, most useful first, for example [3, 1, 7].
            Include every passage that helps answer the question; leave out passages that don't.""";

    private final ModelGateway models;
    private final ObjectMapper json;

    public LlmReranker(ModelGateway models, ObjectMapper json) {
        this.models = models;
        this.json = json;
    }

    public record Result(List<RetrievedChunk> chunks, BigDecimal costUsd, boolean parsed) { }

    public Result rerank(String question, List<RetrievedChunk> candidates) {
        if (candidates.size() <= 1) {
            return new Result(candidates, BigDecimal.ZERO, true);
        }
        StringBuilder user = new StringBuilder("Question: ").append(question).append("\n\nPassages:\n");
        for (int i = 0; i < candidates.size(); i++) {
            RetrievedChunk c = candidates.get(i);
            String body = c.content().length() > PASSAGE_CHARS ? c.content().substring(0, PASSAGE_CHARS) + "…" : c.content();
            user.append("\n[").append(i + 1).append("] ").append(c.headingPath()).append("\n").append(body).append('\n');
        }
        ModelGateway.Completion r = models.chat(SYSTEM, user.toString(), 400);
        List<Integer> order = parse(r.text(), candidates.size());
        if (order.isEmpty()) {
            log.warn("Re-rank reply had no usable ranking; keeping fused order");
        }
        return new Result(apply(candidates, order), r.costUsd(), !order.isEmpty());
    }

    /** Valid, de-duplicated 1-based indices from the reply. */
    List<Integer> parse(String reply, int n) {
        Set<Integer> out = new LinkedHashSet<>();
        Matcher m = JSON_ARRAY.matcher(reply == null ? "" : reply);
        if (m.find()) {
            try {
                for (JsonNode x : json.readTree(m.group())) {
                    int i = x.asInt(-1);
                    if (i >= 1 && i <= n) {
                        out.add(i);
                    }
                }
            } catch (Exception ignored) {
                // fall through: empty ranking
            }
        }
        return new ArrayList<>(out);
    }

    static List<RetrievedChunk> apply(List<RetrievedChunk> candidates, List<Integer> order) {
        List<RetrievedChunk> out = new ArrayList<>(candidates.size());
        Set<Integer> used = new LinkedHashSet<>(order);
        for (int idx : order) {
            out.add(candidates.get(idx - 1));
        }
        for (int i = 1; i <= candidates.size(); i++) {
            if (!used.contains(i)) {
                out.add(candidates.get(i - 1));
            }
        }
        List<RetrievedChunk> ranked = new ArrayList<>(out.size());
        for (int i = 0; i < out.size(); i++) {
            ranked.add(out.get(i).withRerankRank(i + 1).withScore(1.0 / (i + 1)));
        }
        return ranked;
    }
}
