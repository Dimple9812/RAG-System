package com.ragsystem.answer;

import com.ragsystem.common.ApiException;
import com.ragsystem.config.RagProperties;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

/**
 * Caps what public questions can spend per UTC day, summed from the questions table, so the cap
 * holds across restarts and instances. Checked before a question; a question already running may
 * overshoot the cap by at most its own cost.
 */
@Component
public class BudgetGuard {

    private final JdbcTemplate jdbc;
    private final BigDecimal cap;

    public BudgetGuard(JdbcTemplate jdbc, RagProperties props) {
        this.jdbc = jdbc;
        this.cap = props.limits().dailyBudgetUsd();
    }

    public BigDecimal spentToday() {
        return jdbc.queryForObject("SELECT coalesce(sum(cost_usd), 0) FROM questions WHERE created_at >= date_trunc('day', now() AT TIME ZONE 'UTC') AT TIME ZONE 'UTC'",
                BigDecimal.class);
    }

    public BigDecimal cap() {
        return cap;
    }

    public void check() {
        if (spentToday().compareTo(cap) >= 0) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "DAILY_BUDGET_EXHAUSTED",
                    "The demo's daily model budget is used up. It resets at 00:00 UTC.");
        }
    }
}
