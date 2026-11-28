package com.ragsystem.eval;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ragsystem.answer.AnswerService;
import com.ragsystem.collection.Collection;
import com.ragsystem.collection.CollectionService;
import com.ragsystem.common.ApiException;
import com.ragsystem.config.RagProperties;
import com.ragsystem.retrieval.RetrievalMode;
import com.ragsystem.retrieval.RetrievedChunk;
import com.ragsystem.retrieval.Retriever;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Runs the labelled question set through one retrieval mode, optionally generating and judging answers,
 * and stores every per-question result. Runs on the server in the background, one at a time, and stops
 * early (status STOPPED_BUDGET) once it has spent its cost cap.
 */
@Service
public class EvalService {

    private static final Logger log = LoggerFactory.getLogger(EvalService.class);
    static final int RETRIEVE_K = 10;

    private final Retriever retriever;
    private final AnswerService answers;
    private final FaithfulnessJudge judge;
    private final EvalRepository repo;
    private final RagProperties props;
    private final ObjectMapper json;
    private final AtomicBoolean running = new AtomicBoolean();
    private final CollectionService collections;
    /** The labelled question set is about the bundled Kubernetes docs, so evaluation always runs on that collection. */
    private Collection collection;

    public EvalService(Retriever retriever, AnswerService answers, FaithfulnessJudge judge, EvalRepository repo,
                       RagProperties props, ObjectMapper json, CollectionService collections) {
        this.collections = collections;
        this.retriever = retriever;
        this.answers = answers;
        this.judge = judge;
        this.repo = repo;
        this.props = props;
        this.json = json;
    }

    @PostConstruct
    void cleanUp() {
        int n = repo.failStale();
        if (n > 0) {
            log.warn("Marked {} interrupted evaluation run(s) as FAILED", n);
        }
    }

