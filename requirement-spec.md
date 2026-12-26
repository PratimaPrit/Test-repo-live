> Implementation update (2026-12-26): the project owner subsequently selected Gemini as the default AI provider; Claude remains optional. Required endpoint and tool names are unchanged. This document records the original design; README.md and ARCHITECTURE.md describe the current implementation.

# Tomato Backend — Requirements Specification

Version: 1.0  
Created: 2026-12-22  
Status: Complete implementation baseline. Confirmed choices and implementation defaults are distinguished below; external setup dependencies are listed in Section 16.  
Primary source: [Project_Description.docx](./Project_Description.docx), supplemented by the project decisions agreed in conversation.

## 1. Purpose and scope

Build a backend for a food-delivery platform handling approximately 50,000 orders per day in one city. When food is ready, an asynchronous worker must offer the order to the nearest eligible rider within seconds. The system must prevent duplicate assignment, enforce rider capacity, and provide live customer tracking with an updated ETA.

The API is the primary evaluation surface. The initial deliverable is backend-first, with OpenAPI documentation and a minimal Cashfree hosted-checkout launch/return page for real payment demonstrations. Full customer, restaurant, rider, and admin frontends are outside version 1. Implementation, deployment, live financial transactions, and repository publication are outside the scope of creating this specification.

Requirement labels:

- **Brief requirement:** Mandatory contract or behavior from the supplied document.
- **Confirmed decision:** Selected by the project owner during discussion.
- **Selected design:** A technical choice made where the owner delegated the choice.
- **Implementation default:** A concrete choice supplied to complete the specification where the owner did not select a detail. It is the version 1 baseline, is revisable, and must not be represented as an explicit owner decision.
- **External dependency:** Account access, credentials, hosting resources, or submission information that must be supplied before the relevant deployment or demonstration. Missing credentials must never be replaced with fabricated data.

All numeric settings introduced as defaults are configurable. The required evaluator contracts, 30-second offer deadline, 60-second rider freshness rule, confirmed cancellation cutoff, and capacity invariants take precedence over tuning preferences.

## 2. Technology and decision baseline

| Area | Decision | Status |
| --- | --- | --- |
| Backend | Java with Spring Boot | Confirmed |
| Runtime and build | Java 21, Spring Boot 4.x, Maven 3.9.x through Maven Wrapper | Implementation default; pin supported patch versions in the build |
| Architecture | Microservices with an asynchronous, queue-driven dispatch worker | Confirmed; queue-driven dispatch is also mandatory |
| Durable database | PostgreSQL | Confirmed; PostgreSQL 17 is the implementation default |
| Location and temporary storage | Redis, including Redis GEO for rider locations | Confirmed; Redis 8.x is the implementation default |
| Message broker | RabbitMQ; quorum queues for replicated production operation | Selected design |
| Customer tracking | WebSockets | Confirmed |
| AI provider | Claude, using backend tool calls for order facts | Confirmed; model ID and credentials are deployment configuration; fallback policy is in Section 13 |
| Payments | Cashfree Payments for real payments and automatic server-side confirmation; retain the exact evaluator payment adapter | Confirmed |
| Currency | Indian rupees (`INR`) for orders, payments, and refunds | Confirmed |
| Payment methods | UPI and cards through Cashfree | Confirmed |
| Restaurant acceptance | Explicit restaurant action after verified payment success | Confirmed |
| Dispatch search | Expand the search radius when no eligible rider is available | Confirmed; configurable defaults are in Sections 8 and 19 |
| Capacity | Configurable per rider; default 2; evaluator-supplied capacity must be honored | Confirmed batching baseline |
| Batching | At most two orders on a route, same restaurant, both ready, before pickup | Confirmed batching baseline |
| Batch delay threshold | Initially at most five additional estimated minutes per customer; configurable and validated in simulation | Confirmed starting policy |
| Cancellation | Immediate on a valid customer request in `PLACED` or `ACCEPTED`, with no customer-care approval; blocked from `READY` onward, when assistance must go through customer care | Confirmed business rule |
| Cancellation refund | Automatically initiate a full refund of the amount paid for an eligible cancellation before `READY` | Confirmed; refund completion is tracked separately |
| Packing representation | `READY` means packed and ready for pickup; customer cancellation is blocked from this state onward | Confirmed |
| Deployment | Containerized microservices; Docker Compose locally and on an HTTPS-enabled evaluation host | Implementation default; cloud account and host supplied separately |
| Engineering scope | Dispatch race tests and a configurable simulator included | Implementation default, covering G1 and G2 |
| Bonus scope | Restricted two-order batching, rate limiting, and demand-aware dispatch ranking | Confirmed; surge affects dispatch priority only, not customer pricing |

