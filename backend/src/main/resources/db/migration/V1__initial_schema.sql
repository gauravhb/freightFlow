-- FreightFlow initial schema. See docs/architecture/data-model.md

create table tenant (
  id            bigint generated always as identity primary key,
  code          text not null unique,
  name          text not null,
  gstin         text not null,
  address       text not null default '',
  phone         text not null default '',
  email         text not null default '',
  lr_prefix     text not null default 'RLM',
  service_line  text not null default 'MMB',
  created_at    timestamptz not null default now()
);

create table tenant_settings (
  tenant_id                 bigint primary key references tenant(id),
  lr_terms                  text not null default '',
  free_time_hours           int not null default 48,
  ground_rent_per_day_paise bigint not null default 300000,
  digest_time               text not null default '19:00',
  alert_emails              text not null default '',
  login_password_enabled    boolean not null default true,
  login_otp_enabled         boolean not null default true,
  gsp_provider              text not null default 'Mock GSP',
  gsp_mode                  text not null default 'SANDBOX',
  gsp_credentials_enc       text,
  auto_extend_default       boolean not null default true
);

create table app_user (
  id            bigint generated always as identity primary key,
  tenant_id     bigint not null references tenant(id),
  username      text not null unique,
  full_name     text not null,
  role          text not null default 'OPS',
  mobile        text unique,
  email         text,
  password_hash text not null,
  active        boolean not null default true
);

create table otp_challenge (
  id          bigint generated always as identity primary key,
  mobile      text not null,
  code_hash   text not null,
  created_at  timestamptz not null,
  expires_at  timestamptz not null,
  attempts    int not null default 0,
  locked_until timestamptz,
  used_at     timestamptz
);
create index otp_challenge_mobile on otp_challenge(mobile, created_at desc);

create table rake (
  id            bigint generated always as identity primary key,
  tenant_id     bigint not null references tenant(id),
  rr_no         text not null,
  fnr           text not null,
  from_station  text not null,
  to_station    text not null,
  departed_at   timestamptz,
  eta           timestamptz,
  status        text not null default 'RUNNING',
  last_station  text,
  last_event_at timestamptz,
  arrived_at    timestamptz,
  created_at    timestamptz not null,
  unique (tenant_id, rr_no)
);

create table rake_event (
  id          bigint generated always as identity primary key,
  tenant_id   bigint not null references tenant(id),
  rake_id     bigint not null references rake(id),
  station     text not null,
  event_type  text not null,
  event_at    timestamptz not null,
  received_at timestamptz not null,
  unique (rake_id, station, event_type, event_at)
);

create table booking (
  id                      bigint generated always as identity primary key,
  tenant_id               bigint not null references tenant(id),
  booking_no              text not null,
  stage                   text not null,
  ewb_no                  text not null,
  invoice_no              text not null,
  invoice_date            date,
  invoice_value_paise     bigint not null,
  consignor_name          text not null,
  consignor_gstin         text not null,
  consignor_city          text not null,
  consignee_name          text not null,
  consignee_gstin         text not null,
  consignee_city          text not null,
  goods                   text not null,
  hsn                     text not null default '',
  packages                int not null default 0,
  distance_km             int not null,
  origin_terminal         text not null,
  dest_terminal           text not null,
  first_mile_km           int not null,
  rail_km                 int not null,
  last_mile_km            int not null,
  container_no            text not null,
  container_size          text not null,
  seal_no                 text not null,
  gross_weight_kg         int not null,
  payment_mode            text not null,
  freight_first_mile_paise bigint not null default 0,
  freight_rail_paise      bigint not null default 0,
  freight_last_mile_paise bigint not null default 0,
  fm_vehicle              text not null,
  fm_driver               text not null,
  fm_driver_mobile        text not null,
  lm_vehicle              text,
  lm_driver               text,
  lm_driver_mobile        text,
  gate_in_at              timestamptz,
  rail_linked_at          timestamptz,
  arrived_at              timestamptz,
  gate_out_at             timestamptz,
  delivered_at            timestamptz,
  pod_received_by         text,
  pod_note                text,
  rake_id                 bigint references rake(id),
  tracking_token          text not null unique,
  created_by              text not null,
  created_at              timestamptz not null,
  unique (tenant_id, booking_no),
  unique (tenant_id, ewb_no)
);
create unique index booking_open_container on booking(tenant_id, container_no) where stage <> 'delivered';
create index booking_tenant_stage on booking(tenant_id, stage);

