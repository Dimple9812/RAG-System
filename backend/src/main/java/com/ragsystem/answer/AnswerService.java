package com.ragsystem.answer;

import com.ragsystem.ai.ModelGateway;
import com.ragsystem.collection.Collection;
import com.ragsystem.config.RagProperties;
import com.ragsystem.retrieval.RetrievalMode;
import com.ragsystem.retrieval.RetrievedChunk;
import com.ragsystem.retrieval.Retriever;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Retrieve, then answer from the top passages only, then check the citations against what was given. */
@Service
public class AnswerService {

    private final Retriever retriever;
    private final ModelGateway models;
    private final RagProperties props;

    public AnswerService(Retriever retriever, ModelGateway models, RagProperties props) {
        this.retriever = retriever;
        this.models = models;
        this.props = props;
    }

    public record Citation(int n, String title, String url, String headingPath, String source, String snippet) { }

    public record Answer(String answer, boolean abstained, List<Citation> citations, List<Integer> invalidCitations,
                         List<RetrievedChunk> context, BigDecimal costUsd, Map<String, Long> stageMs,
                         int inputTokens, int outputTokens, String finishReason) { }

    public Answer answer(Collection collection, String question, RetrievalMode mode) {
        long start = System.nanoTime();
        return answerFrom(collection, question, retriever.retrieve(collection.id(), question, mode, props.retrieval().contextChunks()), start);
    }

    /** Answer from an existing retrieval (its first context-chunks results), e.g. one the evaluator already scored. */
    public Answer answerFrom(Collection collection, String question, Retriever.Retrieval r, long startNanos) {
        long start = startNanos;
        Map<String, Long> ms = new LinkedHashMap<>(r.stageMs());
        int k = Math.min(props.retrieval().contextChunks(), r.chunks().size());
        List<RetrievedChunk> context = List.copyOf(r.chunks().subList(0, k));
        BigDecimal cost = r.costUsd();

        if (context.isEmpty()) {
            ms.put("total", (System.nanoTime() - start) / 1_000_000);
            return new Answer(AnswerPrompt.ABSTAIN, true, List.of(), List.of(), context, cost, ms, 0, 0, "no_context");
        }
        long t = System.nanoTime();
        ModelGateway.Completion c = models.chat(AnswerPrompt.system(collection.name()), AnswerPrompt.user(question, context), 700);
        ms.put("generate", (System.nanoTime() - t) / 1_000_000);
        cost = cost.add(c.costUsd());

        String text = c.text().strip();
        boolean abstained = AnswerPrompt.isAbstention(text);
        Citations.Parsed parsed = Citations.parse(text, context.size());
        List<Citation> citations = new ArrayList<>();
        if (!abstained) {
            for (int n : parsed.valid()) {
                RetrievedChunk ch = context.get(n - 1);
                citations.add(new Citation(n, ch.title(), ch.url(), ch.headingPath(), ch.source(), snippet(ch.content())));
            }
        }
        ms.put("total", (System.nanoTime() - start) / 1_000_000);
        return new Answer(abstained ? AnswerPrompt.ABSTAIN : text, abstained, citations, parsed.invalid(), context, cost, ms,
                c.inputTokens(), c.outputTokens(), c.finishReason());
    }

    static String snippet(String content) {
        String s = content.replaceAll("\\s+", " ").strip();
        return s.length() > 280 ? s.substring(0, 280) + "…" : s;
    }
}
