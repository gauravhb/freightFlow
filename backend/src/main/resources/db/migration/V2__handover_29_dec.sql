-- 29 Dec 2026 handover: roles, two public links, RR document number and portal alert,
-- extension fields, manual rail events, eT-RR uploads, eight exception types. Ground rent and digest removed.

alter table tenant_settings drop column ground_rent_per_day_paise, drop column digest_time;

update app_user set role = 'ADMIN' where username = 'neha';
alter table app_user add constraint app_user_role check (role in ('OPS', 'ADMIN'));

-- TRK-001: the LR's own public link. gen_random_uuid() is built in (PostgreSQL 13+), 2 x 122 random bits.
alter table lr add column tracking_token text;
update lr set tracking_token = replace(gen_random_uuid()::text, '-', '') || replace(gen_random_uuid()::text, '-', '');
alter table lr alter column tracking_token set not null;
alter table lr add constraint lr_tracking_token_key unique (tracking_token);

-- EXT-012 / LOC-001: state and PIN of the parties and of every location event.
alter table booking add column consignor_state text not null default '',
                    add column consignor_pin   text not null default '',
                    add column consignee_state text not null default '',
                    add column consignee_pin   text not null default '';
alter table location_event add column state text not null default '', add column pin text not null default '';

-- EWB-011 / EWB-012
alter table ewb_partb add column doc_no text,
                      add column portal_alert_code text,
                      add column portal_alert_msg text,
                      add column portal_alert_at timestamptz;
update ewb_partb set doc_no = ref;

-- EXT-009 / EXT-012
alter table ewb_extension add column from_state  text not null default '',
                          add column from_pin    text not null default '',
                          add column reason_code text not null default '',
                          add column remarks     text not null default '',
                          add column doc_no      text not null default '';

-- RAIL-012 / RAIL-013
create table rr_upload (
  id           bigint generated always as identity primary key,
  tenant_id    bigint not null references tenant(id),
  file_name    text not null,
  pdf          bytea not null,
  rr_no        text not null,
  fnr          text,
  from_code    text not null default '',
  to_code      text not null default '',
  rr_date      text not null default '',
  containers   text[] not null,
  uploaded_by  text not null,
  uploaded_at  timestamptz not null,
  confirmed_by text,
  confirmed_at timestamptz
);
alter table rake add column from_code text not null default '',
                 add column to_code   text not null default '',
                 add column rr_kind   text not null default 'FOIS',
                 add column upload_id bigint references rr_upload(id);
alter table rake_event add column source text not null default 'FEED',
                       add column created_by text not null default 'Rail feed';

-- EXC-008 / EXC-013
create table booking_block (
  id                bigint generated always as identity primary key,
  tenant_id         bigint not null references tenant(id),
  ewb_no            text not null,
  consignor_name    text not null,
  transporter_gstin text not null,
  transporter_name  text not null,
  attempts          int not null default 1,
  first_at          timestamptz not null,
  last_at           timestamptz not null,
  last_by           text not null,
  unique (tenant_id, ewb_no)
);
create table exception_owner (
  id        bigint generated always as identity primary key,
  tenant_id bigint not null references tenant(id),
  exc_key   text not null,
  owner     text not null,
  taken_at  timestamptz not null,
  unique (tenant_id, exc_key)
);
