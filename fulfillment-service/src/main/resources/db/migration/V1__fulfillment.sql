CREATE TABLE restaurants(id uuid PRIMARY KEY, lat double precision NOT NULL CHECK(lat BETWEEN -90 AND 90), lng double precision NOT NULL CHECK(lng BETWEEN -180 AND 180), evaluation boolean NOT NULL);
CREATE TABLE menu_items(id uuid PRIMARY KEY,restaurant_id uuid NOT NULL REFERENCES restaurants(id),name text NOT NULL,price_paise bigint NOT NULL CHECK(price_paise>0),available boolean NOT NULL DEFAULT true);
CREATE TABLE riders(id uuid PRIMARY KEY,capacity integer NOT NULL CHECK(capacity BETWEEN 1 AND 10),reserved integer NOT NULL DEFAULT 0,assigned integer NOT NULL DEFAULT 0,route_restaurant_id uuid,route_started boolean NOT NULL DEFAULT false,evaluation boolean NOT NULL,
 CHECK(reserved>=0 AND assigned>=0 AND reserved+assigned<=capacity AND reserved+assigned<=2));
CREATE TABLE orders(
 id uuid PRIMARY KEY,customer_id uuid NOT NULL,restaurant_id uuid NOT NULL REFERENCES restaurants(id),rider_id uuid REFERENCES riders(id),
 status text NOT NULL DEFAULT 'PLACED' CHECK(status IN ('PLACED','ACCEPTED','READY','PICKED_UP','DELIVERED','CANCELLED')),
 total_paise bigint NOT NULL CHECK(total_paise>0),currency text NOT NULL DEFAULT 'INR' CHECK(currency='INR'),
 payment_status text NOT NULL DEFAULT 'PENDING',refund_status text NOT NULL DEFAULT 'NOT_REQUIRED',
 delivery_lat double precision NOT NULL CHECK(delivery_lat BETWEEN -90 AND 90),delivery_lng double precision NOT NULL CHECK(delivery_lng BETWEEN -180 AND 180),delivery_address text,notes text,
 pickup_lat double precision NOT NULL,pickup_lng double precision NOT NULL,cart jsonb NOT NULL DEFAULT '{"items":[]}',
 evaluation boolean NOT NULL,version bigint NOT NULL DEFAULT 1,route_position integer NOT NULL DEFAULT 0,
 created_at timestamptz NOT NULL DEFAULT clock_timestamp(),updated_at timestamptz NOT NULL DEFAULT clock_timestamp(),
 paid_at timestamptz,accepted_at timestamptz,ready_at timestamptz,picked_up_at timestamptz,delivered_at timestamptz,cancelled_at timestamptz,
 promised_delivery_at timestamptz NOT NULL DEFAULT clock_timestamp()+interval '40 minutes',eta_commitment timestamptz,
 next_dispatch_at timestamptz,latest_search_count integer,latest_search_at timestamptz
);
CREATE INDEX orders_customer ON orders(customer_id,created_at);
CREATE INDEX orders_restaurant ON orders(restaurant_id,status);
CREATE INDEX orders_rider ON orders(rider_id,status);
CREATE INDEX dispatch_due ON orders(next_dispatch_at) WHERE status='READY' AND rider_id IS NULL;
CREATE TABLE idempotency(customer_id uuid NOT NULL,key text NOT NULL,fingerprint text NOT NULL,order_id uuid NOT NULL REFERENCES orders(id),response jsonb NOT NULL,PRIMARY KEY(customer_id,key));
CREATE TABLE offers(id uuid PRIMARY KEY,order_id uuid NOT NULL REFERENCES orders(id),rider_id uuid NOT NULL REFERENCES riders(id),status text NOT NULL CHECK(status IN ('PENDING','ACCEPTED','EXPIRED','REJECTED','REVOKED')),created_at timestamptz NOT NULL DEFAULT clock_timestamp(),expires_at timestamptz NOT NULL DEFAULT clock_timestamp()+interval '30 seconds',finished_at timestamptz);
CREATE UNIQUE INDEX one_pending_offer ON offers(order_id) WHERE status='PENDING';
CREATE INDEX offers_rider ON offers(rider_id,status,expires_at);
CREATE INDEX offers_expiry ON offers(expires_at) WHERE status='PENDING';
CREATE INDEX offers_history ON offers(order_id,rider_id,finished_at);
CREATE TABLE assignments(id uuid PRIMARY KEY,order_id uuid NOT NULL REFERENCES orders(id),rider_id uuid NOT NULL REFERENCES riders(id),offer_id uuid NOT NULL UNIQUE REFERENCES offers(id),status text NOT NULL DEFAULT 'ACTIVE',assigned_at timestamptz NOT NULL DEFAULT clock_timestamp(),finished_at timestamptz);
CREATE UNIQUE INDEX one_active_assignment ON assignments(order_id) WHERE status='ACTIVE';
CREATE TABLE order_events(id bigserial PRIMARY KEY,order_id uuid NOT NULL REFERENCES orders(id),version bigint NOT NULL,status text NOT NULL,actor_id text,reason text,created_at timestamptz NOT NULL DEFAULT clock_timestamp());
CREATE TABLE inbox(id uuid PRIMARY KEY,processed_at timestamptz NOT NULL DEFAULT clock_timestamp());
CREATE TABLE outbox(id uuid PRIMARY KEY,event_type text NOT NULL,aggregate_id text NOT NULL,payload jsonb NOT NULL,created_at timestamptz NOT NULL DEFAULT clock_timestamp(),published_at timestamptz);
CREATE INDEX outbox_pending ON outbox(created_at) WHERE published_at IS NULL;
