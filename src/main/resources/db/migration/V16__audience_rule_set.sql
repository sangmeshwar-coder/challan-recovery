create table audience_rule_set (
    id            bigserial primary key,
    name          varchar(120) not null,
    description   varchar(500),
    rules         jsonb not null,
    created_by    varchar(255),
    created_at    timestamptz not null default now(),
    updated_at    timestamptz not null default now(),
    archived      boolean not null default false
);

create unique index uq_audience_rule_set_name
    on audience_rule_set (lower(name)) where archived = false;

alter table campaign add column audience_rule_set_id bigint references audience_rule_set(id);
alter table campaign add column audience_rules jsonb;