create table ewb (
  id                bigint generated always as identity primary key,
  tenant_id         bigint not null references tenant(id),
  booking_id        bigint not null unique references booking(id),
  ewb_no            text not null,
  generated_at      timestamptz not null,
  expires_at        timestamptz not null,
  distance_km       int not null,
  transporter_gstin text not null,
  auto_extend       boolean not null default true,
  status            text not null default 'ACTIVE'
);

create table ewb_partb (
  id           bigint generated always as identity primary key,
  tenant_id    bigint not null references tenant(id),
  ewb_id       bigint not null references ewb(id),
  leg          text not null,
  mode         text not null,
  ref          text not null,
  from_place   text not null,
  status       text not null,
  attempts     int not null default 0,
  last_error   text,
  next_try_at  timestamptz,
  created_at   timestamptz not null,
  filed_at     timestamptz,
  filed_by     text not null,
  idem_key     text not null unique
);

create table ewb_extension (
  id           bigint generated always as identity primary key,
  tenant_id    bigint not null references tenant(id),
  ewb_id       bigint not null references ewb(id),
  filed_at     timestamptz not null,
  from_place   text not null,
  remaining_km int not null,
  reason       text not null,
  old_expiry   timestamptz not null,
  new_expiry   timestamptz not null,
  filed_by     text not null,
  gsp_ref      text not null,
  unique (ewb_id, old_expiry)
);

create table ewb_extension_failure (
  id        bigint generated always as identity primary key,
  tenant_id bigint not null references tenant(id),
  ewb_id    bigint not null references ewb(id),
  expiry    timestamptz not null,
  code      text not null,
  message   text not null,
  attempts  int not null default 0,
  first_at  timestamptz not null,
  last_at   timestamptz not null,
  unique (ewb_id, expiry)
);

create table lr (
  id              bigint generated always as identity primary key,
  tenant_id       bigint not null references tenant(id),
  booking_id      bigint not null unique references booking(id),
  lr_no           text not null,
  current_version text not null,
  unique (tenant_id, lr_no)
);

create table lr_version (
  id          bigint generated always as identity primary key,
  tenant_id   bigint not null references tenant(id),
  lr_id       bigint not null references lr(id),
  version     text not null,
  content     jsonb not null,
  change_note text not null,
  created_by  text not null,
  created_at  timestamptz not null,
  unique (lr_id, version)
);

create table location_event (
  id         bigint generated always as identity primary key,
  tenant_id  bigint not null references tenant(id),
  booking_id bigint not null references booking(id),
  place      text not null,
  source     text not null,
  event_at   timestamptz not null,
  note       text not null default '',
  created_by text not null,
  created_at timestamptz not null
);
create index location_event_booking on location_event(booking_id, event_at);

create table location_snapshot (
  id         bigint generated always as identity primary key,
  tenant_id  bigint not null references tenant(id),
  booking_id bigint not null references booking(id),
  day        date not null,
  place      text not null,
  source     text not null,
  event_at   timestamptz,
  note       text not null default '',
  committed_at timestamptz not null,
  unique (booking_id, day)
);

create table exception_ack (
  id        bigint generated always as identity primary key,
  tenant_id bigint not null references tenant(id),
  exc_key   text not null,
  acked_by  text not null,
  acked_at  timestamptz not null,
  unique (tenant_id, exc_key)
);

create table number_sequence (
  tenant_id  bigint not null references tenant(id),
  series     text not null,
  period     text not null,
  last_value bigint not null,
  primary key (tenant_id, series, period)
);

create table audit_log (
  id         bigint generated always as identity primary key,
  tenant_id  bigint not null references tenant(id),
  at         timestamptz not null,
  actor      text not null,
  action     text not null,
  booking_id bigint,
  detail     text not null default '',
  result     text not null default ''
);
create index audit_log_tenant_at on audit_log(tenant_id, at desc);

create table gsp_call (
  id          bigint generated always as identity primary key,
  tenant_id   bigint not null references tenant(id),
  at          timestamptz not null,
  operation   text not null,
  ewb_no      text not null,
  request     jsonb not null,
  response    jsonb,
  ok          boolean not null,
  error_code  text,
  duration_ms int not null default 0
);
