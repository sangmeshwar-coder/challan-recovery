create table app_user (
    id              bigserial primary key,
    username        varchar(50)  not null unique,
    full_name       varchar(100) not null,
    password_hash   varchar(100) not null,
    role            varchar(30)  not null,
    division        varchar(50),
    pii_unmask      boolean      not null default false,
    active          boolean      not null default true,
    failed_attempts int          not null default 0,
    locked_until    timestamptz
);

create table audit_log (
    id      bigserial primary key,
    at      timestamptz  not null default now(),
    actor   varchar(50),
    action  varchar(50)  not null,
    target  varchar(100),
    detail  varchar(500),
    ip      varchar(45)
);
