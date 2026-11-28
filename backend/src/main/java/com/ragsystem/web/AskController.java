package com.ragsystem.web;

import com.ragsystem.answer.AnswerService;
import com.ragsystem.answer.BudgetGuard;
import com.ragsystem.answer.QuestionLog;
import com.ragsystem.collection.Collection;
import com.ragsystem.collection.CollectionService;
import com.ragsystem.common.ApiException;
import com.ragsystem.config.RagProperties;
import com.ragsystem.ingest.IngestionRepository;
import com.ragsystem.ingest.IngestionService;
import com.ragsystem.retrieval.RetrievalMode;
import com.ragsystem.retrieval.Retriever;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/v1")
public class AskController {

    private final AnswerService answers;
    private final Retriever retriever;
    private final BudgetGuard budget;
    private final RateLimiter limiter;
    private final QuestionLog log;
    private final IngestionRepository index;
    private final IngestionService ingestion;
    private final RagProperties props;
    private final CollectionService collections;

    public AskController(CollectionService collections, AnswerService answers, Retriever retriever, BudgetGuard budget, RateLimiter limiter, QuestionLog log,
                         IngestionRepository index, IngestionService ingestion, RagProperties props) {
        this.collections = collections;
        this.answers = answers;
        this.retriever = retriever;
        this.budget = budget;
        this.limiter = limiter;
        this.log = log;
        this.index = index;
        this.ingestion = ingestion;
        this.props = props;
    }

    public record AskRequest(@NotBlank String question, RetrievalMode mode, String collection) { }

    @PostMapping("/ask")
    public ResponseEntity<AnswerService.Answer> ask(@Valid @RequestBody AskRequest req, HttpServletRequest http) {
        String q = validQuestion(req.question());
        RetrievalMode mode = req.mode() == null ? RetrievalMode.HYBRID : req.mode();
        Collection c = collections.require(req.collection());
        guard(http);
        AnswerService.Answer a = answers.answer(c, q, mode);
        log.record(c.id(), q, mode, a, ClientIp.hash(http));
        return ResponseEntity.ok(a);
    }

    /** Retrieval only (no answer): shows what each mode would put in front of the model. */
    @PostMapping("/search")
    public Map<String, Object> search(@Valid @RequestBody AskRequest req, HttpServletRequest http) {
        String q = validQuestion(req.question());
        RetrievalMode mode = req.mode() == null ? RetrievalMode.HYBRID : req.mode();
        Collection c = collections.require(req.collection());
        if (mode.usesEmbeddings()) {
            guard(http);
        }
        Retriever.Retrieval r = retriever.retrieve(c.id(), q, mode, 10);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("collection", c.id());
        out.put("mode", mode);
        out.put("chunks", r.chunks());
        out.put("costUsd", r.costUsd());
        out.put("stageMs", r.stageMs());
        return out;
    }

    @GetMapping("/status")
    public Map<String, Object> status() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("collections", collections.all());
        out.put("documents", index.countDocuments());
        out.put("chunks", index.countChunks());
        out.put("ingesting", ingestion.running());
        out.put("models", Map.of("chat", props.models().chat(), "embedding", props.models().embedding(), "judge", props.models().judge()));
        out.put("dailyBudgetUsd", budget.cap());
        out.put("spentTodayUsd", budget.spentToday());
        out.put("limits", Map.of("asksPerMinute", props.limits().asksPerMinute(), "asksPerDay", props.limits().asksPerDay()));
        return out;
    }

    private String validQuestion(String raw) {
        String q = raw.strip();
        if (q.length() > props.limits().maxQuestionChars()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "QUESTION_TOO_LONG",
                    "Questions are limited to " + props.limits().maxQuestionChars() + " characters");
        }
        return q;
    }

    private void guard(HttpServletRequest http) {
        long wait = limiter.tryAsk(ClientIp.of(http));
        if (wait > 0) {
            throw new RetryAfter(wait);
        }
        budget.check();
    }

    /** 429 with a Retry-After header. */
    static final class RetryAfter extends ApiException {
        final long seconds;

        RetryAfter(long seconds) {
            super(HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED", "Too many questions from your address; try again in " + seconds + " s");
            this.seconds = seconds;
        }
    }

    @org.springframework.web.bind.annotation.ExceptionHandler(RetryAfter.class)
    ResponseEntity<org.springframework.http.ProblemDetail> retryAfter(RetryAfter e) {
        org.springframework.http.ProblemDetail pd = org.springframework.http.ProblemDetail.forStatusAndDetail(e.status(), e.getMessage());
        pd.setProperty("code", e.code());
        return ResponseEntity.status(e.status()).header(HttpHeaders.RETRY_AFTER, String.valueOf(e.seconds)).body(pd);
    }
}
