package com.ragsystem.retrieval;

/**
 * One retrieved chunk. Ranks are 1-based positions in each retriever's list (null when that
 * retriever didn't return it); score is the final ordering score of the mode used.
 */
public record RetrievedChunk(long chunkId, String source, String title, String url, String headingPath, String content,
                             double score, Integer keywordRank, Integer vectorRank, Integer rerankRank) {

    public RetrievedChunk withScore(double s) {
        return new RetrievedChunk(chunkId, source, title, url, headingPath, content, s, keywordRank, vectorRank, rerankRank);
    }

    public RetrievedChunk withRanks(Integer kw, Integer vec) {
        return new RetrievedChunk(chunkId, source, title, url, headingPath, content, score, kw, vec, rerankRank);
    }

    public RetrievedChunk withRerankRank(int r) {
        return new RetrievedChunk(chunkId, source, title, url, headingPath, content, score, keywordRank, vectorRank, r);
    }
}
