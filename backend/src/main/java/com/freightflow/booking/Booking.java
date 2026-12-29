package com.freightflow.booking;

import com.freightflow.common.Db;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;

/** One container's door-to-door movement (docs/specs/booking.md). */
public record Booking(
        long id, long tenantId, String bookingNo, Stage stage,
        String ewbNo, String invoiceNo, LocalDate invoiceDate, long invoiceValuePaise,
        String consignorName, String consignorGstin, String consignorCity,
        String consigneeName, String consigneeGstin, String consigneeCity,
        String goods, String hsn, int packages, int distanceKm,
        String originTerminal, String destTerminal, int firstMileKm, int railKm, int lastMileKm,
        String containerNo, String containerSize, String sealNo, int grossWeightKg, String paymentMode,
        long freightFirstMilePaise, long freightRailPaise, long freightLastMilePaise,
        String fmVehicle, String fmDriver, String fmDriverMobile,
        String lmVehicle, String lmDriver, String lmDriverMobile,
        Instant gateInAt, Instant railLinkedAt, Instant arrivedAt, Instant gateOutAt, Instant deliveredAt,
        String podReceivedBy, String podNote, Long rakeId, String trackingToken, String createdBy, Instant createdAt,
        String consignorState, String consignorPin, String consigneeState, String consigneePin) {

    public long freightAllInPaise() { return freightFirstMilePaise + freightRailPaise + freightLastMilePaise; }

    public static Booking map(ResultSet rs, int n) throws SQLException {
        java.sql.Date inv = rs.getDate("invoice_date");
        return new Booking(rs.getLong("id"), rs.getLong("tenant_id"), rs.getString("booking_no"),
                Stage.valueOf(rs.getString("stage")), rs.getString("ewb_no"), rs.getString("invoice_no"),
                inv == null ? null : inv.toLocalDate(), rs.getLong("invoice_value_paise"),
                rs.getString("consignor_name"), rs.getString("consignor_gstin"), rs.getString("consignor_city"),
                rs.getString("consignee_name"), rs.getString("consignee_gstin"), rs.getString("consignee_city"),
                rs.getString("goods"), rs.getString("hsn"), rs.getInt("packages"), rs.getInt("distance_km"),
                rs.getString("origin_terminal"), rs.getString("dest_terminal"), rs.getInt("first_mile_km"),
                rs.getInt("rail_km"), rs.getInt("last_mile_km"), rs.getString("container_no"),
                rs.getString("container_size"), rs.getString("seal_no"), rs.getInt("gross_weight_kg"),
                rs.getString("payment_mode"), rs.getLong("freight_first_mile_paise"), rs.getLong("freight_rail_paise"),
                rs.getLong("freight_last_mile_paise"), rs.getString("fm_vehicle"), rs.getString("fm_driver"),
                rs.getString("fm_driver_mobile"), rs.getString("lm_vehicle"), rs.getString("lm_driver"),
                rs.getString("lm_driver_mobile"), Db.instant(rs, "gate_in_at"), Db.instant(rs, "rail_linked_at"),
                Db.instant(rs, "arrived_at"), Db.instant(rs, "gate_out_at"), Db.instant(rs, "delivered_at"),
                rs.getString("pod_received_by"), rs.getString("pod_note"), Db.longOrNull(rs, "rake_id"),
                rs.getString("tracking_token"), rs.getString("created_by"), Db.instant(rs, "created_at"),
                rs.getString("consignor_state"), rs.getString("consignor_pin"), rs.getString("consignee_state"),
                rs.getString("consignee_pin"));
    }
}
