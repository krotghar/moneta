-- Баг-репорты с формы issue.<домен>. С данными семей не связаны.
create table bug_report (
    id bigserial primary key,
    created_at timestamptz not null,
    what text not null,
    steps text not null,
    app_version text not null,
    -- имя владельца личного кода
    reporter text not null
);

create table bug_report_screenshot (
    report_id bigint not null references bug_report (id) on delete cascade,
    n int not null,
    mime text not null,
    data bytea not null,
    primary key (report_id, n)
);
