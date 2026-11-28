package com.ragsystem.retrieval;

import com.ragsystem.ai.ModelGateway;
import com.ragsystem.config.RagProperties;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Runs one retrieval mode and reports what it cost and how long each stage took. */
@Service
public class Retriever {

    private final SearchRepository search;
    private final ModelGateway models;
    private final LlmReranker reranker;
    private final RagProperties.Retrieval cfg;

    public Retriever(SearchRepository search, ModelGateway models, LlmReranker reranker, RagProperties props) {
        this.search = search;
        this.models = models;
        this.reranker = reranker;
        this.cfg = props.retrieval();
    }

    public record Retrieval(List<RetrievedChunk> chunks, BigDecimal costUsd, Map<String, Long> stageMs, boolean rerankParsed) { }

    /** @param limit how many chunks to return, in final order */
    public Retrieval retrieve(String collectionId, String query, RetrievalMode mode, int limit) {
        Map<String, Long> ms = new LinkedHashMap<>();
        BigDecimal cost = BigDecimal.ZERO;
        int pool = mode == RetrievalMode.HYBRID_RERANK ? Math.max(limit, cfg.rerankCandidates()) : limit;
        int candidates = Math.max(cfg.candidates(), pool);

        List<RetrievedChunk> kw = List.of();
        List<RetrievedChunk> vec = List.of();
        if (mode != RetrievalMode.VECTOR) {
            long t = System.nanoTime();
            kw = search.keyword(collectionId, query, mode == RetrievalMode.KEYWORD ? limit : candidates);
            ms.put("keyword", elapsed(t));
        }
        if (mode.usesEmbeddings()) {
            long t = System.nanoTime();
            ModelGateway.Embeddings e = models.embed(List.of(query));
            ms.put("embed", elapsed(t));
            cost = cost.add(e.costUsd());
            t = System.nanoTime();
            vec = search.vector(collectionId, e.vectors().getFirst(), mode == RetrievalMode.VECTOR ? limit : candidates, cfg.hnswEfSearch());
            ms.put("vector", elapsed(t));
        }

        List<RetrievedChunk> out = switch (mode) {
            case KEYWORD -> rank(kw, true);
            case VECTOR -> rank(vec, false);
            case HYBRID, HYBRID_RERANK -> ReciprocalRankFusion.fuse(kw, vec, cfg.rrfK(), pool);
        };
        boolean parsed = true;
        if (mode == RetrievalMode.HYBRID_RERANK) {
            long t = System.nanoTime();
            LlmReranker.Result r = reranker.rerank(query, out);
            ms.put("rerank", elapsed(t));
            cost = cost.add(r.costUsd());
            out = r.chunks();
            parsed = r.parsed();
        }
        return new Retrieval(out.size() > limit ? List.copyOf(out.subList(0, limit)) : out, cost, ms, parsed);
    }

    private static List<RetrievedChunk> rank(List<RetrievedChunk> list, boolean keyword) {
        java.util.ArrayList<RetrievedChunk> out = new java.util.ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            out.add(keyword ? list.get(i).withRanks(i + 1, null) : list.get(i).withRanks(null, i + 1));
        }
        return out;
    }

    private static long elapsed(long start) {
        return (System.nanoTime() - start) / 1_000_000;
    }
}