    public QuestionSet questions() {
        try {
            return QuestionSet.load(Path.of(props.evalQuestions()), json);
        } catch (IOException e) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "NO_QUESTION_SET", "Question set not readable: " + e.getMessage());
        }
    }

    public boolean running() {
        return running.get();
    }

    public record Options(RetrievalMode mode, boolean answers, boolean judge, BigDecimal maxCostUsd, Integer limit) { }

    /** @return the new run's id; the work continues in the background */
    public long start(Options o) {
        if (o.judge() && !o.answers()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "JUDGE_NEEDS_ANSWERS", "The faithfulness judge needs answers=true");
        }
        QuestionSet set = questions();
        collection = collections.require(CollectionService.KUBERNETES);
        if (!running.compareAndSet(false, true)) {
            throw new ApiException(HttpStatus.CONFLICT, "EVAL_RUNNING", "An evaluation run is already in progress");
        }
        try {
            List<QuestionSet.Question> qs = o.limit() == null ? set.questions()
                    : set.questions().subList(0, Math.min(o.limit(), set.questions().size()));
            long id = repo.create(o.mode().name(), o.answers(), o.judge(), set.version() + (o.limit() == null ? "" : "/first" + qs.size()), config(o));
            Thread.ofVirtual().name("eval-" + id).start(() -> {
                try {
                    execute(id, qs, o);
                } finally {
                    running.set(false);
                }
            });
            return id;
        } catch (RuntimeException e) {
            running.set(false);
            throw e;
        }
    }

    private Map<String, Object> config(Options o) {
        Map<String, Object> c = new LinkedHashMap<>();
        c.put("collection", CollectionService.KUBERNETES);
        c.put("promptVersion", com.ragsystem.answer.AnswerPrompt.VERSION);
        c.put("chatModel", props.models().chat());
        c.put("embeddingModel", props.models().embedding());
        c.put("judgeModel", o.judge() ? props.models().judge() : null);
        c.put("retrieveK", RETRIEVE_K);
        c.put("contextChunks", props.retrieval().contextChunks());
        c.put("candidates", props.retrieval().candidates());
        c.put("rerankCandidates", props.retrieval().rerankCandidates());
        c.put("rrfK", props.retrieval().rrfK());
        c.put("chunking", props.chunking());
        c.put("maxCostUsd", o.maxCostUsd());
        return c;
    }

    void execute(long runId, List<QuestionSet.Question> qs, Options o) {
        AtomicReference<BigDecimal> spent = new AtomicReference<>(BigDecimal.ZERO);
        AtomicBoolean overBudget = new AtomicBoolean();
        List<EvalResult> done = java.util.Collections.synchronizedList(new ArrayList<>());
        Semaphore slots = new Semaphore(props.evalConcurrency());
        String error = null;
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<?>> futures = new ArrayList<>();
            for (QuestionSet.Question q : qs) {
                futures.add(pool.submit(() -> {
                    slots.acquireUninterruptibly();
                    try {
                        if (o.maxCostUsd() != null && spent.get().compareTo(o.maxCostUsd()) >= 0) {
                            overBudget.set(true);
                            return;
                        }
                        EvalResult r = evaluate(q, o);
                        spent.accumulateAndGet(r.costUsd(), BigDecimal::add);
                        repo.insert(runId, r);
                        done.add(r);
                    } finally {
                        slots.release();
                    }
                }));
            }
            for (Future<?> f : futures) {
                try {
                    f.get();
                } catch (java.util.concurrent.ExecutionException e) {
                    Throwable c = e.getCause();
                    error = c.getMessage() == null ? c.getClass().getSimpleName() : c.getMessage();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    error = "interrupted";
                }
            }
        }
        String status = error != null ? "FAILED" : overBudget.get() ? "STOPPED_BUDGET" : "SUCCEEDED";
        repo.finish(runId, status, done.isEmpty() ? null : Metrics.compute(new ArrayList<>(done)), spent.get(), error);
        log.info("Evaluation run {} ({}) finished: {} questions, status {}, cost ${}", runId, o.mode(), done.size(), status, spent.get());
    }

    EvalResult evaluate(QuestionSet.Question q, Options o) {
        long start = System.nanoTime();
        Retriever.Retrieval r = retriever.retrieve(collection.id(), q.question(), o.mode(), RETRIEVE_K);
        Set<String> gold = new HashSet<>(q.goldSources());
        List<EvalResult.Hit> hits = new ArrayList<>();
        Integer firstGold = null;
        for (int i = 0; i < r.chunks().size(); i++) {
            RetrievedChunk c = r.chunks().get(i);
            boolean g = gold.contains(c.source());
            hits.add(new EvalResult.Hit(i + 1, c.chunkId(), c.source(), g));
            if (g && firstGold == null) {
                firstGold = i + 1;
            }
        }
        BigDecimal cost = r.costUsd();
        if (!o.answers()) {
            return new EvalResult(q.id(), q.answerable(), hits, firstGold, null, null, null, null, null, null, null, null,
                    cost, ms(start));
        }
        AnswerService.Answer a = answers.answerFrom(collection, q.question(), r, start);
        cost = a.costUsd(); // includes the retrieval cost already
        Boolean passed = null;
        String detail;
        if (q.answerable()) {
            AnswerCheck.Result c = a.abstained() ? new AnswerCheck.Result(false, "abstained") : AnswerCheck.check(a.answer(), q.must());
            passed = c.passed();
            detail = c.detail();
        } else {
            detail = a.abstained() ? "correctly abstained" : "answered an unanswerable question";
        }
        EvalResult.Cited cited = null;
        Double precision = null;
        if (!a.abstained()) {
            List<Integer> valid = a.citations().stream().map(AnswerService.Citation::n).toList();
            int goldCited = (int) a.citations().stream().filter(c -> gold.contains(c.source())).count();
            cited = new EvalResult.Cited(valid, a.invalidCitations(), goldCited);
            if (q.answerable() && !valid.isEmpty()) {
                precision = (double) goldCited / valid.size();
            }
        }
        int latency = ms(start); // the answer path only: judging is not part of serving a question
        Double faith = null;
        String notes = null;
        if (o.judge() && !a.abstained()) {
            FaithfulnessJudge.Verdict v = judge.judge(q.question(), a.answer(), a.context());
            faith = v.score();
            notes = v.notes();
            cost = cost.add(v.costUsd());
        }
        return new EvalResult(q.id(), q.answerable(), hits, firstGold, a.answer(), a.abstained(), passed, detail, cited,
                precision, faith, notes, cost, latency);
    }

    private static int ms(long start) {
        return (int) ((System.nanoTime() - start) / 1_000_000);
    }
}
