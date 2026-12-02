-- username -> email (safe to re-run if the column was already renamed)
do $$
begin
    if exists (select 1 from information_schema.columns
               where table_name = 'app_user' and column_name = 'username') then
        alter table app_user rename column username to email;
    end if;
end $$;

alter table app_user alter column email type varchar(254);

alter table app_user add column if not exists totp_secret    varchar(255);   -- AES-GCM encrypted, never plain text
alter table app_user add column if not exists totp_enabled   boolean not null default false;
alter table app_user add column if not exists totp_last_step bigint;         -- blocks re-use of a code

create table if not exists backup_code (
    id        bigserial primary key,
    user_id   bigint       not null references app_user (id) on delete cascade,
    code_hash varchar(100) not null,
    used_at   timestamptz
);
create index if not exists idx_backup_code_user on backup_code (user_id);

alter table audit_log alter column actor  type varchar(254);
alter table audit_log alter column target type varchar(254);