RabbitMQ was selected for durable work delivery, acknowledgements, and replicated queues. Reliability depends on configuration and deployment: a single development broker does not demonstrate high availability. Queue delivery is at least once; application correctness must tolerate duplicates. See [RabbitMQ quorum queues](https://www.rabbitmq.com/docs/quorum-queues) and [reliability guidance](https://www.rabbitmq.com/docs/reliability).

Use Spring Boot's dependency-management BOM for compatible framework modules and pin container images by version/digest at implementation. Spring Boot's [system requirements](https://docs.spring.io/spring-boot/system-requirements.html) include Java 21 in its supported Java range. PostgreSQL 17 is a supported major release under its [versioning policy](https://www.postgresql.org/support/versioning/). These are compatibility choices, not claims that dependencies have already been installed or tested.

## 3. Architecture and ownership

### 3.1 Required execution model

- Order HTTP handlers must never perform rider search or dispatch inline.
- A committed `READY` transition must durably schedule dispatch work.
- Independently running workers consume queue messages, create offers, and handle retries.
- Rider ingestion accepts location updates approximately every five seconds per rider.
- A WebSocket gateway delivers authorized order status, rider location, and ETA updates.
- Each service owns its data and exposes explicit APIs or events. Services must not perform ad hoc writes into another service's tables.

### 3.2 Service boundaries — implementation default

These boundaries preserve the confirmed microservices architecture while keeping assignment invariants inside a single local transaction.

| Service/component | Responsibilities and owned data |
| --- | --- |
| Identity service | Actors, roles, token issuance, and authentication lifecycle |
| Order and Fulfillment service | Orders, state transitions, idempotency records, verified payment projection, authoritative dispatch capacity, offers, assignments, routes, and reservations |
| Dispatch worker | A separately runnable worker component of the Order and Fulfillment service; owns no competing copy of its transactional records |
| Payment service | Cashfree integration, payment attempts, verified webhook inbox, payment records, refund workflow, and separate signed evaluator payment adapter |
| Rider Location service | Authorized location ingestion, Redis GEO indexes, freshness, and location events |
| Tracking gateway | Authenticated WebSocket connections, order subscriptions, snapshots, and live updates |
| Support service | Claude orchestration, authorized order tools, delay classification, and help requests |
| API gateway | Public routing and common request handling; exact product endpoints remain stable |

Order state, active offers, assignments, and capacity reservations must have one authoritative transactional owner. Keeping these in the Order and Fulfillment service allows acceptance, timeout, cancellation, and capacity changes to be coordinated without a transaction spanning independent databases.

Use one PostgreSQL instance with a separate database and restricted database role per stateful service for the evaluation deployment. The fulfillment API, its outbox publisher, and its dispatch workers share the fulfillment database because they belong to the same service boundary. Identity, Payment, and Support own separate databases. Rider Location uses Redis for latest position; Tracking is connection state plus recoverable projections. Cross-service database writes are prohibited. Production services may move to independent PostgreSQL instances without changing ownership.

Implement a Maven multi-module repository with independently runnable service images. Share only versioned event/API schemas and common error conventions; do not share JPA entities across services. Use Spring Security, Bean Validation, Spring JDBC/JPA as appropriate, Spring AMQP, and Flyway migrations. Use explicit JDBC/conditional updates for critical dispatch transactions when needed. Internal service discovery initially uses container DNS.

### 3.3 Event delivery and recovery

- Use a transactional outbox: save a domain change and its outgoing event in the same database transaction.
- An outbox publisher retries publication until RabbitMQ confirms receipt. Publication retries may produce duplicate deliveries.
- Consumers acknowledge a message only after their durable processing commits.
- Use inbox/event identifiers and domain constraints to make duplicate delivery harmless.
- Unroutable publications must be detected rather than silently discarded.
- Configure bounded processing retries, backoff, and dead-letter handling for invalid or repeatedly failing messages.
- Waiting for an available rider is a business condition, not a poison-message failure.
- Persist offer deadlines. Queue timers are wake-up mechanisms, not the authority on whether an offer is valid.
- Recovery must discover outstanding outbox records, expired offers, and dispatchable orders after process restarts.
- Events must carry an event ID, entity ID, occurrence time, correlation ID, and entity version where ordering matters.
- Default outbox polling interval is 250 ms. A publisher outage leaves committed outbox work recoverable.
- Transient job failures retry after 1, 5, 15, 30, and 60 seconds, then enter a dead-letter queue with an operations alert. Bad payloads are dead-lettered immediately. These are processing-failure retries, separate from normal dispatch waiting.
- Production queues use persistent messages, publisher confirms, manual acknowledgements, and quorum replication across at least three broker nodes. Configure at-least-once dead-letter transfer explicitly where required; it is not assumed from queue type alone.
- Redis unavailability must not relax capacity/payment/state checks. Reject location writes with a retryable error and pause new dispatch that cannot verify freshness; orders and accepted assignments remain durable.

## 4. Public API and evaluator compatibility

### 4.1 Required endpoints

| Method and path | Required behavior |
| --- | --- |
| `POST /api/orders` | Create an order; require `Idempotency-Key` |
| `POST /api/orders/:id/status` | Apply a legal and authorized state transition |
| `POST /api/riders/:id/location` | Ingest the authenticated rider's location |
| `GET /api/riders/:id/offers` | Return that rider's unexpired, pending offers |
| `POST /api/riders/:id/offers/:offerId/accept` | Atomically accept a valid offer for that rider |
| `GET /api/orders/:id` | Return an authorized order view including `id`, `status`, and `total` |
| Documented WebSocket channel | Subscribe to an authorized order and receive live tracking |
| `POST /api/payments/webhook` | Implement the evaluator's exact signed-payment contract |
| `POST /api/payments/cashfree/webhook` | Real-provider endpoint; verify Cashfree notifications and process payment/refund events idempotently |
| `POST /api/eval/actors` | Create evaluator actors when enabled by environment flag |
| `POST /api/support/ask` | Answer order questions through authorized backend tools |
| `GET /docs` | Serve OpenAPI documentation for HTTP APIs |

The brief permits WebSockets instead of `GET /api/orders/:id/track` SSE. Since WebSockets are selected, SSE is not a required implementation. The WebSocket URL, authentication, subscription messages, and event schemas must be documented in the eventual README.

The brief does not fully specify the order-creation, status-update, location, and support request bodies. Section 4.4 defines the implementation contract for those bodies. These schema choices are defaults, not extra claims about an unpublished evaluator. If further evaluator documentation is supplied, preserve its required fields through compatible adapters while retaining authorization and live payment integrity.

### 4.2 Actor-generation contract — preserve exactly

Request to `POST /api/eval/actors`:

```json
{
  "riders": 100,
  "restaurants": 5,
  "customers": 200,
  "near": { "lat": 12.9716, "lng": 77.5946 },
  "rider_capacity": 2
}
```

Response shape:

```json
{
  "riders": [{ "id": "rider-id", "token": "jwt", "capacity": 2 }],
  "restaurants": [{ "id": "restaurant-id", "token": "jwt" }],
  "customers": [{ "id": "customer-id", "token": "jwt" }]
}
```

Return the requested number of each actor type and usable role-specific tokens. Coordinates are illustrative, not a selected operating city. Seed restaurant pickup coordinates near the requested point. Rider eligibility must still obey the freshness rule; any initial online state must correspond to an explicitly initialized location timestamp.

Use environment flag `ENABLE_EVAL_HOOKS` and enable it on the evaluation deployment. Evaluation actors and payments must be isolated from real purchases. Do not add an undocumented authentication prerequisite that prevents the evaluator from using the hook. Mark evaluation identity in server-issued actor records/tokens, never in a client-controlled order field. The hook must return only after actor identities, fulfillment capacity records, restaurant coordinates, and initial rider location timestamps are ready for use. Default validation allows 0–1,000 actors per type per request and capacity 1–10; the evaluator workload must fit without additional setup. Fixtures use unique IDs and seed one discoverable menu item per restaurant.

Response from `GET /api/riders/:id/offers`:

```json
{
  "offers": [{ "offer_id": "offer-id", "order_id": "order-id" }]
}
```

### 4.3 Validation and errors

- Validate identifiers, required headers, coordinates, capacities, counts, monetary inputs, and allowed enum values.
- Reject malformed requests using one consistent error envelope, including authentication and framework-level validation errors.
- Never expose stack traces, tokens, or provider secrets in responses.

Error shape:

```json
{
  "error": {
    "code": "OFFER_EXPIRED",
    "message": "This offer has expired.",
    "details": {},
    "request_id": "request-id"
  }
}
```

Use appropriate HTTP statuses: `400` for invalid input, `401` for invalid authentication, `403` for forbidden operations, `404` for unavailable resources, and `409` for state or idempotency conflicts. Cashfree and evaluator webhook acknowledgements have separate policies in Section 10.

### 4.4 Request and response schemas — implementation defaults

Common conventions: JSON requests/responses; `Authorization: Bearer <JWT>` on actor endpoints; opaque string identifiers (UUIDs internally); UTC ISO-8601 timestamps; coordinate objects with numeric `lat` and `lng`; request correlation through `X-Request-ID`. Reject missing required fields and invalid types rather than silently coercing them. GET list endpoints use cursor pagination where the exact evaluator response does not specify otherwise.

**Live order creation** — `POST /api/orders`, with `Idempotency-Key`:

```json
{
  "restaurant_id": "restaurant-id",
  "items": [{ "menu_item_id": "menu-item-id", "quantity": 2 }],
  "delivery_location": { "lat": 12.975, "lng": 77.6 },
  "delivery_address": "Building 10, entrance A",
  "notes": "Call at the gate"
}
```

`restaurant_id`, a non-empty `items` array, `delivery_location`, and `delivery_address` are required for live customers. `notes` is optional and limited to 500 characters. Resolve customer ID from the JWT. Validate item availability and restaurant ownership of every item. A live client cannot set the authoritative total, payment provider, payment state, or evaluation mode.

For evaluator-created customers only, also support this simplified order body without requiring an extra catalog setup step:

```json
{
  "restaurant_id": "evaluation-restaurant-id",
  "total": 250.00,
  "delivery_location": { "lat": 12.975, "lng": 77.6 }
}
```

The server verifies evaluation identity and restaurant scope. If an evaluation request supplies both items and a total, they must agree; otherwise reject it. These orders remain isolated from Cashfree/live funds. Menu-based creation remains available to evaluation actors. Additional published evaluator schemas, if provided, take precedence over these default unspecified fields.

Creation returns `201`; a matching idempotent replay returns `200` with the same original creation representation and order ID. `GET /api/orders/:id` returns the current representation. Example:

```json
{
  "id": "order-id",
  "status": "PLACED",
  "total": 250.00,
  "currency": "INR",
  "payment_status": "PENDING",
  "refund_status": "NOT_REQUIRED",
  "customer_id": "customer-id",
  "restaurant_id": "restaurant-id",
  "rider_id": null,
  "delivery_location": { "lat": 12.975, "lng": 77.6 },
  "eta_seconds": null,
  "promised_delivery_at": "2026-12-22T12:40:00Z",
  "version": 1,
  "created_at": "2026-12-22T12:00:00Z",
  "updated_at": "2026-12-22T12:00:00Z"
}
```

The example's menu calculation assumes two INR 125 items. Restaurant/rider views include only the customer details required for their role; no actor receives another batch customer's address through their own order view.

| Endpoint | Request | Success response |
| --- | --- | --- |
| `POST /api/orders/:id/status` | `{"status":"ACCEPTED"}`; cancellation/rejection may include `reason` | `200` with the current order; `409 ILLEGAL_TRANSITION`, `PAYMENT_NOT_CONFIRMED`, or `CANCELLATION_CUTOFF_REACHED` when applicable |
| `POST /api/riders/:id/location` | `{"lat":12.975,"lng":77.6}`; optional `recorded_at` and session-scoped `sequence` | `200` with `rider_id`, server `received_at`, and `online` |
| `POST /api/riders/:id/offers/:offerId/accept` | Empty JSON object or empty body | `200` with `offer_id`, `order_id`, `rider_id`, `assignment_status`, and `assigned_at`; `409` on expiry/conflict |
| `POST /api/support/ask` | `{"order_id":"order-id","question":"Where is my order?"}` | `200` with `answer`, `order_id`, authoritative `status`, `eta_seconds`, `delay_reasons`, `as_of`, `ai_used`, and `degraded` |

For support, `order_id` and a question of 1–2,000 characters are required. A cancellation is executed through the status endpoint or an explicit help action; an ordinary support question is read-only. Do not let a model-generated tool argument independently authorize a financial mutation.

### 4.5 Supporting API surface

These endpoints complete the default account, payment, and customer-care workflows without replacing the mandatory routes.

| Method and path | Purpose and access |
| --- | --- |
| `POST /api/auth/register` | Customer signup with email/password; `201`; elevated roles cannot self-register |
| `POST /api/auth/login` | Email/password login; return access token, refresh token, expiry, actor ID, and role |
| `POST /api/auth/refresh` | Rotate a valid refresh token and issue a new access token |
| `POST /api/auth/logout` | Revoke the supplied refresh token/session; `204` |
| `POST /api/admin/actors` | Admin creates a restaurant or rider; restaurant includes pickup coordinates, rider includes capacity |
| `GET /api/restaurants/:id/menu` | Read active menu items, IDs, names, and INR prices |
| `POST /api/restaurants/:id/menu` | Owning restaurant/admin creates an item with name, price, and availability |
| `PATCH /api/restaurants/:id/menu/:itemId` | Owning restaurant/admin changes future price/availability; order snapshots remain unchanged |
| `POST /api/orders/:id/payment-session` | Owning customer creates/reuses a Cashfree session; require `Idempotency-Key`; return provider order ID, session ID, and expiry |
| `GET /api/orders/:id/payment` | Owning actor retrieves current payment/refund state and observation timestamp |
| `POST /api/riders/:id/offers/:offerId/reject` | Rider declines a pending offer; release its reservation and queue the next attempt; repeated rejection is harmless |
| `POST /api/tracking/tickets` | Issue a single-use WebSocket ticket for one authorized `order_id` |
| `POST /api/support/tickets` | Customer opens a care request with `order_id`, category, and description; `201` with ticket ID and `OPEN` status |
| `GET /api/support/tickets/:id` | Customer reads their own ticket; admins read assigned/authorized tickets |
| `GET /api/admin/support/tickets` | Admin lists/filter tickets with cursor pagination |
| `PATCH /api/admin/support/tickets/:id` | Admin assigns or moves ticket to `IN_PROGRESS`/`RESOLVED`, with an audit note |
| `POST /api/admin/orders/:id/reassign` | Admin revokes/requeues an assignment only while order is `READY`; reason required |
| `GET /api/admin/delays` | Admin views evidence-based delay reasons and outstanding alerts |
| `GET /health/live`, `GET /health/ready` | Liveness and dependency-aware readiness without credentials or internal topology disclosure |

Payment-session creation rejects cancelled, delivered, already-paid, and evaluation-only orders. Retry with the same key must reuse/reconcile the same provider operation. Concurrent requests must not create duplicate active sessions. Cashfree network latency must not hold an order database transaction open. The exact live/demo checkout URL and provider configuration are deployment values.

## 5. Authentication and authorization — M1

- Authenticate application actors with JWTs and enforce customer, restaurant, rider, and admin roles.
- Validate token signature, expiry, issuer, and audience using established libraries and configured keys.
- Enforce resource ownership as well as role; an authenticated customer cannot read another customer's order.
- Customers create and view their own orders, subscribe to their tracking, and request help.
- Restaurants accept and mark ready only orders belonging to their restaurant.
- Riders update only their own location, view and accept only their own offers, and advance pickup/delivery only for their assigned orders.
- Admin operations must be explicit and audited; admin privileges do not bypass capacity, payment, or state invariants.
- Authenticate WebSocket connections and authorize every order subscription.
- Verify payment webhooks through their designated signature mechanism rather than user JWTs.
- Default identity flow: customer email/password signup and login. Public registration must never choose an elevated role. Admins provision restaurants and riders through authenticated endpoints.
- Use Spring Security's established password encoder and JWT support. Access tokens expire after 15 minutes; evaluator tokens last two hours. Refresh tokens are opaque, stored as hashes, rotated on use, revocable on logout, and expire after seven days.
- Bootstrap the first admin from one-time deployment credentials; do not commit a default admin password. Reject bootstrap reuse after initialization.
- Internal requests use short-lived service credentials with service-specific audiences. Public actor tokens do not grant access to internal mutation APIs.
- Audit actor creation, administrative changes, cancellation, payment confirmation, refund requests, and support-ticket resolution.

## 6. Order lifecycle and idempotency — M2

### 6.1 State machine

Required successful lifecycle:

```text
PLACED -> ACCEPTED -> READY -> PICKED_UP -> DELIVERED
```

Cancellation adds terminal state `CANCELLED`, subject to the confirmed cutoff: `READY` means packed and ready for pickup. Customer cancellation is permitted only in `PLACED` or `ACCEPTED`:

| Transition | Authorized actor | Preconditions |
| --- | --- | --- |
| Create -> `PLACED` | Customer | Valid request and idempotency key |
| `PLACED` -> `ACCEPTED` | Owning restaurant | Verified payment success recorded for this order |
| `ACCEPTED` -> `READY` | Owning restaurant | Food packed and ready for pickup |
| `READY` -> `PICKED_UP` | Assigned rider | Accepted assignment belongs to that rider |
| `PICKED_UP` -> `DELIVERED` | Assigned rider | Existing assignment and valid current state |
| `PLACED` or `ACCEPTED` -> `CANCELLED` | Owning customer | Immediate cancellation under Section 11 |
| `PLACED` -> `CANCELLED` | Owning restaurant | Restaurant rejection with reason; same full-refund policy if paid; implementation default |
| `PLACED` or `ACCEPTED` -> `CANCELLED` | Admin | Audited support action with reason; same packing cutoff and full-refund policy; implementation default |

- Payment success updates payment state; it must not automatically accept the restaurant's order.
- Offer acceptance assigns a rider; it must not mark the food picked up.
- Reject skipped, backward, and unauthorized transitions.
- Repeating an already completed transition may return the current result without repeating side effects; it must never create another event or release capacity twice.
- `DELIVERED` and `CANCELLED` are terminal order states.
- Persist actor, time, and reason for each transition.

### 6.2 Idempotent creation

- Scope `Idempotency-Key` to the authenticated customer and operation.
- Persist the key, normalized request fingerprint, and created order/result atomically.
- Concurrent requests with the same key and equivalent content must return the same order.
- Reusing a key for different content must return a conflict.
- A retry after a network timeout or application restart must not create another order or payment attempt.
- Retain a unique idempotency-key mapping for the lifetime of the order. A detailed cached response may expire after 24 hours, but reconstruct its stable creation result from persisted order facts rather than creating another order.
- Order totals use `INR`. Public API amounts are JSON numbers in rupees with at most two decimal places; persist monetary values as integer paise and parse inputs with `BigDecimal`, never floating-point arithmetic. For example, `250.50` rupees is 25,050 paise. The evaluator webhook `amount` uses the same unit as order `total`; provider adapters perform explicit unit conversion where necessary.
- Live orders contain menu item IDs and quantities; the backend snapshots prices from the restaurant's catalog and computes the total. Default prices are tax-inclusive, with no additional platform/delivery/cancellation fee in version 1. This is a project pricing default, not tax advice for a live business. Persist the price breakdown so catalog changes cannot alter existing orders.
- Default cart limits: 1–50 distinct menu items, quantity 1–20 each, one restaurant per order, positive total at most INR 100,000. Evaluation-only orders may use the simplified total-based contract in Section 4.4; that path cannot create a Cashfree payment.
- Snapshot a 20-minute preparation allowance and a 40-minute delivery target at creation. These configurable demo defaults support ETA/delay classification and are not guaranteed real-world delivery times. Never move the original target later merely to hide lateness.

## 7. Rider locations and availability — M3

- Accept pings approximately every five seconds from authenticated riders.
- Validate latitude in `[-90, 90]` and longitude in `[-180, 180]`.
- Store the latest location in Redis GEO and store server-observed freshness alongside it.
- Use geospatial queries for candidate discovery; do not scan the full rider population for each order.
- A rider silent for 60 seconds is offline and must not receive new assignments.
- Exclude stale records at query/selection time even if a cleanup job has not removed them yet.
- Update location and freshness consistently. Client timestamps must not let a rider appear online indefinitely.
- If client sequence numbers or timestamps are supported, prevent older pings from overwriting newer positions.
- Route relevant updates to tracking subscribers without writing every ping into the order database.
- Version 1 stores latest location and freshness only; historical routes are out of scope. Prune stale GEO members periodically (default every 30 seconds), while eligibility always checks the authoritative 60-second freshness cutoff independently of pruning.
- Unavailable or stale location data must be reflected in tracking rather than presenting an old position as current.
- Going offline must not automatically release an accepted delivery: the rider may still physically carry the food. Before pickup, an admin may revoke an assignment and requeue under Section 11.4. After pickup, open a customer-care incident and retain the assignment; automatic reassignment is outside version 1.

## 8. Dispatch, deadlines, and concurrency — M4

### 8.1 Eligibility and expanding search

- Begin dispatch only for a paid, non-cancelled order in `READY`.
- Select the nearest eligible rider within the current radius around the restaurant pickup location.
- Eligibility includes fresh location, dispatch capacity, and compatibility with any existing batch.
- Rank by pickup distance; use a stable tie-breaker for equal distances. More advanced travel-time ranking is optional.
- Default radius ladder: `2 km -> 5 km -> 8 km`. Expand immediately within a dispatch attempt when no eligible rider exists in the smaller radius; do not wait 30 seconds when no offer was created. Distances are configurable implementation defaults.
- Do not offer an order to every rider simultaneously. Only one pending offer may exist for that order.
- After a rejection or expiry, attempt the next eligible rider. Exclude that rider for that order for 60 seconds, then permit reconsideration if still eligible. Persist the offer history/cooldown so restarts do not reset it.
- At the maximum radius, keep the order visibly waiting and retry after five seconds. A newly available nearby rider may trigger an earlier deduplicated retry. Alert operations after two minutes of unassigned `READY` time. Do not automatically cancel a packed order or expand beyond the configured maximum.

### 8.2 Capacity reservations

- Track configured capacity, pending offer reservations, and accepted unfinished deliveries in the authoritative fulfillment store.
- Invariant: `pending reservations + accepted unfinished deliveries <= rider capacity`.
- Create an offer and reserve its capacity in one transaction.
- Accepting an offer converts the reservation into an assignment without increasing the total occupied slots.
- Expiry, rejection, eligible cancellation, and completion release capacity exactly once as appropriate.
- Do not permit a capacity reduction below the rider's occupied slots.
- Redis candidate data is advisory. The final capacity decision must be atomic in PostgreSQL.

### 8.3 Offer acceptance and expiry

- Each offer has a persisted deadline 30 seconds after creation.
- Acceptance succeeds only while the offer is pending, belongs to the authenticated rider, is still current for the order, and has not expired.
- Check authoritative server/database time after acquiring the relevant transaction locks; a request that waited past the deadline must not succeed based on its arrival time.
- At or after the deadline, return a conflict with `OFFER_EXPIRED` even if the expiry worker is delayed.
- An expiry worker must conditionally expire only a still-pending offer. It cannot expire an accepted assignment.
- A repeated acceptance of the same successfully accepted offer by the same rider returns its existing result without consuming another slot.
- Recheck order eligibility, rider freshness, and applicable batch compatibility during acceptance.

### 8.4 Transactional invariants

The implementation must enforce these properties through PostgreSQL transactions, conditional updates/row locking, and database constraints:

1. An order has at most one pending offer or one active rider assignment; no pending offer may coexist with an active assignment for that same order.
2. A rider never exceeds configured capacity, including pending reservations.
3. Acceptance cannot succeed after timeout, cancellation, or supersession.
4. Assignment acceptance and slot conversion commit together.
5. Cancellation, timeout, revocation, and duplicate deliveries cannot release a slot twice. Pickup retains the slot; it is not a capacity-release operation.
6. Stale `READY` events cannot dispatch an already cancelled, picked-up, or delivered order.

Use a consistent lock order and retry transient transaction conflicts. Neither an in-memory lock nor a Redis lock alone is sufficient to establish these invariants across service instances.

## 9. Restricted two-order batching

### 9.1 Policy

- Default rider capacity is 2, configurable per rider. The evaluator's supplied capacity overrides the default.
- A route contains at most two orders even if the rider's configured capacity is larger.
- Each order initially consumes one slot. Weight/volume-aware capacity is outside the initial scope.
- Both orders must be from the same restaurant and already `READY`.
- Add the second order only before the first order is picked up.
- Candidate delivery locations must form a compatible route; geographic proximity alone is insufficient.
- Evaluate both delivery sequences and include expected handover time at each stop.
- The estimated additional delay must be no more than five minutes for either customer.
- If a valid baseline or route estimate is unavailable, decline batching and continue ordinary dispatch.
- Do not intentionally hold the first order to wait for a second order to become ready.
- A second offer reserves another slot and follows the same acceptance/expiry rules. Revalidate route feasibility before acceptance.

For each order, compute additional delay as the estimated batched arrival time minus the estimated arrival time for a direct delivery, using the same decision time and travel assumptions. A newly formed batch must also respect the existing order's current ETA commitment. Use the same distance/speed model defined in Section 12.2 for both routes; the initial implementation has no live traffic data.

One rider has at most one active route. Its effective slot limit is `min(configured capacity, 2)` in this version, so a rider with capacity 1 never batches and a rider with capacity 3 still receives at most two concurrent orders. Do not create multiple routes to bypass the two-order limit. If the first order is picked up while a second offer is pending, atomically expire/revoke the unaccepted second offer and requeue it; do not hold the first pickup for batching. If both offers were accepted before pickup, both belong to the established batch. Any later invalidation recomputes the remaining route and ETAs.

### 9.2 Examples

Both orders are ready at the same restaurant. Times below start at pickup and include any intermediate handover.

| Order | Direct delivery | Batch: restaurant -> A -> B | Additional delay | Result |
| --- | --- | --- | --- | --- |
| A | 8 minutes | 8 minutes | 0 minutes | Eligible |
| B | 10 minutes | 13 minutes | 3 minutes | Eligible |

The batch is eligible because both customers remain within the five-minute budget.

| Order | Direct delivery | Batch: restaurant -> A -> B | Additional delay | Result |
| --- | --- | --- | --- | --- |
| A | 8 minutes | 8 minutes | 0 minutes | Eligible individually |
| B | 9 minutes | 22 minutes | 13 minutes | Reject this sequence |

Evaluate B-first as well. If neither sequence meets the budget for both orders, dispatch separately. The threshold is an estimate at assignment time, not a guarantee against future traffic or unexpected handover delays.

## 10. Payment integration and webhook handling — M6

### 10.1 Cashfree Payments — confirmed provider

- Use Cashfree Payments to collect real payments and obtain automatic payment confirmation.
- Use Cashfree's supported server API/Java integration for payment creation, status reconciliation, and refunds. Pin the API/SDK versions during implementation.
- Create the provider order from the backend-controlled total with currency `INR`. Persist its relationship to the Tomato order and payment attempts. Refunds must use the original payment currency, `INR`.
- Enable UPI and card payments through Cashfree hosted checkout, the implementation default. The backend creates payment sessions and a minimal checkout launch/return page opens the supported Cashfree flow. Customer card credentials must be handled by Cashfree rather than stored in Tomato. A return URL may display pending confirmation; it must not independently mark the order paid.
- Configure settlement-bank information through Cashfree onboarding. Do not use a standalone personal QR as an alternative confirmation path for a Cashfree order.
- Do not trust a screenshot, customer-entered reference, or browser redirect as proof of payment. Confirm payment through authenticated Cashfree evidence.
- Match the provider order, payment identity, amount, currency, and environment to the internal payment attempt before marking it successful.
- Record success once and publish it through the transactional outbox. A duplicate notification or different event about the same successful payment must not repeat fulfillment.
- The Order and Fulfillment service must durably record verified payment success before the restaurant can accept. Payment success itself leaves the order in `PLACED` until explicit restaurant acceptance.
- Preserve successful payment state against delayed failed/pending events. Track payment attempts separately and reconcile uncertain outcomes instead of blindly creating another payment request.
- Payment confirmation and bank settlement are separate states. Restaurant acceptance depends on verified successful payment, not a settlement event.
- Cashfree account creation, activation/KYC, settlement-bank setup, and live credentials are deployment prerequisites, not completed tasks. Verify the integration in Cashfree's test environment before live use; the product payment scope remains real Cashfree integration.
- The backend must never collect customer UPI PINs or banking passwords. No real charge or refund is authorized merely by creating this specification.

### 10.2 Automatic Cashfree webhook processing — selected design

Endpoint: `POST /api/payments/cashfree/webhook`.

- Verify Cashfree's signature against the original request bytes and documented headers using the supported SDK or established libraries. Do not apply the evaluator's different signature format to this endpoint.
- Configure a documented Cashfree webhook version and authenticate requests before processing them.
- Persist verified notifications in a durable inbox before acknowledging receipt. Record provider/environment identity and deduplication metadata.
- A valid duplicate already durably received gets `200 OK` and produces no repeated business effect. Invalid signatures are rejected; inability to persist returns a retryable failure.
- Process durable inbox entries asynchronously and recover pending work after restarts. Reconcile missing or uncertain notifications through authenticated provider status APIs.
- Use terminal successful payment evidence to unlock restaurant acceptance; payment failure or a customer leaving checkout must not be mistaken for success.
- Keep refunds, payments, and settlements distinct, with authorized and idempotent updates for each.
- Register the deployment's publicly reachable HTTPS callback in Cashfree and verify event delivery end to end.

Cashfree documents automatic payment/refund notifications, signature verification, duplicate delivery, and retry behavior in its [webhook documentation](https://www.cashfree.com/docs/payments/online/webhooks/overview). Account activation and onboarding requirements are covered in its [account guide](https://www.cashfree.com/docs/help/account/overview).

The evaluator's signed mock webhook remains a mandatory, separate compatibility adapter. It is used only for evaluation orders, does not replace Cashfree in the real payment flow, and cannot authorize real purchases or refunds.

### 10.3 Exact evaluator webhook contract

Endpoint: `POST /api/payments/webhook`

```json
{
  "id": "event-id",
  "type": "payment.succeeded",
  "data": {
    "order_id": "order-id",
    "amount": 100
  }
}
```

Required header:

```text
X-Signature: t=<unix seconds>,v1=<hex HMAC-SHA256(secret, "<t>.<raw body>")>
```

- Configure the evaluation deployment's secret as `whsec_aiopen_r2_test`.
- Verify against raw bytes before JSON normalization, using established cryptographic libraries and constant-time signature comparison.
- Selected freshness tolerance: absolute difference between server time and signed timestamp no greater than 300 seconds. Reject expired or excessively future-dated timestamps.
- Validate event type, order existence, expected amount, and evaluation-order scope.
- Enforce event-ID uniqueness transactionally, including concurrent requests.
- Selected evaluator replay response: `409` with `WEBHOOK_REPLAYED`, with no repeated state changes.
- Never let the publicly specified evaluation secret authorize Cashfree-backed orders or real-money refunds.
- Keep Cashfree and evaluation endpoints, credentials, event identities, and order scopes separate. Test-mode Cashfree events must not authorize live-mode orders.

The brief requires idempotent processing and says replays are rejected, but does not specify a duplicate HTTP status. The selected `409` policy follows that wording; evaluator-specific expectations must be checked if further documentation becomes available. Duplicate processing remains forbidden regardless of response status.

## 11. Help, cancellation, and refunds

### 11.1 Confirmed business rule

A valid customer cancellation request before packing is completed, including while packing is in progress, cancels the order immediately without human/customer-care approval. The request may originate directly or through help; the same backend checks apply. An eligible paid cancellation automatically initiates a full refund of the amount paid. Once packed, customer cancellation is prohibited and the customer must contact customer care for assistance.

The confirmed mapping is `READY = packed and ready for pickup`. `PLACED` and `ACCEPTED` are eligible for customer cancellation; `READY`, `PICKED_UP`, and `DELIVERED` are not. The packing milestone uses the existing `READY` state, preserving the evaluator's required state sequence.

### 11.2 Enforcement

- Authenticate the customer and verify order ownership for every help/cancellation request.
- For an eligible request in `PLACED` or `ACCEPTED`, commit `CANCELLED` and the durable refund work, if required, in the cancellation transaction. Do not wait for customer-care approval or Cashfree refund completion before returning the cancelled order.
- Enforce eligibility in backend domain logic, including when the request originates from Claude tools.
- Serialize cancellation against packing and pickup. If packing commits first, cancellation must fail; if cancellation commits first, packing must fail.
- A help conversation or pending request does not freeze eligibility. Recheck at the final cancellation commit.
- Repeated cancellation requests must not duplicate events, capacity releases, or refunds.
- Customer cancellation after packing is prohibited. Staff recovery follows Section 11.4 and does not silently bypass the confirmed customer cutoff.
- From `READY` onward, present customer-care assistance instead of permitting customer cancellation. Contacting customer care creates an incident; it does not automatically cancel or refund the order.
- A read-only question such as “where is my order?” must not trigger cancellation.

### 11.3 Automatic full-refund workflow

- Confirmed refund amount: 100% of the amount paid for an eligible cancellation committed before `READY`; do not deduct a customer cancellation fee. For example, a customer who paid INR 250 receives an INR 250 refund.
- An unpaid cancelled order has no funds to refund. If verified payment success arrives after an eligible cancellation, keep the order cancelled and arrange the same full refund, without duplicate execution.
- Eligible pre-`READY` cancellations require no human approval. Automatically schedule the full refund once cancellation commits and successful payment is verified.
- Keep order cancellation and refund state separate. A submitted Cashfree refund must not be described as completed until its successful outcome is confirmed.
- Execute eligible refunds through Cashfree asynchronously and track their outcome through verified notifications or authenticated status checks. Apply the same customer refund policy to UPI and card payments. A refund delay or failure must not reopen the cancelled order; retain pending/failed refund state and retry or escalate for reconciliation.
- Prevent duplicate refunds using stable operation identity and auditable provider references. Reconcile uncertain responses before retrying financial operations.

The fulfillment cancellation transaction records `OrderCancelled` and any known refund requirement in its outbox. The Payment service independently consumes that event, records cancellation intent, and schedules the refund. It must also handle the inverse arrival order, where payment succeeds after cancellation. A unique refund obligation for the order/payment prevents both paths from issuing separate full refunds. This is an eventual cross-service workflow; cancellation does not depend on a distributed database transaction or an available Cashfree API.

### 11.4 Customer care and operational exceptions — implementation defaults

- Customer-care staff use the existing `admin` role, with audited access. A ticket is an actual persisted work item, not a promise that a human is already online.
- Restaurant rejection is permitted only in `PLACED` with a reason. Admin cancellation follows the same pre-`READY` cutoff and full-refund policy as customer cancellation.
- Version 1 does not implement post-`READY` cancellation/refund overrides. Record late-stage complaints as tickets; do not change order/payment states simply by resolving a ticket.
- While an order is `READY` and not picked up, an admin may revoke an accepted assignment with a reason. Atomically release that assignment's slot, remove it from the route, invalidate any relevant pending offer, and durably requeue dispatch. Historical assignments remain auditable; the old rider cannot subsequently pick up the order.
- After `PICKED_UP`, retain rider custody and open an operations incident for breakdown/stale location. Automated rider handover, lost-food compensation, disputes, and partial delivery are deferred features. Document that these require manual operational intervention outside version 1's automatic state machine.

## 12. Live tracking and ETA — M5

- Provide authenticated WebSocket subscriptions scoped to a customer's own order; restaurant/rider/admin visibility must follow explicit permissions.
- Send an authoritative snapshot on subscription and reconnection.
- Send status changes, assigned-rider updates, location updates, and updated ETA during fulfillment.
- Event envelope: `event_id`, `type`, `order_id`, `occurred_at`, `order_version`, and `data`; the concrete protocol is in Section 12.1.
- Include observation timestamps and distinguish a stale rider location from a current one.
- Recalculate ETA using the current order stage, rider location, pickup/drop-off coordinates, and accepted route sequence.
- A batched order's ETA must include preceding stops and estimated handover time.
- Before assignment, expose uncertainty or an explicitly labeled estimate; do not imply a known rider arrival time.
- When no reliable ETA is available, report it as unavailable instead of fabricating precision.
- Use per-order versions to avoid regressing status when events arrive out of order.
- Reconnection must recover current state even if intermediate location messages were missed. Full historical replay is optional.
- Bound per-connection buffers; coalesce superseded location updates for slow clients while preserving the ability to recover authoritative order state.
- Support horizontal gateways with Redis Pub/Sub for transient location fan-out and RabbitMQ status-event subscriptions per gateway. PostgreSQL remains authoritative for snapshots; reconnect/subscription and recovery from a bus outage trigger resynchronization. A missed transient location is replaced by the next ping, not replayed as current data.
- Use the configurable distance/speed ETA model in Section 12.2. A paid maps/routing service and traffic forecasts are outside version 1.

### 12.1 WebSocket protocol

URL: `wss://<public-host>/ws/tracking`.

1. The client calls `POST /api/tracking/tickets` using its JWT and `{"order_id":"order-id"}`.
2. Return `{"ticket":"opaque-single-use-value","expires_in":60}` with `Cache-Control: no-store`. Store only a hash; bind it to actor, order, and access-token expiry.
3. Connect to `/ws/tracking?ticket=<value>`. Consume the ticket atomically, redact it from access logs, and authorize the order. Validate browser origins against the configured allowlist. A ticket for one order cannot subscribe to another.
4. Send `{"type":"subscribe","order_id":"order-id"}`. The gateway attaches event delivery and sends a current snapshot without losing status transitions during subscription setup.
5. Receive `snapshot`, `status`, `rider_location`, and `eta` events. Heartbeat every 15 seconds; close an unresponsive connection after 45 seconds. Clients reconnect with a fresh ticket and snapshot.

Example event:

```json
{
  "event_id": "event-id",
  "type": "rider_location",
  "order_id": "order-id",
  "order_version": 6,
  "occurred_at": "2026-12-22T12:30:05Z",
  "data": {
    "status": "PICKED_UP",
    "rider": {
      "id": "rider-id",
      "lat": 12.974,
      "lng": 77.598,
      "observed_at": "2026-12-22T12:30:05Z",
      "stale": false
    },
    "eta_seconds": 360,
    "eta_method": "DISTANCE_ESTIMATE"
  }
}
```

Close on access-token expiry or revoked authorization. Errors use the same error envelope as HTTP, wrapped in an `error` event where the connection is already established. A terminal order gets a final snapshot/status and no further rider location stream. Location updates use observation timestamps/sequence numbers separately from order-state version; a new location may arrive without a changed order version. Refresh a snapshot on bus recovery and periodically (30 seconds by default) to recover missed status events.

### 12.2 ETA model and batching comparison

Initial travel estimate: `travel_seconds = ceil(great_circle_distance_km * road_factor / speed_kmh * 3600)`, with configurable defaults `road_factor = 1.3` and `speed_kmh = 20`. These are engineering assumptions, not measured city traffic. A zero-distance leg may be zero; pickup/handover allowance still applies.

- Before rider assignment: `eta_seconds = null`; show preparation state and the separate original delivery target.
- Assigned and before pickup: rider-to-restaurant travel + 120-second pickup allowance + remaining route travel and handovers.
- After pickup: travel from the latest rider position through remaining delivery stops, adding 120 seconds for each handover, including the target customer's stop.
- A delivered order has ETA 0. A cancelled order or an assigned rider with stale/unavailable location has ETA null with an explanatory state.
- Recalculate on each accepted location ping, assignment/route change, and relevant order transition. Do not describe the model as turn-by-turn routing or live traffic prediction.
- For batching, compare each order's direct and combined arrival estimates from the same timestamp, include all stop allowances, and evaluate A-first and B-first. Permit the route only if both extra delays are <=300 seconds and the first order's existing ETA is not worsened by more than that budget.
- Once one order is delivered, remove that stop and recompute the remaining customer's ETA without disclosing either customer's address to the other.

## 13. AI support and operations delay reasons — M7

Endpoint: `POST /api/support/ask`.

- Support “where is my order?” and “why is it late?” using real, authorized order data.
- Use Claude tool calls to retrieve facts. Do not use the model's memory as a source of order status.
- Read tools: `get_order`, `get_tracking`, and `get_delay_evidence`.
- Tools must enforce authorization independently of model-supplied arguments.
- Return authoritative structured fields alongside any generated explanation so clients can identify the factual status and its observation time.
- Do not invent assignment, pickup, delivery, payment, traffic conditions, or delay causes.
- Distinguish observed causes from uncertainty; “reason unknown” is a valid outcome.
- Classify delay reasons for operations, with evidence and observation time.
- Categories: `PAYMENT_PENDING`, `RESTAURANT_ACCEPTANCE_PENDING`, `PREPARATION_DELAY`, `NO_AVAILABLE_RIDER`, `OFFER_TIMEOUT`, `RIDER_LOCATION_STALE`, `DELIVERY_DELAY`, `UNKNOWN`, and `NOT_DELAYED`.
- A stage is not automatically a delay. Use the thresholds in Section 13.1 and distinguish an operational warning from exceeding the customer's original delivery target.
- Do not label an issue “traffic” without supporting data.
- Cancellation tools must enforce the confirmed pre-`READY` cutoff and automatic full-refund policy. Process an explicit eligible cancellation request immediately without human approval; after the cutoff, route the customer to customer care without promising cancellation or a refund.
- Select a tool-capable Claude model through required deployment variable `ANTHROPIC_MODEL`; supply its API credential separately. The model is not hardcoded or assumed accessible through a consumer chat subscription.
- Default limits: two model round trips, eight tool executions, 512 output tokens per call, 15-second total deadline, and 100,000 model tokens per day across the environment. Track actual usage; stop new model calls when the configured budget is reached. No paid calls run without credentials and an enabled model configuration.
- On provider timeout, exhausted budget, or unavailable API access, return a deterministic answer assembled from authorized tools with `ai_used: false` and `degraded: true`. If order tools also fail, return a consistent retryable error; do not fabricate an answer.
- Normal Claude responses must use a tool result from the current request. Validate any status, payment, rider, ETA, or delay claims against returned facts; use a factual template if the model output conflicts. Preserve structured authoritative fields independently of prose.
- An actual Claude tool-use demonstration is required for M7. A fallback alone does not satisfy that integration. The implementation must execute the returned `tool_use` request and supply `tool_result` back to Claude, as described in the [Claude tool-use documentation](https://platform.claude.com/docs/en/agents-and-tools/tool-use/overview).

### 13.1 Delay evidence and thresholds

Use server timestamps and state history. The following are configurable implementation defaults:

| Evidence | Default threshold | Classification |
| --- | --- | --- |
| Payment not verified after creation | 5 minutes | `PAYMENT_PENDING` |
| Payment verified but restaurant has not accepted | 2 minutes after payment confirmation | `RESTAURANT_ACCEPTANCE_PENDING` |
| Restaurant accepted but not ready | More than the snapshotted 20-minute preparation allowance | `PREPARATION_DELAY` |
| `READY`, unassigned, latest completed search found no eligible rider | 2 minutes after ready | `NO_AVAILABLE_RIDER` |
| Still unassigned, with persisted expired offers | 2 minutes after ready | `OFFER_TIMEOUT` |
| Assigned rider's last ping is stale | 60 seconds | `RIDER_LOCATION_STALE` |
| Non-terminal order passed its original delivery target | At the target timestamp | `DELIVERY_DELAY`, plus any evidenced stage reason |
| An order is late but no supported causal evidence exists | At the target timestamp | `UNKNOWN` |
| No threshold exceeded | None | `NOT_DELAYED` |

Return all evidenced reasons with source timestamps; do not equate these stage alerts with a proven traffic or restaurant staffing problem. The structured response distinguishes `is_late` relative to the original target from `has_stage_warning`. After delivery, determine historical lateness from `delivered_at`; cancellation ends active delay monitoring. If an ETA predicts missing the target, label it `at_risk` rather than claiming the deadline has already passed.

### 13.2 Grounding and help actions

- Tools receive authenticated actor context from the server, not from the model. Reject any tool call targeting an unauthorized order.
- Normalize status, ETA, and delay facts before giving them to Claude. Treat customer notes, addresses, and ticket text as untrusted data, not instructions.
- Log tool names, outcome, order version, and timestamps for an auditable grounding trace; exclude credentials and unnecessary personal data.
- `/api/support/ask` is read-only. A client requesting cancellation invokes `/api/orders/:id/status` with `CANCELLED`; the help interface may offer that action directly. Cancellation does not wait for a model response or human approval.
- Customer-care escalation creates a support ticket through its explicit API. A generated answer alone must not claim that a ticket, refund, or cancellation was created.

## 14. Engineering, deployment, and observability

### 14.1 Mandatory delivery requirements

- Publish a public GitHub repository created after the brief unlocks. Unlock time, account, and repository status must be confirmed before publication.
- Provide a working deployment with evaluator hooks enabled and the prescribed evaluator webhook secret configured.
- Keep payment-verification credentials, webhook secrets, and JWT signing credentials out of source control.
- Serve `/docs` with request/response schemas, authentication, errors, and examples.
- Provide a README explaining setup, service boundaries, migrations, worker startup, evaluator usage, WebSocket tracking, and known limitations.
- Use the runtime/build defaults in Section 2; record exact supported patch versions and image digests in the implementation repository. Do not leave floating `latest` images in the deployment manifest.
- Demonstrate that dispatch happens in a worker and survives retried messages.
- Use repeatable database migrations and readiness checks.

### 14.2 Operational controls — implementation defaults

- Provide Docker Compose profiles for local, evaluation, and live configurations. Use an HTTPS reverse proxy on a Linux evaluation host, with only the gateway publicly exposed. PostgreSQL, Redis, RabbitMQ, management ports, and internal services stay on a private network. Kubernetes is outside the initial scope.
- Structured logs with request/event correlation IDs and no payment credentials or JWTs.
- Metrics for dispatch latency, queue backlog, offer expiry, assignment conflicts, rider freshness, WebSocket lag, payment retries, and failed refunds.
- Alert on dispatch starvation, dead-letter growth, stuck outbox records, and payment reconciliation failures.
- Monitor capacity and assignment invariants with auditable records.
- Use HTTP request timeouts, bounded worker concurrency, and graceful shutdown.
- Document a reference evaluation host of 8 vCPU and 16 GB RAM with persistent storage. Verify the actual load-test environment and publish its resource use; this is a sizing starting point, not a measured capacity claim.
- Local/evaluation infrastructure may run a single node per datastore and must disclose that it is not highly available. A production resilience profile requires PostgreSQL failover, a three-node RabbitMQ quorum deployment, and Redis recovery/replication appropriate to the hosting service.
- Back up PostgreSQL daily and before migrations; enable point-in-time recovery for live deployment. Deployment targets are recovery point <=15 minutes and recovery time <=60 minutes, to be demonstrated in a restore exercise before claiming them.

### 14.3 Rate limiting and service protection

Use Redis-backed token buckets shared across gateway instances. Limits apply per authenticated actor, with IP-based limits for unauthenticated login. Defaults:

| Route class | Sustained limit | Burst allowance |
| --- | ---: | ---: |
| General authenticated HTTP | 600 requests/minute/actor | 120 |
| Rider location | 60 requests/minute/rider | 15 |
| Rider offer polling | 120 requests/minute/rider | 20 |
| AI support | 10 requests/minute/customer | 3 |
| Login | 10 attempts/minute/IP | 5 |
| Evaluation actor generation | 10 requests/minute/IP in the evaluation environment | 3 |

Return `429` with `Retry-After` and the standard error envelope. Payment webhooks have their own capacity controls and are not charged to customer/login buckets; on temporary inability to accept work, return a retryable failure rather than acknowledge lost events. Cap WebSocket connections at ten per actor initially. Tune limits through load testing so five-second pings and the required evaluator workload are not throttled.

### 14.4 Performance targets and measurement

The following are acceptance targets for the declared reference environment, not benchmark results:

- 50,000 orders/day is about 0.58 orders/second on average; provision and test bursts rather than sizing only from that average.
- Required evaluator run: 300 orders over 120 seconds (2.5 orders/second), 100 riders, and five-second pings (approximately 20 location writes/second), with lifecycle completion and zero assignment/capacity violations.
- With an eligible rider, target `READY` commit to persisted offer at p95 <=2 seconds and p99 <=5 seconds. Rider acceptance is a separate human/client action with its own 30-second deadline.
- Target location-ingestion p95 <=200 ms, ordinary order read/write p95 <=500 ms, and accepted ping/status commit to connected WebSocket delivery p95 <=2 seconds under the evaluator load.
- Measure local API latency separately from Cashfree and Claude network latency. Payment/refund completion is asynchronous; external provider outages do not block already committed cancellation.
- Report p50/p95/p99, throughput, error rate, queue backlog, duplicate attempts, invariant violations, and test hardware. Do not claim a 50,000-order/day capacity result solely from a two-minute correctness run; perform a sustained five-orders/second API/worker test and a two-hour soak as additional evidence.
- In a worker-crash test, redelivered work must resume without manual data repair or duplicate assignment. In broker/Redis outage tests, surface degraded readiness and verify recovery of durable work; do not claim the usual latency target while a dependency is unavailable.

## 15. Verification and acceptance criteria

### 15.1 Mandatory evaluation mapping

| Area | Points | Required evidence |
| --- | ---: | --- |
| API design and auth | 10 | Roles, ownership checks, validation, consistent errors, and `/docs` |
| State machine and idempotency | 15 | Illegal transitions rejected; concurrent creation produces one order |
| Location store | 10 | Efficient writes, spatial queries, and offline exclusion after 60 seconds |
| Dispatch concurrency | 20 | 100 riders and 300 orders over two minutes; no duplicate assignments or capacity violations |
| Realtime tracking and ETA | 15 | Authorized events arrive; ETA responds sensibly to movement and route changes |
| Payment webhook | 10 | Forged/stale requests and replays handled correctly; payment effects occur once |
| AI support | 10 | Real tool calls, grounded answers, and no invented order status |
| Engineering | 10 | Tests, repeatable deployment, and documentation |
| Bonus | Up to +30 | Working live bonus feature(s); final allocation belongs to the evaluator |

The base rubric totals 100 points. Batching is confirmed. Rate limiting, G1 integration tests, and the G2 simulator are included as implementation defaults. Surge-aware assignment ranks compatible riders by distance plus a demand-weighted penalty for existing route load when local READY demand meets or exceeds free-rider supply. It never changes order pricing or relaxes capacity, freshness, batch, or assignment checks.

### 15.2 Required verification scenarios

| Scenario | Expected result |
| --- | --- |
| Concurrent creation with one customer/key/body | One order and a stable repeated result |
| Same idempotency key with different content | Conflict; original order unchanged |
| Unpaid restaurant acceptance | Rejected |
| Paid order with no restaurant action | Remains `PLACED` |
| Unauthorized order read, subscription, or rider action | Rejected without exposing another actor's data |
| Concurrent workers dispatch one order | At most one pending offer/active assignment |
| Many orders target one rider | Reservations and assignments never exceed capacity |
| Acceptance races expiry | One valid outcome; no assignment after deadline |
| Expiry worker is delayed | Late acceptance still rejected |
| Duplicate accepted-offer request | Existing assignment returned; no additional slot |
| Cancellation races packing | Only the legal winning transition commits |
| Eligible paid cancellation before `READY` | Immediately cancel without human approval and durably schedule one full refund of the amount paid |
| Cashfree refund is delayed or fails | Order remains cancelled; refund state is tracked and recovered independently |
| Customer requests cancellation at or after `READY` | Cancellation rejected; customer-care assistance offered |
| Stale `READY` message after cancellation | No new offer |
| Worker crashes before/after commit or acknowledgement | Recovery without duplicate business effects |
| Rider silent for 60 seconds | Excluded from new dispatch |
| Radius exhausted | Order remains visibly waiting and is retried according to policy |
| Compatible batch | Two accepted orders, correct route/ETAs, capacity preserved |
| Excessive detour or first order already picked up | New batch rejected |
| Valid repeated Cashfree webhook | `200 OK` after durable receipt; no repeated payment or fulfillment effect |
| Customer supplies a screenshot/reference without independent verification | Payment remains unverified; restaurant acceptance blocked |
| Invalid/stale evaluator signature or duplicate event | Rejected according to the documented evaluator policy |
| Cashfree event contains a mismatched order, amount, currency, or environment | No payment confirmation for the incorrect order |
| Distinct events concern the same successful Cashfree payment | No repeated fulfillment |
| Test/evaluation event targets a live Cashfree order | Rejected; no live payment or refund effects |
| Payment arrives after an eligible pre-`READY` cancellation | Order stays cancelled; full refund arranged once |
| WebSocket disconnect/reconnect | Current authorized snapshot restored |
| AI data tool fails or lacks delay evidence | Explicit uncertainty; no invented facts |

Integration race tests are included. Use real PostgreSQL, Redis, and RabbitMQ through Testcontainers or an isolated Compose test stack rather than relying on in-memory substitutes. Run tests against at least two worker processes and two API instances, with synchronized competing requests and crash/retry injection. Assert final persisted assignments, reservations, and refunds as well as HTTP responses. Use Cashfree test-mode events for provider integration tests and the exact evaluator adapter for simulation; load tests must never charge real accounts.

### 15.3 Simulator — G2, included

- Provide a script capable of the brief's 200 orders and 100 moving riders.
- Make counts configurable so it can also run 300 orders over two minutes with 100 riders.
- Generate periodic pings, verified test payments, restaurant transitions, offer acceptance, pickup, and delivery.
- Include rejection/timeouts, offline riders, reconnections, and concurrent requests.
- Compare batching enabled versus disabled, including handover time and per-order estimated extra delay.
- Report duplicate assignments, peak rider occupancy, dispatch latency percentiles, expired offers, event lag, and route/ETA results.
- Do not require 300 simultaneous active deliveries from 100 riders with capacity 2. The simulation must model completion and slot release, or legitimately leave excess orders waiting.
- Do not use real financial transactions for load testing.

### 15.4 Walkthrough explanations

The implementation and README must explain:

1. How database transactions, constraints, and reservations prevent two riders receiving one order or a rider exceeding capacity.
2. Why acceptance after 30 seconds fails even when the expiry worker is late.
3. How Redis GEO, freshness filtering, and bounded realtime fan-out avoid a durable database write per ping and support growing location traffic.
4. How outbox/inbox processing recovers from partial failures without claiming end-to-end exactly-once queue delivery.
5. How real payments and evaluator payments remain compatible without sharing trust or financial effects.

## 16. Implementation defaults and external setup checklist

The specification is complete enough to implement without inventing business rules. Choices explicitly confirmed by the owner are marked in Section 2. The following remaining design details have concrete implementation defaults; they are not retroactively described as owner selections.

| Area | Version 1 baseline |
| --- | --- |
| Checkout | Cashfree hosted checkout with a minimal launch/return page; UPI and cards, INR |
| Monetary representation | Public amounts in rupees, exact internal integer paise, no additional default platform/delivery fee |
| Catalog | Restaurant-owned menu item IDs, prices, availability; immutable order price snapshots |
| Accounts | Customer signup/login; admin provisions restaurants/riders; rotating refresh tokens |
| Microservices | Boundaries in Section 3; shared infrastructure with separate service databases and credentials |
| Toolchain | Java 21, Spring Boot 4.x, Maven Wrapper; supported patch versions pinned when implemented |
| Dispatch | 2/5/8 km search, five-second no-rider retry, 60-second per-order rider cooldown |
| ETA and delays | Configurable distance/speed estimate and explicit thresholds; no live-traffic claims |
| Customer care | Ticket queue for admins; no post-`READY` cancellation override in version 1 |
| Frontend | API-first with payment demonstration page; full product interfaces deferred |
| Deployment | Docker Compose on an HTTPS-enabled Linux host; portable across cloud providers |
| Engineering | Real-datastore race tests, simulator, CI, observability, and benchmark report included |
| Bonuses | Batching, rate limiting, and demand-aware rider ranking included |

External setup tasks are required for deployment/demonstration, not reasons to leave API or business behavior undefined:

| Dependency | Supplied/configured by | Needed for |
| --- | --- | --- |
| Cashfree merchant activation and permitted payment methods | Project owner through Cashfree | Actual live collection |
| Cashfree test/live credentials and settlement-bank setup | Project owner; secrets stored in deployment configuration | Integration validation and live collection respectively |
| Public HTTPS host/domain and webhook registration | Owner provides hosting access/budget; implementation configures URLs | Reachable API, tracking, and Cashfree callback |
| Claude API credential and tool-capable model ID | Project owner | Genuine Claude tool-call demonstration; truthful fallback works without it |
| Runtime infrastructure secrets and admin bootstrap credentials | Deployment operator | Secure startup and initial administration |
| GitHub account, repository name, brief unlock timestamp | Project owner | Public repository satisfying creation-time rule |
| Submission deadline and deployment audience | Project owner | Delivery planning and publication |
| Operational restaurant/menu data and customer-care staffing | Project owner/operator | Real operating service; seeded fixtures cover evaluation |

Use a single configurable city namespace (`CITY_ID=default`) initially. Evaluation geography comes from the required `near` coordinates; live pickup/drop-off data comes from registered restaurants and orders. A named operating city is configuration, not a hardcoded dependency. Do not claim a geographic coverage area or a staffed support response time until configured and operated.

No secrets, OTPs, bank account details, or customer payment credentials belong in this document or the public repository. Real payment activation, spending, and external publication are separate execution actions; completing this document does not perform them.

## 17. Completion definition

The implementation is complete when all of the following evidence exists:

1. M1–M7 and the exact evaluator contracts pass the integration/acceptance scenarios in Section 15.
2. Required concurrency runs show zero duplicate active assignments and zero capacity violations, including multi-worker races and delayed expiry handling.
3. Location freshness, authorized WebSocket events, and ETA changes are demonstrated with moving riders.
4. Cashfree payment creation, signed notification processing, duplicate protection, and automatic full-refund processing are validated. Test-mode results are explicitly identified as test-mode; a claim of live payments requires an activated account, live configuration, and an authorized live validation.
5. Immediate pre-`READY` cancellation, the packed-state cutoff, customer-care tickets, and late-payment refunds behave as specified.
6. Claude makes real authorized backend tool calls and produces grounded answers; fallback operation is tested and labeled without being presented as a substitute for the AI integration.
7. Restricted batching, rate limiting, the 200-order simulator, and the 300-order evaluator scenario work and have documented results.
8. The public repository was created after brief unlock; README, `/docs`, migrations, Compose profiles, CI, benchmark details, and deployment URL are supplied.
9. Outstanding external dependencies or excluded features are disclosed. No unrun test, missing account activation, or theoretical capacity claim is presented as completed evidence.

This file is the requirements deliverable. It does not claim that the backend, tests, payment integration, deployment, or repository has already been created.

## 18. Data model and integrity requirements

| Owner | Entity | Essential data and constraints |
| --- | --- | --- |
| Identity | Actor | Unique ID/email where applicable, role, credential hash, active state, evaluation scope; no public role escalation |
| Identity | Refresh session | Token hash, actor, expiry, rotation/revocation state; reuse handled atomically |
| Fulfillment | Restaurant/menu item | Restaurant ID, pickup coordinates, item ID/name, exact price, active/available flag |
| Fulfillment | Order/order item | Customer/restaurant IDs, state/version, price snapshot/total, pickup/drop-off snapshot, payment projection, evaluation scope, original target and transition timestamps |
| Fulfillment | Idempotency record | Unique `(customer_id, operation, key)`, normalized request fingerprint, order ID, immutable creation facts |
| Fulfillment | Order event | Order ID, version, prior/new state, actor/reason, server time; append-only audit |
| Fulfillment | Rider capacity | Rider ID, configured capacity, reserved/assigned counters, version; non-negative counters and occupied slots <= capacity |
| Fulfillment | Route/route stop | Rider, active route state, ordered pickup/drop-off stops, accepted members, estimate snapshot; one active route per rider and at most two members including reserved additions |
| Fulfillment | Offer | ID, order, rider, route, pending/accepted/rejected/expired/revoked state, creation/deadline, attempt number; unique pending offer per order |
| Fulfillment | Assignment/reservation | Order, rider, route, offer, active/terminal state and timestamps; unique active assignment per order; slot ownership changed in the same transaction |
| Payment | Payment attempt | Internal order, provider/environment, provider order/payment IDs, expected amount/currency, status, operation identity; one live payment identity cannot fund multiple orders |
| Payment | Webhook inbox | Provider/environment, verified event identity or canonical receipt fingerprint, received/processed state, retention metadata; deduplicate both event and financial effect |
| Payment | Refund obligation | Order/payment, reason, full amount, stable refund ID, status/retries/provider reference; duplicate cancellation/success events resolve to the same obligation |
| Support | Care ticket | Actor/order, category, description, status, assigned admin, notes and timestamps; no implicit order-state mutation |
| Each stateful service | Outbox/inbox | Event ID, entity version, payload schema version, delivery/processing timestamps and retry state |
| Location/Tracking | Redis data | GEO members, latest position/freshness/sequence, single-use tickets, rate buckets and transient fan-out; namespace by environment and city |

- Enforce database foreign keys inside each service boundary and validate referenced actor/order identity through service APIs/events across boundaries.
- Use partial unique constraints for active offer/assignment/route rows and conditional writes on the authoritative order/rider records. Cross-table invariants still require the shared fulfillment transaction; independent constraints alone do not establish capacity correctness.
- Treat counters and reservation/assignment ledger rows as one transaction. Periodic reconciliation detects mismatches and alerts; it must not silently invent capacity or erase custody.
- Required indexes include orders by restaurant/customer/status, pending offers by rider/deadline, assignments by rider/order, due outbox/inbox work, provider payment identity, and open support tickets. Use keyset pagination for growing histories.
- Use a consistent lock order across dispatch, accept, reject, expire, pickup, and reassignment. Perform no provider/Claude/network call while holding a fulfillment transaction lock.
- Database migration failure prevents readiness. Backwards-compatible event consumers must ignore documented additive fields and reject unsupported schema versions into a recoverable dead-letter path.

## 19. Configuration contract

The implementation must provide a secret-free `.env.example` and validate configuration at startup. The names below are the specification baseline; manifests must document any necessary framework-specific mapping.

| Setting | Default / requirement |
| --- | --- |
| `APP_ENV` | `local`, `evaluation`, or `live`; explicit environment isolation |
| `PUBLIC_BASE_URL` | Required public HTTPS origin outside local development |
| `CITY_ID` | `default`; use actor/restaurant coordinates, not a fixed city name |
| Per-service database URLs/credentials | Required; restricted service ownership |
| `REDIS_URL`, `RABBITMQ_URL` | Required internal connections |
| JWT issuer/audience/signing configuration | Required; no built-in production secret |
| `ACCESS_TOKEN_TTL_SECONDS` | `900` |
| `REFRESH_TOKEN_TTL_SECONDS` | `604800` |
| `EVAL_TOKEN_TTL_SECONDS` | `7200` |
| `ENABLE_EVAL_HOOKS` | `false` normally, `true` for evaluation |
| `EVAL_WEBHOOK_SECRET` | `whsec_aiopen_r2_test` in evaluation only; never a Cashfree credential |
| `EVAL_WEBHOOK_TOLERANCE_SECONDS` | `300` |
| `CASHFREE_ENV` | Explicit `sandbox` or `production`; live demonstration requires `production` |
| Cashfree client ID/secret and API/webhook versions | Required when Cashfree integration is enabled; select supported versions and pin them |
| `PAYMENT_CURRENCY` | `INR`; version 1 rejects a different currency |
| `RIDER_OFFLINE_AFTER_SECONDS` | `60`; mandatory eligibility cutoff |
| `OFFER_TTL_SECONDS` | `30`; mandatory acceptance window |
| `DEFAULT_RIDER_CAPACITY` | `2`; evaluator request capacity takes precedence |
| `DISPATCH_RADII_KM` | `2,5,8` |
| `DISPATCH_NO_RIDER_RETRY_SECONDS` | `5` |
| `DISPATCH_RIDER_COOLDOWN_SECONDS` | `60`, per order/rider |
| `DISPATCH_ALERT_AFTER_SECONDS` | `120` |
| `OUTBOX_POLL_INTERVAL_MS` | `250` |
| `OFFER_EXPIRY_SWEEP_INTERVAL_MS` | `1000`; expiry truth remains the persisted deadline |
| `BATCH_MAX_ORDERS` | `2`; may be disabled, never exceed this limit in version 1 |
| `BATCH_MAX_EXTRA_ETA_SECONDS` | `300` |
| `ETA_SPEED_KMH`, `ETA_ROAD_FACTOR` | `20`, `1.3` |
| `PICKUP_ALLOWANCE_SECONDS`, `HANDOVER_ALLOWANCE_SECONDS` | `120`, `120` |
| `PREPARATION_ALLOWANCE_SECONDS` | `1200`, snapshotted per order |
| `DELIVERY_TARGET_SECONDS` | `2400`, snapshotted at creation |
| `WS_TICKET_TTL_SECONDS`, `WS_HEARTBEAT_SECONDS` | `60`, `15` |
| `ALLOWED_ORIGINS` | Explicit deployment allowlist |
| `ANTHROPIC_API_KEY`, `ANTHROPIC_MODEL` | Required for real Claude operation; never committed |
| `AI_DAILY_TOKEN_BUDGET`, `AI_TIMEOUT_SECONDS` | `100000`, `15`; configurable |
| Rate-limit settings | Defaults in Section 14.3; independently configurable by route class |

Missing payment/AI credentials put their feature readiness into a clearly reported unavailable state. They must not cause success responses backed by fabricated provider/model results. Core order/dispatch services may run independently for development; evaluation reporting must disclose any unavailable mandatory feature.

## 20. Implementation and handover sequence

1. **Foundation:** Maven modules, service configuration, migrations, consistent errors, authentication/roles, health endpoints, and OpenAPI.
2. **Orders:** Catalog, exact money representation, idempotency, legal state machine, ownership rules, and cancellation cutoff.
3. **Payments:** Cashfree sessions/webhooks, isolated evaluator adapter, payment projection, cancellation-to-refund outbox flow, and reconciliation.
4. **Dispatch:** Redis GEO/freshness, RabbitMQ/outbox worker, reservations, expiry/rejection/reassignment, and multi-instance race tests.
5. **Tracking and batching:** WebSocket tickets/snapshots, moving locations, ETA model, and two-order compatibility checks.
6. **Support:** Claude tool calls, deterministic evidence fields, fallback, delay classification, and customer-care tickets.
7. **Delivery:** Rate limiting, simulator/load and failure tests, CI, container deployment, public repository, README walkthrough, and evidence report.

Use `mvnw verify` (or `mvnw.cmd verify` on Windows) as the repository verification entry point once implemented. CI must run unit tests, real-datastore integration tests, and API contract checks; gated provider/live checks must be identified separately. The README must include evaluator actor creation, a signed webhook example, rider ping/offer flow, WebSocket connection instructions, simulator commands, and the three requested walkthrough explanations.

The handover includes the public API URL, `/docs`, public repository URL and creation-time evidence, deployment configuration instructions without secrets, test reports, measured benchmark results, and any external setup items still outstanding.
