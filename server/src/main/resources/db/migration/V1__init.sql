create table family (
    id uuid primary key,
    name text not null,
    revision bigint not null default 0,
    created_at timestamptz not null
);

create table member (
    id uuid primary key,
    family_id uuid not null references family (id),
    name text not null,
    role text not null check (role in ('OWNER', 'MEMBER')),
    created_at timestamptz not null
);
create index member_family_idx on member (family_id);

create table device (
    id uuid primary key,
    family_id uuid not null references family (id),
    member_id uuid not null references member (id),
    name text not null,
    token_hash bytea not null unique,
    created_at timestamptz not null,
    last_seen_at timestamptz,
    revoked_at timestamptz
);
create index device_family_idx on device (family_id);

create table invite (
    id uuid primary key,
    family_id uuid not null references family (id),
    for_owner boolean not null default false,
    code_hash bytea not null unique,
    created_by_device uuid references device (id),
    created_at timestamptz not null,
    expires_at timestamptz not null,
    used_at timestamptz,
    used_by_device uuid references device (id)
);

create table sync_record (
    family_id uuid not null references family (id),
    entity_type text not null,
    record_id text not null,
    fields jsonb not null,
    created_at bigint not null,
    author_id text not null,
    revision bigint not null,
    updated_at timestamptz not null,
    primary key (family_id, entity_type, record_id)
);
-- Ревизия записи уникальна в семье: страховка порядка ревизий при параллельных push.
create unique index sync_record_revision_idx on sync_record (family_id, revision);

-- Зажатые метки: исходная метка + значение -> выданная метка (30 суток). Повтор той же пачки — no-op.
create table sync_clamped (
    family_id uuid not null references family (id),
    entity_type text not null,
    record_id text not null,
    field text not null,
    original_t text not null,
    value_hash text not null,
    clamped_t text not null,
    created_at timestamptz not null,
    primary key (family_id, entity_type, record_id, field, original_t, value_hash)
);

create table sync_change (
    id bigserial primary key,
    family_id uuid not null references family (id),
    revision bigint not null,
    device_id uuid not null references device (id),
    entity_type text not null,
    record_id text not null,
    fields jsonb not null,
    received_at timestamptz not null
);
create index sync_change_revision_idx on sync_change (family_id, revision);

create sequence rates_revision_seq;

create table official_rate (
    date date not null,
    currency text not null,
    rate bigint not null check (rate > 0),
    source text not null check (source in ('CBA', 'MARKET')),
    fetched_at timestamptz not null,
    revision bigint not null,
    primary key (date, currency)
);
create index official_rate_revision_idx on official_rate (revision);

create table bank_rate (
    date date not null,
    bank text not null,
    type text not null,
    currency text not null,
    buy bigint,
    sell bigint,
    fetched_at timestamptz not null,
    revision bigint not null,
    primary key (date, bank, type, currency),
    check (buy is not null or sell is not null)
);
create index bank_rate_revision_idx on bank_rate (revision);

create index sync_clamped_age_idx on sync_clamped (family_id, created_at);
