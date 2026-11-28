package com.ragsystem.web;

import com.ragsystem.common.ApiException;
import com.ragsystem.eval.EvalReport;
import com.ragsystem.eval.EvalRepository;
import com.ragsystem.eval.EvalService;
import com.ragsystem.eval.Metrics;
import com.ragsystem.retrieval.RetrievalMode;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Starting a run needs the admin token; reading results is public (they contain no user data). */
@RestController
@RequestMapping("/api/v1")
public class EvalController {

    private final EvalService eval;
    private final EvalRepository repo;
    private final EvalReport report;
    private final AdminAuth auth;

    public EvalController(EvalService eval, EvalRepository repo, EvalReport report, AdminAuth auth) {
        this.eval = eval;
        this.repo = repo;
        this.report = report;
        this.auth = auth;
    }

    public record StartRequest(RetrievalMode mode, Boolean answers, Boolean judge, BigDecimal maxCostUsd, Integer limit) { }

    @PostMapping("/admin/eval")
    public ResponseEntity<Map<String, Object>> start(@RequestBody StartRequest req, HttpServletRequest http) {
        auth.require(http);
        if (req.mode() == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "MODE_REQUIRED", "mode is required: keyword, vector, hybrid or hybrid_rerank");
        }
        if (req.maxCostUsd() == null || req.maxCostUsd().signum() <= 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "MAX_COST_REQUIRED", "maxCostUsd (> 0) is required so a run can't overspend");
        }
        long id = eval.start(new EvalService.Options(req.mode(), Boolean.TRUE.equals(req.answers()), Boolean.TRUE.equals(req.judge()),
                req.maxCostUsd(), req.limit()));
        return ResponseEntity.accepted().body(Map.of("runId", id, "status", "RUNNING"));
    }

    @GetMapping("/eval/runs")
    public List<EvalRepository.Run> runs() {
        return repo.runs(50);
    }

    @GetMapping("/eval/runs/{id}")
    public Map<String, Object> run(@PathVariable long id) {
        EvalRepository.Run r = repo.run(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "RUN_NOT_FOUND", "No run " + id));
        var results = repo.results(id);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("run", r);
        // live metrics while a run is in progress
        out.put("metrics", r.metrics() != null ? r.metrics() : results.isEmpty() ? null : Metrics.compute(results));
        out.put("completed", results.size());
        out.put("results", results);
        return out;
    }

    @GetMapping("/eval/compare")
    public List<EvalReport.Comparison> compare(@RequestParam long baseline, @RequestParam long candidate) {
        return report.compare(baseline, candidate);
    }

    @GetMapping("/eval/summary")
    public Map<String, Object> summary() {
        Map<String, Object> out = new LinkedHashMap<>();
        report.latest().forEach((m, r) -> out.put(m.json(), Map.of("runId", r.id(), "status", r.status(), "answers", r.answers(),
                "judge", r.judge(), "metrics", r.metrics(), "config", r.config())));
        return Map.of("running", eval.running(), "questions", eval.questions().questions().size(), "latest", out);
    }

    @GetMapping(value = "/eval/report", produces = "text/markdown;charset=UTF-8")
    public String report() {
        return report.markdown();
    }

    @GetMapping("/eval/questions")
    public Object questions() {
        return eval.questions();
    }
}
