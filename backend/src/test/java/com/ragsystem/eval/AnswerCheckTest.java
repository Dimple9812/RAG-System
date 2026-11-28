package com.ragsystem.eval;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AnswerCheckTest {

    @Test
    void everyGroupNeedsOneAlternative() {
        List<List<String>> must = List.of(List.of("52"), List.of("11 characters", "appends 11"));
        assertThat(AnswerCheck.check("Names can be at most 52 characters because the controller appends 11.", must).passed()).isTrue();
        AnswerCheck.Result r = AnswerCheck.check("At most 52 characters.", must);
        assertThat(r.passed()).isFalse();
        assertThat(r.detail()).contains("11 characters | appends 11");
    }

    @Test
    void bareNumbersMatchWholeNumbersOnly() {
        List<List<String>> must = List.of(List.of("5"));
        assertThat(AnswerCheck.check("ndots is 5 [1]", must).passed()).isTrue();
        assertThat(AnswerCheck.check("ndots:5", must).passed()).isTrue();
        assertThat(AnswerCheck.check("it is 15", must).passed()).isFalse();
        assertThat(AnswerCheck.check("it is 50", must).passed()).isFalse();
        assertThat(AnswerCheck.check("version 5.1", must).passed()).isFalse();
    }

    @Test
    void ignoresCaseBackticksAndDashes() {
        assertThat(AnswerCheck.check("Set `activeDeadlineSeconds`", List.of(List.of("activedeadlineseconds"))).passed()).isTrue();
        assertThat(AnswerCheck.check("30000–32767", List.of(List.of("30000-32767"))).passed()).isTrue();
    }
}
