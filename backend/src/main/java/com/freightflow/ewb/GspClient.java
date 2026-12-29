package com.freightflow.ewb;

import java.time.Instant;
import java.time.LocalDate;

/**
 * Gateway to the NIC e-Way Bill system through a GSP. The only way FreightFlow talks to
 * the EWB portal. {@link MockGspClient} until a GSP vendor is chosen.
 */
public interface GspClient {

    record Party(String name, String gstin, String city, String state, String pin) {}

    record EwbInfo(String ewbNo, Instant generatedAt, Instant validUntil, int distanceKm, String transporterGstin,
                   String transporterName, Party consignor, Party consignee, String invoiceNo, LocalDate invoiceDate,
                   long invoiceValuePaise, String goods, String hsn, int packages) {}

    /** {@code ref} is the vehicle number on road, the rail document number (EWB-011) on rail. */
    record PartBRequest(String ewbNo, String mode, String ref, String fromPlace, String reason) {}

    /**
     * EXT-012. consignmentStatus M = in movement, T = in transit (transitType W = warehouse/terminal);
     * transMode ROAD | RAIL; transDocNo = rail document number on rail, vehicleNo on road.
     * Mapping to be verified in the GSP sandbox.
     */
    record ExtendRequest(String ewbNo, String fromPlace, String fromState, String fromPin, int remainingKm,
                         String consignmentStatus, String transitType, String transMode, String vehicleNo,
                         String transDocNo, String reasonCode, String remarks, Instant newValidUntil) {}

    /** EWB-012: the portal's RR validation alert for an EWB, if any. */
    record RrAlert(String code, String message) {}

    record ExtendResult(Instant validUntil, String reference) {}

    EwbInfo fetch(String tenantGstin, String ewbNo);

    /** Returns the portal reference of the update. */
    String updatePartB(String tenantGstin, PartBRequest req);

    ExtendResult extend(String tenantGstin, ExtendRequest req);

    /** EWB-012: reads back the RR validation alert after a rail Part B; null when there is none. */
    RrAlert rrAlert(String tenantGstin, String ewbNo);
}
