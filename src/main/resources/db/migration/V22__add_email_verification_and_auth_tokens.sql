-- Email verification state and session versioning. The defaults backfill every existing row, so all accounts that
-- predate this migration (including ones with a null created_at) are verified and start at token version 0.
alter table users
    add column email_verified boolean not null default true,
    add column token_version integer not null default 0;

create table auth_tokens (
    id uuid not null primary key,
    user_id uuid not null references users (id) on delete cascade,
    purpose varchar(32) not null,
    token_hash varchar(64) not null unique,
    created_at timestamp(6) with time zone not null,
    expires_at timestamp(6) with time zone not null,
    used_at timestamp(6) with time zone,
    revoked_at timestamp(6) with time zone,
    failed_attempts integer not null default 0
);

create index idx_auth_tokens_user_purpose_created_at
    on auth_tokens (user_id, purpose, created_at);
