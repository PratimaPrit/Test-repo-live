create schema if not exists support;

create table support.tickets
(
    id          uuid        not null,
    order_id    uuid        not null,
    customer_id uuid        not null,
    evaluation  boolean     not null,
    message     text        not null,
    status      text        not null,
    resolution  text,
    created_at  timestamptz not null,
    updated_at  timestamptz not null,
    primary key (id)
);

create index tickets_customer_idx on support.tickets (customer_id, created_at);

create table support.ticket_audit
(
    id         uuid        not null,
    ticket_id  uuid        not null,
    actor_id   uuid        not null,
    status     text        not null,
    note       text,
    created_at timestamptz not null,
    primary key (id),
    foreign key (ticket_id) references support.tickets (id)
);

create table support.tool_audit
(
    id            uuid        not null,
    actor_id      uuid        not null,
    order_id      uuid        not null,
    tool_name     text        not null,
    order_version bigint      not null,
    created_at    timestamptz not null,
    primary key (id)
);
