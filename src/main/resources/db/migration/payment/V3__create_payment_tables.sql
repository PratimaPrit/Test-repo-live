create schema if not exists payment;

create table payment.payments
(
    order_id     uuid        not null,
    event_id     text        not null,
    amount_paise bigint      not null,
    created_at   timestamptz not null,
    primary key (order_id),
    constraint payments_event_unique unique (event_id)
);

create table payment.refunds
(
    order_id     uuid        not null,
    refund_id    uuid        not null,
    amount_paise bigint      not null,
    status       text        not null,
    updated_at   timestamptz not null,
    primary key (order_id),
    foreign key (order_id) references payment.payments (order_id),
    constraint refunds_refund_unique unique (refund_id)
);

create table payment.provider_events
(
    id          text        not null,
    received_at timestamptz not null,
    primary key (id)
);
