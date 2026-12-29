package com.freightflow.ewb;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RrDocNoTest {
    @Test
    @DisplayName("EWB-011 FOIS = F + from-station code + RR; leased = L + RR; parcel = P + station + PWB")
    void formats() {
        assertThat(RrDocNo.build(RrDocNo.Kind.FOIS, "DLIB", "282000012")).isEqualTo("FDLIB282000012");
        assertThat(RrDocNo.build(RrDocNo.Kind.FOIS, " dlib ", "282 000 012")).isEqualTo("FDLIB282000012");
        assertThat(RrDocNo.build(RrDocNo.Kind.LEASED, "DLIB", "282000012")).isEqualTo("L282000012");
        assertThat(RrDocNo.build(RrDocNo.Kind.PARCEL, "NDLS", "PW55443")).isEqualTo("PNDLSPW55443");
        assertThat(RrDocNo.looksValidFois("FDLIB282000012")).isTrue();
        assertThat(RrDocNo.looksValidFois("F282000012")).isFalse();
    }
}
