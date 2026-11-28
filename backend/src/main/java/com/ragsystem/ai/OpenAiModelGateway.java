package com.ragsystem.ai;

import com.ragsystem.common.ApiException;
import com.ragsystem.config.RagProperties;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.OpenAiEmbeddingModel;
import org.springframework.ai.openai.OpenAiEmbeddingOptions;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Spring AI's OpenAI models, with prices from configuration. The chat model is copied with EMPTY
 * default options: Spring AI's defaults include temperature 0.7, which some current models reject,
 * and per-call options only ever add what is set here.
 */
@Component
public class OpenAiModelGateway implements ModelGateway {

    private static final BigDecimal MILLION = BigDecimal.valueOf(1_000_000);
    private static final java.util.regex.Pattern SECRET = java.util.regex.Pattern.compile("\\bsk-[A-Za-z0-9_*-]{6,}|(?i)bearer\\s+\\S+");

    private final OpenAiChatModel chat;
    private final OpenAiEmbeddingModel embeddings;
    private final RagProperties.Models models;

    public OpenAiModelGateway(OpenAiChatModel chatModel, OpenAiEmbeddingModel embeddingModel, RagProperties props) {
        this.chat = chatModel.mutate().defaultOptions(OpenAiChatOptions.builder().build()).build();
        this.embeddings = embeddingModel;
        this.models = props.models();
    }

    @Override
    public Embeddings embed(List<String> texts) {
        EmbeddingResponse r;
        try {
            r = embeddings.call(new EmbeddingRequest(texts, OpenAiEmbeddingOptions.builder()
                    .model(models.embedding()).dimensions(models.embeddingDimensions()).build()));
        } catch (RuntimeException e) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "EMBEDDING_FAILED", "The embedding provider failed: " + rootMessage(e));
        }
        List<float[]> vectors = new ArrayList<>(texts.size());
        r.getResults().forEach(res -> vectors.add(res.getOutput()));
        if (vectors.size() != texts.size()) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "EMBEDDING_FAILED", "Provider returned " + vectors.size() + " vectors for " + texts.size() + " texts");
        }
        Usage usage = r.getMetadata() == null ? null : r.getMetadata().getUsage();
        long tokens = usage == null || usage.getPromptTokens() == null ? estimateTokens(texts) : usage.getPromptTokens();
        return new Embeddings(vectors, tokens, cost(tokens, models.embeddingPricePer1m(), 0, BigDecimal.ZERO));
    }

    @Override
    public Completion chat(String system, String user, int maxOutputTokens) {
        return complete(models.chat(), models.chatInputPricePer1m(), models.chatOutputPricePer1m(), system, user, maxOutputTokens);
    }

    @Override
    public Completion judge(String system, String user, int maxOutputTokens) {
        return complete(models.judge(), models.judgeInputPricePer1m(), models.judgeOutputPricePer1m(), system, user, maxOutputTokens);
    }

    private Completion complete(String model, BigDecimal inPrice, BigDecimal outPrice, String system, String user, int maxTokens) {
        ChatResponse r;
        try {
            r = chat.call(new Prompt(List.of(new SystemMessage(system), new UserMessage(user)),
                    OpenAiChatOptions.builder().model(model)
                            // reasoning models count their thinking in this limit, so it must leave room
                            .maxCompletionTokens(Math.max(maxTokens, models.chatMaxOutputTokens()))
                            .build()));
        } catch (RuntimeException e) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "MODEL_FAILED", "The language model failed: " + rootMessage(e));
        }
        String text = r.getResult() == null || r.getResult().getOutput() == null ? ""
                : Objects.requireNonNullElse(r.getResult().getOutput().getText(), "");
        String finish = r.getResult() == null || r.getResult().getMetadata() == null ? null : r.getResult().getMetadata().getFinishReason();
        Usage usage = r.getMetadata() == null ? null : r.getMetadata().getUsage();
        int in = usage == null || usage.getPromptTokens() == null ? (system.length() + user.length()) / 4 : usage.getPromptTokens();
        int out = usage == null || usage.getCompletionTokens() == null ? text.length() / 4 : usage.getCompletionTokens();
        return new Completion(text, in, out, cost(in, inPrice, out, outPrice), finish);
    }

    static BigDecimal cost(long in, BigDecimal inPrice, long out, BigDecimal outPrice) {
        return BigDecimal.valueOf(in).multiply(inPrice).add(BigDecimal.valueOf(out).multiply(outPrice))
                .divide(MILLION, 8, RoundingMode.HALF_UP);
    }

    private static long estimateTokens(List<String> texts) {
        return texts.stream().mapToLong(t -> t.length() / 4 + 1).sum();
    }

    private static String rootMessage(Throwable t) {
        while (t.getCause() != null && t.getCause() != t) {
            t = t.getCause();
        }
        String m = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
        // Provider errors can echo the API key ("Incorrect API key provided: sk-..."): never pass it on
        m = SECRET.matcher(m).replaceAll("[REDACTED]");
        return m.length() > 300 ? m.substring(0, 300) : m;
    }
}
