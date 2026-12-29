package com.freightflow.location;

import com.freightflow.common.Ist;
import com.freightflow.support.Api;
import com.freightflow.support.ApiIT;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDate;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Spec: docs/specs/location-history.md */
class LocationApiIT extends ApiIT {
    static final LocalDate D16 = LocalDate.of(2026, 12, 16), D17 = D16.plusDays(1);

    @Autowired LocationService locations;

    private String snap(long id, LocalDate day, String col) {
        return db.sql("select " + col + " from location_snapshot where booking_id=? and day=?").params(id, day)
                .query(String.class).single();
    }

    @Test
    @DisplayName("LOC-IT-01 / LOC-002, LOC-003 terminal beats a later ops entry on the same day")
    void precedence() {
        Api a = neha();
        long id = book(a); // OPS event at 17:40 on 16 Dec
        clock.setFixed(Ist.at(D17, 10, 0));
        expectOk(a.post("/api/v1/bookings/" + id + "/gate-in", Map.of())); // TERMINAL at 10:00
        clock.setFixed(Ist.at(D17, 12, 0));
        expectOk(a.post("/api/v1/bookings/" + id + "/locations", Map.of("place", "Near DLIB gate", "state", "Haryana", "pin", "131028", "note", "Called driver")));
        clock.setFixed(Ist.at(D17, 21, 5));
        locations.runSnapshot();
        assertThat(snap(id, D16, "source")).isEqualTo("OPS");
        assertThat(snap(id, D17, "source")).isEqualTo("TERMINAL");
        assertThat(snap(id, D17, "place")).isEqualTo("DLIB");
    }

    @Test
    @DisplayName("LOC-IT-02 / LOC-004 a day without events is 'No movement' at the previous place, never blank")
    void noMovement() {
        Api a = neha();
        long id = book(a);
        clock.setFixed(Ist.at(D17, 21, 0));
        locations.runSnapshot();
        assertThat(snap(id, D17, "source")).isEqualTo("NONE");
        assertThat(snap(id, D17, "note")).isEqualTo("No movement recorded");
        assertThat(snap(id, D17, "place")).isEqualTo(snap(id, D16, "place"));
    }

    @Test
    @DisplayName("LOC-IT-03 / LOC-005 the snapshot is idempotent")
    void idempotent() {
        Api a = neha();
        long id = book(a);
        clock.setFixed(Ist.at(D16, 21, 0));
        assertThat(locations.runSnapshot()).isEqualTo(1);
        assertThat(locations.runSnapshot()).isZero();
        assertThat(count("select count(*) from location_snapshot where booking_id=?", id)).isEqualTo(1);
    }

    @Test
    @DisplayName("LOC-IT-04 / LOC-005 missed days are caught up on the next run")
    void catchUp() {
        Api a = neha();
        long id = book(a);
        clock.setFixed(Ist.at(D16.plusDays(3), 21, 30)); // app was down for 3 days
        assertThat(locations.runSnapshot()).isEqualTo(4);
        assertThat(count("select count(*) from location_snapshot where booking_id=?", id)).isEqualTo(4);
        // before 21:00 the current day is not committed
        clock.setFixed(Ist.at(D16.plusDays(4), 20, 59));
        assertThat(locations.runSnapshot()).isZero();
    }

    @Test
    @DisplayName("LOC-006 a late higher-precedence event never rewrites a committed day; it shows as a correction")
    void correction() {
        Api a = neha();
        long id = book(a);
        clock.setFixed(Ist.at(D16, 21, 0));
        locations.runSnapshot();
        locations.add(1, id, "DLIB", "TERMINAL", Ist.at(D16, 20, 0), "Gate-in (late EDI)", "Terminal feed");
        locations.runSnapshot();
        assertThat(snap(id, D16, "source")).isEqualTo("OPS");
        var rows = a.get("/api/v1/bookings/" + id + "/locations").body();
        var d16 = rows.findValues("correction").stream().filter(n -> !n.isNull()).toList();
        assertThat(d16).hasSize(1);
        assertThat(d16.get(0).asText()).contains("Late terminal report: DLIB");
    }

    @Test
    @DisplayName("LOC-007, LOC-008 history: today's latest event first (not committed), then one row per day")
    void historyAndManual() {
        Api a = neha();
        long id = book(a);
        clock.setFixed(Ist.at(D17, 22, 0));
        locations.runSnapshot();
        clock.setFixed(Ist.at(D17.plusDays(1), 9, 0));
        Api.Res r = a.post("/api/v1/bookings/" + id + "/locations", Map.of("place", "NH48 near Rewari", "state", "Haryana", "pin", "123401", "note", "Truck stopped"));
        assertThat(r.status()).isEqualTo(200);
        var rows = r.body();
        assertThat(rows.get(0).path("committed").asBoolean()).isFalse();
        assertThat(rows.get(0).path("place").asText()).isEqualTo("NH48 near Rewari");
        assertThat(rows.get(1).path("day").asText()).isEqualTo("17 Dec 2026");
        assertThat(rows.get(2).path("day").asText()).isEqualTo("16 Dec 2026");
        assertThat(rows.size()).isEqualTo(3);
        // future time rejected
        assertThat(a.post("/api/v1/bookings/" + id + "/locations",
                Map.of("place", "X", "state", "Haryana", "pin", "123401", "at", Ist.at(D17.plusDays(2), 9, 0).toString())).code())
                .isEqualTo("FUTURE_TIME");
        assertThat(ravi().post("/api/v1/bookings/" + id + "/locations", Map.of("place", "X")).status()).isEqualTo(404);
    }

    @Test
    @DisplayName("LOC-IT-05 / LOC-009 each day carries what the EWB showed by the end of that day")
    void ewbShowed() {
        Api a = neha();
        long id = bookEwb(a, shortEwb(900), null); // Part B road at Kundli on 16 Dec
        clock.setFixed(Ist.at(D17, 10, 0));
        expectOk(a.post("/api/v1/bookings/" + id + "/gate-in", Map.of()));
        clock.setFixed(Ist.at(D17, 21, 5));
        locations.runSnapshot();
        var rows = a.get("/api/v1/bookings/" + id + "/locations").body();
        assertThat(rows.findValuesAsText("ewbPlace")).containsOnly("Kundli, HR");
        assertThat(rows.get(0).path("place").asText()).isEqualTo("DLIB"); // internal place differs from the EWB's
    }

    @Test
    @DisplayName("LOC-IT-06 / LOC-001, LOC-008 a manual location needs a state and a 6-digit PIN")
    void manualNeedsStateAndPin() {
        Api a = neha();
        long id = bookEwb(a, shortEwb(900), null);
        String url = "/api/v1/bookings/" + id + "/locations";
        assertThat(a.post(url, Map.of("place", "Rewari", "pin", "123401")).code()).isEqualTo("STATE_REQUIRED");
        assertThat(a.post(url, Map.of("place", "Rewari", "state", "Haryana")).code()).isEqualTo("BAD_PIN");
        assertThat(a.post(url, Map.of("place", "Rewari", "state", "Haryana", "pin", "12340")).code()).isEqualTo("BAD_PIN");
        expectOk(a.post(url, Map.of("place", "Rewari", "state", "Haryana", "pin", "123401")));
        assertThat(count("select count(*) from location_event where booking_id=? and state='Haryana' and pin='123401'", id)).isEqualTo(1);
        assertThat(count("select count(*) from location_event where booking_id=? and source='OPS' and pin='131028'", id)).isEqualTo(1);
    }
}
