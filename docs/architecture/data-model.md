# Data model

PostgreSQL 16. Migrations in `backend/src/main/resources/db/migration` (Flyway). IDs are
`bigint` identity; public tracking uses a random token. Every business table has `tenant_id`.

```
tenant 1─1 tenant_settings
tenant 1─* app_user
tenant 1─* booking ─1 container (columns on booking)
booking 1─1 ewb 1─* ewb_partb
                 1─* ewb_extension
booking 1─1 lr 1─* lr_version
booking *─0..1 rake 1─* rake_event
booking 1─* location_event
booking 1─* location_snapshot (1 per IST day)
exception_ack (type + key)
audit_log, gsp_call, number_sequence, otp_challenge
```

## Tables (main columns)

**tenant**: id, code, name, gstin, address, phone, email, lr_prefix, service_line, created_at

**tenant_settings**: tenant_id (pk), lr_terms, free_time_hours, ground_rent_per_day_paise,
digest_time, alert_emails, login_password_enabled, login_otp_enabled, gsp_provider, gsp_mode,
gsp_credentials_enc, auto_extend_default

**app_user**: id, tenant_id, username, full_name, role, mobile, email, password_hash, active

**otp_challenge**: id, tenant_id, mobile, code_hash, expires_at, attempts, used_at

**booking**: id, tenant_id, booking_no, stage, ewb_no, invoice_no, invoice_date, invoice_value_paise,
consignor_name, consignor_gstin, consignor_city, consignee_name, consignee_gstin, consignee_city,
goods, hsn, distance_km, origin_terminal, dest_terminal, rail_km, last_mile_km,
container_no, container_size, seal_no, gross_weight_kg, payment_mode,
freight_first_mile_paise, freight_rail_paise, freight_last_mile_paise,
fm_vehicle, fm_driver, fm_driver_mobile, lm_vehicle, lm_driver, lm_driver_mobile,
gate_in_at, rail_linked_at, arrived_at, gate_out_at, delivered_at,
pod_received_by, pod_note, rake_id, tracking_token, created_by, created_at
- unique (tenant_id, booking_no); unique (tenant_id, ewb_no); partial unique open container.

**ewb**: id, tenant_id, booking_id, ewb_no, generated_at, expires_at, distance_km,
transporter_gstin, auto_extend, status

**ewb_partb**: id, tenant_id, ewb_id, leg (`road1|rail|road2`), mode (`ROAD|RAIL`), ref (vehicle or RR),
from_place, status (`PENDING|FILED|FAILED`), attempts, last_error, filed_at, idem_key (unique)

**ewb_extension**: id, tenant_id, ewb_id, filed_at, from_place, remaining_km, reason, old_expiry,
new_expiry, filed_by, gsp_ref; unique (ewb_id, old_expiry)

**ewb_extension_failure**: id, tenant_id, ewb_id, expiry, code, message, attempts, last_at; unique (ewb_id, expiry)

**lr**: id, tenant_id, booking_id, lr_no (unique per tenant), current_version

**lr_version**: id, tenant_id, lr_id, version (`1.0`, `1.1`…), content jsonb, change_note, created_by,
created_at. Append-only (no UPDATE/DELETE from the app).

**rake**: id, tenant_id, rr_no, fnr, from_station, to_station, eta, status (`RUNNING|ARRIVED`),
last_station, last_event_at, arrived_at; unique (tenant_id, rr_no)

**rake_event**: id, tenant_id, rake_id, station, event_type, event_at, received_at; unique (rake_id, station, event_type, event_at)

**location_event**: id, tenant_id, booking_id, place, source (`TERMINAL|RAIL|OPS`), event_at, note, created_by

**location_snapshot**: id, tenant_id, booking_id, day (date), place, source, event_at, note; unique (booking_id, day)

**exception_ack**: id, tenant_id, exc_key, acked_by, acked_at; unique (tenant_id, exc_key)

**number_sequence**: tenant_id, series (`BKG|LR`), period (`161226` / `26-27`), last_value; pk (tenant_id, series, period)

**audit_log**: id, tenant_id, at, actor, action, booking_id, detail, result. Append-only.

**gsp_call**: id, tenant_id, at, operation, ewb_no, request jsonb, response jsonb, http_status, error_code, duration_ms
