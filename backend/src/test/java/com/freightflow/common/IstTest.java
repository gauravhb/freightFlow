package com.freightflow.common;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

class IstTest {
    @Test
    @DisplayName("LR-002 financial year label changes on 1 April IST")
    void financialYear() {
        assertThat(Ist.financialYear(Ist.at(LocalDate.of(2027, 3, 31), 23, 59))).isEqualTo("26-27");
        assertThat(Ist.financialYear(Ist.at(LocalDate.of(2027, 4, 1), 0, 0))).isEqualTo("27-28");
    }

    @Test
    @DisplayName("Money is shown with Indian grouping")
    void money() {
        assertThat(Money.inr(245_000_000L)).isEqualTo("₹24,50,000");
        assertThat(Money.inr(1_23_45_678_00L)).isEqualTo("₹1,23,45,678");
        assertThat(Money.inr(300000)).isEqualTo("₹3,000");
        assertThat(Money.inr(50000)).isEqualTo("₹500");
    }
}
