package com.ragsystem.eval;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ragsystem.ai.ModelGateway;
import com.ragsystem.retrieval.RetrievedChunk;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * LLM-judged faithfulness: the (stronger) judge model splits the answer into factual claims and marks
 * each as supported or not by the passages the answer was given. Score = supported / claims.
 * This is a model's judgement, not ground truth, and is always reported as such.
 */
@Component
public class FaithfulnessJudge {

    static final String SYSTEM = """
            You check whether an answer is supported by source passages. Break the answer into its distinct factual claims \
            (ignore citation markers and filler). For each claim decide if the passages state or directly imply it.
            Reply with only JSON: {"claims": <int>, "supported": <int>, "unsupported": ["<short claim>", ...]}""";
    private static final Pattern OBJ = Pattern.compile("\\{.*}", Pattern.DOTALL);

    private final ModelGateway models;
    private final ObjectMapper json;

    public FaithfulnessJudge(ModelGateway models, ObjectMapper json) {
        this.models = models;
        this.json = json;
    }

    public record Verdict(Double score, String notes, BigDecimal costUsd) { }

    public Verdict judge(String question, String answer, List<RetrievedChunk> context) {
        StringBuilder u = new StringBuilder("Passages:\n");
        for (int i = 0; i < context.size(); i++) {
            u.append("\n[").append(i + 1).append("] ").append(context.get(i).content()).append('\n');
        }
        u.append("\nQuestion: ").append(question).append("\n\nAnswer to check:\n").append(answer);
        ModelGateway.Completion c = models.judge(SYSTEM, u.toString(), 600);
        Matcher m = OBJ.matcher(c.text());
        if (!m.find()) {
            return new Verdict(null, "judge reply was not JSON", c.costUsd());
        }
        try {
            JsonNode n = json.readTree(m.group());
            int claims = n.path("claims").asInt(0);
            int supported = Math.min(claims, Math.max(0, n.path("supported").asInt(0)));
            String notes = n.path("unsupported").isArray() && !n.path("unsupported").isEmpty()
                    ? "unsupported: " + n.path("unsupported").toString() : null;
            return new Verdict(claims == 0 ? null : (double) supported / claims, notes, c.costUsd());
        } catch (Exception e) {
            return new Verdict(null, "judge reply was not valid JSON", c.costUsd());
        }
    }
}
