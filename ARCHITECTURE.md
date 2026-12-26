# Architecture

## Runtime diagram

```mermaid
flowchart TD
    UI[React playground / API clients] --> GW[Nginx gateway]
    GW --> ID[Identity :8081]
    GW --> F[Fulfillment :8082]
    GW --> P[Payment :8083]
    GW --> L[Location :8084]
    GW --> T[Tracking :8085]
    GW --> S[Support :8086]
    ID --> IDDB[(Identity PostgreSQL)]
    F --> FDB[(Fulfillment PostgreSQL)]
    W[Dispatch worker :8182] --> FDB
    P --> PDB[(Payment PostgreSQL)]
    S --> SDB[(Support PostgreSQL)]
    F --> Q[RabbitMQ / durable outboxes]
    P --> Q
    Q --> W
    Q --> F
    Q --> T
    W --> L
    L --> R[(Redis GEO / freshness)]
    R --> T
    T -->|authorized WebSocket events| UI
    S -->|authorized internal tools| F
    S --> AI[Configured Gemini or Claude API]
    P --> CF[Optional Cashfree]
```

Internal HTTP calls use a separate internal JWT secret. User JWTs carry role, actor ID, and evaluation scope. Service databases have separate owners; the fulfillment API and worker intentionally share one transactional boundary.

## Data model

| Owner | Durable records and purpose |
| --- | --- |
| Identity | `actors`, password hashes, refresh sessions, durable provisioning jobs |
| Fulfillment | `restaurants`, `menu_items`, `riders`, `orders`, `idempotency`, `offers`, `assignments`, `order_events`, `inbox`, `outbox` |
| Payment | Payment attempts and events, verified webhook records, refunds, inbox/outbox records; see Flyway migrations for exact tables |
| Support | `tickets`, `ticket_audit`, `tool_audit` |
| Location/Redis | Latest location hash, GEO index, last-seen sorted set; evaluation/live keys are separated |
| Shared ephemeral Redis state | Rate-limit counters, AI budget reservations, single-use tracking tickets |

```mermaid
erDiagram
    RESTAURANTS ||--o{ MENU_ITEMS : owns
    RESTAURANTS ||--o{ ORDERS : prepares
    ORDERS ||--o{ OFFERS : attempts
    RIDERS ||--o{ OFFERS : receives
    ORDERS ||--o{ ASSIGNMENTS : history
    RIDERS ||--o{ ASSIGNMENTS : delivers
    OFFERS ||--o| ASSIGNMENTS : accepted
    ORDERS ||--o{ ORDER_EVENTS : transitions
    ORDERS ||--o{ IDEMPOTENCY : deduplicates
```

Cross-service actor IDs are logical references, not cross-database foreign keys. Money is stored as integer paise; order creation snapshots menu prices. Flyway migrations in each service are the authoritative schema.

## State, payment, and dispatch

1. Creation stores `PLACED` and an idempotency record atomically. A reused key with a different request returns a conflict.
2. A verified, deduplicated payment event updates the payment projection before the webhook answers; the outbox carries the same event as a fallback, and fulfillment applies each event ID once. The restaurant cannot accept an unpaid order.
3. Legal progression is `PLACED -> ACCEPTED -> READY -> PICKED_UP -> DELIVERED`. Customer cancellation is permitted only in `PLACED` or `ACCEPTED`; eligible paid cancellations initiate a refund.
4. `READY` commits a dispatch outbox event. A separate worker searches fresh nearby riders and reserves capacity for a 30-second offer.
5. Restaurant advisory locks, order/rider row locks, conditional updates, and unique indexes coordinate concurrent dispatch and acceptance. `one_pending_offer` and `one_active_assignment` prevent duplicates. Rider counters cannot exceed capacity.
6. Expiry/rejection releases reservations and queues another attempt. Acceptance checks the deadline in SQL. Delivery releases assigned capacity.

Transactional outboxes publish with broker confirms. Consumers and database constraints tolerate duplicate delivery. This is at-least-once messaging with idempotent business effects, not a claim of exactly-once transport.

## Location and tracking

Redis Lua updates position, freshness, GEO membership, and optional sequence checks atomically. Reads and nearest queries exclude riders silent for 60 seconds; background pruning removes stale index entries. Location ingestion avoids per-ping relational writes.

Customers request a one-use ticket at `POST /api/tracking/tickets`, connect to `/ws/tracking?ticket=...`, and subscribe to their order. Tracking sends snapshots, status, location, and ETA events. Every tracking instance has its own event queue; reconnects obtain authoritative snapshots. ETA is a distance-based estimate with route/preparation assumptions, not live road traffic prediction.

## Grounded support

`POST /api/support/ask` uses exactly `get_order`, `get_tracking`, and `get_delay_evidence`. Server actor context authorizes every call. Facts are checked for consistent order versions. The selected provider requests tools and then selects IDs of server-verified sentences; arbitrary model prose is not rendered as an order fact. Missing access, invalid output, quota errors, or timeouts yield a factual fallback. Operational delay classifications come from recorded events and timing evidence.

Customer-care tickets are separate from financial mutations. The UI cancellation reply uses the actual order status: ready for pickup versus out for delivery. It does not cancel or refund an order.

## Trade-offs and limits

- Keeping assignment state in one database makes capacity invariants enforceable, at the cost of contention for busy restaurants.
- Redis holds current positions efficiently, but does not provide a historical GPS archive. Reconnecting tracking clients recover from snapshots.
- Batching is deliberately limited to compatible orders at the same restaurant before pickup, up to the rider's capacity. Surge-aware matching adjusts assignment ranking, not prices.
- A single PostgreSQL/Redis/RabbitMQ deployment is suitable for evaluation, not proof of production high availability.
- Deterministic factual sentences constrain AI expressiveness in exchange for reliable grounding. Provider credentials and quotas remain external dependencies.
- Cashfree is optional for the hackathon's signed mock-payment flow. Real payment verification requires a configured merchant account and public HTTPS callbacks.
- The public deployment must supply TLS, secret injection, and an accessible frontend/API/WebSocket origin. Localhost checks do not establish public availability.

## Security boundaries

Only the gateway is published in Compose. Backend secrets stay in ignored `.env` files or hosting secret storage; frontend code receives no provider credentials. The fixed `whsec_aiopen_r2_test` value is the public evaluator fixture, never a production secret. Test JWTs are generated at runtime and are not checked in. Disable evaluation hooks outside an isolated demonstration environment.
