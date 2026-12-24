-- Вход из Claude: устройство kind = 'ai' и токены OAuth. Токена синка у такого устройства нет вовсе.
alter table device drop constraint device_kind_check;
alter table device add constraint device_kind_check check (kind in ('app', 'web', 'ai'));
alter table device alter column token_hash drop not null;
alter table device add constraint device_token_hash_check check ((kind = 'ai') = (token_hash is null));
-- Телефон, с которого разрешили доступ: его отзыв отзывает и подключение.
alter table device add column approved_by uuid references device (id);
alter table device add constraint device_approved_by_check check ((kind = 'ai') = (approved_by is not null));
create index device_approved_by_idx on device (approved_by);

create table oauth_client (
    id text primary key,
    redirect_uris text[] not null,
    created_at timestamptz not null,
    -- Последнее открытие страницы с кодом: пока человек её проходит, клиента не удаляют.
    opened_at timestamptz,
    -- Первый удачный обмен кода; до него клиент живёт сутки.
    used_at timestamptz
);
create index oauth_client_unused_idx on oauth_client (created_at) where used_at is null;

create table oauth_code (
    code_hash bytea primary key,
    client_id text not null references oauth_client (id) on delete cascade,
    redirect_uri text not null,
    code_challenge text not null,
    resource text not null,
    approver_device uuid not null references device (id),
    created_at timestamptz not null,
    expires_at timestamptz not null,
    used_at timestamptz,
    device_id uuid references device (id)
);
create index oauth_code_client_idx on oauth_code (client_id);

create table oauth_token (
    token_hash bytea primary key,
    kind text not null check (kind in ('access', 'refresh')),
    device_id uuid not null references device (id),
    client_id text not null references oauth_client (id),
    resource text not null,
    created_at timestamptz not null,
    expires_at timestamptz not null,
    used_at timestamptz,
    -- У refresh: токен, вместо которого выдан этот.
    parent_hash bytea
);
create index oauth_token_device_idx on oauth_token (device_id);
create index oauth_token_parent_idx on oauth_token (parent_hash);
