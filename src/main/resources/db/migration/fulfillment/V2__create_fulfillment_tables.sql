create schema if not exists fulfillment;

create table fulfillment.restaurants
(
    id         uuid             not null,
    lat        double precision not null,
    lng        double precision not null,
    evaluation boolean          not null,
    primary key (id)
);

create table fulfillment.menu_items
(
    id            uuid    not null,
    restaurant_id uuid    not null,
    name          text    not null,
    price_paise   bigint  not null,
    available     boolean not null,
    primary key (id),
    foreign key (restaurant_id) references fulfillment.restaurants (id),
    constraint menu_items_price_positive check (price_paise > 0)
);

create index menu_items_restaurant_idx on fulfillment.menu_items (restaurant_id);

create table fulfillment.riders
(
    id                  uuid    not null,
    capacity            integer not null,
    reserved            integer not null,
    assigned            integer not null,
    route_restaurant_id uuid,
    route_started       boolean not null,
    evaluation          boolean not null,
    primary key (id),
    constraint riders_within_capacity check (reserved >= 0 and assigned >= 0 and reserved + assigned <= capacity)
);

create table fulfillment.orders
(
    id                   uuid             not null,
    customer_id          uuid             not null,
    restaurant_id        uuid             not null,
    rider_id             uuid,
    status               text             not null,
    payment_status       text             not null,
    refund_status        text             not null,
    total_paise          bigint           not null,
    cart                 jsonb            not null,
    pickup_lat           double precision not null,
    pickup_lng           double precision not null,
    delivery_lat         double precision not null,
    delivery_lng         double precision not null,
    delivery_address     text,
    notes                text,
    evaluation           boolean          not null,
    version              bigint           not null,
    route_position       integer          not null,
    promised_delivery_at timestamptz      not null,
    eta_commitment       timestamptz,
    next_dispatch_at     timestamptz,
    latest_search_count  integer,
    latest_search_at     timestamptz,
    created_at           timestamptz      not null,
    updated_at           timestamptz      not null,
    paid_at              timestamptz,
    accepted_at          timestamptz,
    ready_at             timestamptz,
    picked_up_at         timestamptz,
    delivered_at         timestamptz,
    cancelled_at         timestamptz,
    primary key (id),
    foreign key (restaurant_id) references fulfillment.restaurants (id),
    foreign key (rider_id) references fulfillment.riders (id),
    constraint orders_total_positive check (total_paise > 0)
);

create index orders_customer_idx on fulfillment.orders (customer_id, created_at);
create index orders_restaurant_idx on fulfillment.orders (restaurant_id, status);
create index orders_rider_idx on fulfillment.orders (rider_id, status);
create index orders_dispatch_due_idx on fulfillment.orders (next_dispatch_at) where status = 'READY' and rider_id is null;

create table fulfillment.idempotent_requests
(
    customer_id uuid  not null,
    key         text  not null,
    fingerprint text  not null,
    order_id    uuid  not null,
    response    jsonb not null,
    primary key (customer_id, key),
    foreign key (order_id) references fulfillment.orders (id)
);

create table fulfillment.offers
(
    id          uuid        not null,
    order_id    uuid        not null,
    rider_id    uuid        not null,
    status      text        not null,
    created_at  timestamptz not null,
    expires_at  timestamptz not null,
    finished_at timestamptz,
    primary key (id),
    foreign key (order_id) references fulfillment.orders (id),
    foreign key (rider_id) references fulfillment.riders (id)
);

-- One open offer per order.
create unique index offers_one_pending_per_order on fulfillment.offers (order_id) where status = 'PENDING';
create index offers_rider_idx on fulfillment.offers (rider_id, status, expires_at);
create index offers_expiry_idx on fulfillment.offers (expires_at) where status = 'PENDING';
create index offers_history_idx on fulfillment.offers (order_id, rider_id, finished_at);

create table fulfillment.assignments
(
    id          uuid        not null,
    order_id    uuid        not null,
    rider_id    uuid        not null,
    offer_id    uuid        not null,
    status      text        not null,
    assigned_at timestamptz not null,
    finished_at timestamptz,
    primary key (id),
    foreign key (order_id) references fulfillment.orders (id),
    foreign key (rider_id) references fulfillment.riders (id),
    foreign key (offer_id) references fulfillment.offers (id),
    constraint assignments_offer_unique unique (offer_id)
);

-- One active rider per order.
create unique index assignments_one_active_per_order on fulfillment.assignments (order_id) where status = 'ACTIVE';
create index assignments_rider_idx on fulfillment.assignments (rider_id, status);

create table fulfillment.order_events
(
    id         uuid        not null,
    order_id   uuid        not null,
    version    bigint      not null,
    status     text        not null,
    actor_id   text        not null,
    reason     text,
    created_at timestamptz not null,
    primary key (id),
    foreign key (order_id) references fulfillment.orders (id)
);

create index order_events_order_idx on fulfillment.order_events (order_id, version);

create table fulfillment.outbox
(
    id           uuid        not null,
    event_type   text        not null,
    order_id     uuid        not null,
    payload      jsonb       not null,
    created_at   timestamptz not null,
    published_at timestamptz,
    primary key (id)
);

create index outbox_pending_idx on fulfillment.outbox (created_at) where published_at is null;
