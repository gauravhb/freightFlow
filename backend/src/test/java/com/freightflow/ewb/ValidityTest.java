package com.freightflow.ewb;

import com.freightflow.common.Ist;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/** Rule tests for docs/specs/auto-extend.md (pure logic, no database). */
class ValidityTest {
    static final LocalDate D = LocalDate.of(2026, 11, 25);

    @Test
    @DisplayName("EXT-003 1 day per 200 km or part, minimum 1")
    void days() {
        assertThat(Validity.days(0)).isEqualTo(1);
        assertThat(Validity.days(1)).isEqualTo(1);
        assertThat(Validity.days(200)).isEqualTo(1);
        assertThat(Validity.days(201)).isEqualTo(2);
        assertThat(Validity.days(450)).isEqualTo(3);
        assertThat(Validity.days(1400)).isEqualTo(7);
    }

    @Test
    @DisplayName("EXT-001 validity ends 23:59 IST of the last day (sample EWB: 1,400 km from 25 Nov → 2 Dec)")
    void expiry() {
        assertThat(Validity.expiry(Ist.at(D, 10, 15), 1400)).isEqualTo(Ist.endOfDay(LocalDate.of(2026, 12, 2)));
        assertThat(Validity.expiry(Ist.at(D, 23, 50), 450)).isEqualTo(Ist.endOfDay(D.plusDays(3)));
    }

    @Test
    @DisplayName("EXT-002 window: expiry 23:59 → 15:59 that day to 07:59 next morning, both ends included")
    void window() {
        var exp = Ist.endOfDay(D);
        assertThat(Validity.windowOpens(exp)).isEqualTo(Ist.at(D, 15, 59));
        assertThat(Validity.windowCloses(exp)).isEqualTo(Ist.at(D.plusDays(1), 7, 59));
        assertThat(Validity.windowOpen(exp, Ist.at(D, 15, 58))).isFalse();
        assertThat(Validity.windowOpen(exp, Ist.at(D, 15, 59))).isTrue();
        assertThat(Validity.windowOpen(exp, Ist.at(D.plusDays(1), 7, 59))).isTrue();
        assertThat(Validity.windowOpen(exp, Ist.at(D.plusDays(1), 8, 0))).isFalse();
    }
}
