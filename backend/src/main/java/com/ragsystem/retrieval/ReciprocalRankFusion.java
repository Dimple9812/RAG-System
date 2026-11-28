package com.ragsystem.retrieval;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reciprocal rank fusion (Cormack et al., 2009): score = sum over lists of 1 / (k + rank).
 * Uses ranks only, so BM25-style and cosine scores never need to be put on one scale.
 */
public final class ReciprocalRankFusion {
    private ReciprocalRankFusion() {
    }

    public static List<RetrievedChunk> fuse(List<RetrievedChunk> keyword, List<RetrievedChunk> vector, int k, int limit) {
        Map<Long, RetrievedChunk> byId = new LinkedHashMap<>();
        Map<Long, Double> score = new LinkedHashMap<>();
        Map<Long, Integer> kwRank = new LinkedHashMap<>();
        Map<Long, Integer> vecRank = new LinkedHashMap<>();
        for (int i = 0; i < keyword.size(); i++) {
            RetrievedChunk c = keyword.get(i);
            byId.putIfAbsent(c.chunkId(), c);
            kwRank.put(c.chunkId(), i + 1);
            score.merge(c.chunkId(), 1.0 / (k + i + 1), Double::sum);
        }
        for (int i = 0; i < vector.size(); i++) {
            RetrievedChunk c = vector.get(i);
            byId.putIfAbsent(c.chunkId(), c);
            vecRank.put(c.chunkId(), i + 1);
            score.merge(c.chunkId(), 1.0 / (k + i + 1), Double::sum);
        }
        List<RetrievedChunk> out = new ArrayList<>();
        for (Map.Entry<Long, RetrievedChunk> e : byId.entrySet()) {
            long id = e.getKey();
            out.add(e.getValue().withScore(score.get(id)).withRanks(kwRank.get(id), vecRank.get(id)));
        }
        // ties (common: rank 3 in one list == rank 3 in the other) broken by best single rank, then id, so results are deterministic
        out.sort(Comparator.comparingDouble(RetrievedChunk::score).reversed()
                .thenComparingInt(c -> Math.min(c.keywordRank() == null ? Integer.MAX_VALUE : c.keywordRank(),
                        c.vectorRank() == null ? Integer.MAX_VALUE : c.vectorRank()))
                .thenComparingLong(RetrievedChunk::chunkId));
        return out.size() > limit ? out.subList(0, limit) : out;
    }
}
