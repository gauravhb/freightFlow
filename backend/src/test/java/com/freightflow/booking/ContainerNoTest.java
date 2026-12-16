package com.freightflow.booking;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ContainerNoTest {
    @Test
    @DisplayName("BKG-004 ISO 6346 check digit")
    void checkDigit() {
        assertThat(ContainerNo.valid("CSQU3054383")).isTrue();  // ISO 6346 standard example
        assertThat(ContainerNo.valid("MSKU9070323")).isTrue();
        assertThat(ContainerNo.valid("CSQU3054384")).isFalse();
        assertThat(ContainerNo.valid("CSQ3054383")).isFalse();
        assertThat(ContainerNo.valid(ContainerNo.withCheckDigit("TGHU123456"))).isTrue();
    }

    @Test
    @DisplayName("Vehicle numbers are normalised to 'MH 12 AB 1234'")
    void vehicle() {
        assertThat(BookingService.normVehicle("mh12ab1234")).isEqualTo("MH 12 AB 1234");
        assertThat(BookingService.normVehicle("HR 55 AB 1234")).isEqualTo("HR 55 AB 1234");
    }
}
