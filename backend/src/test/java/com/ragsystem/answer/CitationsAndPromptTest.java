package com.ragsystem.answer;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class CitationsAndPromptTest {

    @Test
    void parsesSingleGroupedAndAdjacentMarkers() {
        Citations.Parsed p = Citations.parse("A [1]. B [2, 3][1]. C [7]. Not a cite [a]. Version [1.25] no.", 6);
        assertThat(p.valid()).containsExactly(1, 2, 3);
        assertThat(p.invalid()).containsExactly(7);
    }

    @Test
    void detectsAbstentionVariants() {
        assertThat(AnswerPrompt.isAbstention(AnswerPrompt.ABSTAIN)).isTrue();
        assertThat(AnswerPrompt.isAbstention("\"I don’t know based on the Kubernetes documentation.\"")).isTrue();
        assertThat(AnswerPrompt.isAbstention("")).isTrue();
        assertThat(AnswerPrompt.isAbstention("The default is 30 seconds [1].")).isFalse();
    }

    @Test
    void numbersPassagesInPrompt() {
        String u = AnswerPrompt.user("Q?", java.util.List.of(com.ragsystem.retrieval.ReciprocalRankFusionTest.c(5)));
        assertThat(u).contains("[1] t — h\nc").endsWith("Question: Q?");
    }
}
