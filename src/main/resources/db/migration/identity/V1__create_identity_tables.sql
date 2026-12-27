create schema if not exists identity;

create table identity.accounts
(
    id            uuid        not null,
    email         text,
    password_hash text,
    phone         text,
    role          text        not null,
    evaluation    boolean     not null,
    created_at    timestamptz not null,
    primary key (id),
    constraint accounts_email_unique unique (email)
);

create table identity.refresh_sessions
(
    token_hash text        not null,
    account_id uuid        not null,
    expires_at timestamptz not null,
    revoked    boolean     not null,
    created_at timestamptz not null,
    primary key (token_hash),
    foreign key (account_id) references identity.accounts (id)
);

create index refresh_sessions_account_idx on identity.refresh_sessions (account_id);
