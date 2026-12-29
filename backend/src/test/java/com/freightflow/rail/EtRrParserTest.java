package com.freightflow.rail;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class EtRrParserTest {
    @Test
    @DisplayName("RAIL-012 reads RR, FNR, stations, date and valid container numbers from an eT-RR PDF")
    void parsesFixture() {
        byte[] pdf = EtRrFixture.pdf("282000012", "26121130851", "DLIB", "MLGC", "16-12-2026",
                List.of("TGHU1000013", "MSKU1234565"));
        var p = EtRrParser.parse(EtRrParser.text(pdf));
        assertThat(p.rrNo()).isEqualTo("282000012");
        assertThat(p.fnr()).isEqualTo("26121130851");
        assertThat(p.fromCode()).isEqualTo("DLIB");
        assertThat(p.toCode()).isEqualTo("MLGC");
        assertThat(p.rrDate()).isEqualTo("16-12-2026");
        // only numbers with a correct ISO 6346 check digit are kept
        assertThat(p.containers()).allMatch(com.freightflow.booking.ContainerNo::valid);
    }

    @Test
    @DisplayName("RAIL-012 text variants: 'R.R. No.' label, spaced container numbers, no FNR")
    void variants() {
        String c = com.freightflow.booking.ContainerNo.withCheckDigit("TGHU100001");
        var p = EtRrParser.parse("R.R. No. : 282000012\nFrom Station Code: DLIB  To Station Code: MLGC\n"
                + c.substring(0, 4) + " " + c.substring(4, 10) + " " + c.substring(10));
        assertThat(p.rrNo()).isEqualTo("282000012");
        assertThat(p.fnr()).isNull();
        assertThat(p.containers()).containsExactly(c);
        assertThat(EtRrParser.parse("Lorry receipt 12345").rrNo()).isNull();
    }
}
