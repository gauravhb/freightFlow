package com.freightflow.ewb;

import java.time.Instant;
import java.time.LocalDate;

/**
 * Gateway to the NIC e-Way Bill system through a GSP. The only way FreightFlow talks to
 * the EWB portal. {@link MockGspClient} until a GSP vendor is chosen.
 */
public interface GspClient {

    record Party(String name, String gstin, String city) {}

    record EwbInfo(String ewbNo, Instant generatedAt, Instant validUntil, int distanceKm, String transporterGstin,
                   String transporterName, Party consignor, Party consignee, String invoiceNo, LocalDate invoiceDate,
                   long invoiceValuePaise, String goods, String hsn, int packages) {}

    record PartBRequest(String ewbNo, String mode, String ref, String fromPlace, String reason) {}

    record ExtendRequest(String ewbNo, String fromPlace, int remainingKm, String reason, Instant newValidUntil) {}

    record ExtendResult(Instant validUntil, String reference) {}

    EwbInfo fetch(String tenantGstin, String ewbNo);

    /** Returns the portal reference of the update. */
    String updatePartB(String tenantGstin, PartBRequest req);

    ExtendResult extend(String tenantGstin, ExtendRequest req);
}
