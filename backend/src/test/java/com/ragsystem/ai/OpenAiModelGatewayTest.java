package com.ragsystem.ai;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class OpenAiModelGatewayTest {

    @Test
    void costIsTokensTimesPricePerMillion() {
        BigDecimal c = OpenAiModelGateway.cost(1_000, new BigDecimal("0.75"), 500, new BigDecimal("4.50"));
        assertThat(c).isEqualByComparingTo("0.00300000"); // 1000*0.75/1e6 + 500*4.5/1e6 = 0.00075 + 0.00225
    }
}
