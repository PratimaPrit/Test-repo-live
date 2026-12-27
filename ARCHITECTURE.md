# Architecture

This document explains how Tomato is built and why. Read it before you change the code. To run Tomato, start with the [README](README.md#local-setup). To see it, open the [live site](https://friday-rush.up.railway.app) or its [API reference](https://friday-rush.up.railway.app/docs).

- [The problem](#the-problem)
- [Bird's eye view](#birds-eye-view)
- [Code map](#code-map)
- [Data model](#data-model)
- [Rules that always hold](#rules-that-always-hold)
- [Life of an order](#life-of-an-order)
- [Dispatch](#dispatch)
- [Rider positions](#rider-positions)
- [Live tracking](#live-tracking)
- [Payments](#payments)
- [Support](#support)
- [Ideas used everywhere](#ideas-used-everywhere)
- [When something breaks](#when-something-breaks)
- [How fast it is](#how-fast-it-is)
- [Decisions](#decisions)
- [Known limits](#known-limits)
- [Rules for changing the code](#rules-for-changing-the-code)

## The problem

Finding the nearest rider is easy. The hard part is Friday evening, when hundreds of orders look for a rider in the same second. They all find the same few people nearby. Two orders want one rider, two riders want one order, and phones lose their connection halfway through.

One decision shapes everything else:

> **Redis suggests, PostgreSQL decides.** Redis knows who is near and may be a little wrong. PostgreSQL has the last word on who gets an order.

## Bird's eye view

```mermaid
flowchart LR
    C([Customer]) --> APP
    S([Restaurant]) --> APP
    D([Rider]) --> APP
    P([Payment provider]) --> APP
    APP[Tomato<br/>one Spring Boot program]
    APP <--> DB[(PostgreSQL<br/>what must be right)]
    APP <--> R[(Redis<br/>what is happening now)]
    APP <--> Q[[RabbitMQ<br/>what is waiting]]
    APP -.-> TT[TomTom<br/>traffic]
    APP -.-> AI[Claude or Gemini<br/>support]
```

| Part | What it holds | If it lost everything |
|---|---|---|
| PostgreSQL | Accounts, orders, offers, payments, messages to send | Real damage. Back this one up |
| Redis | Rider positions, rate limits, tracking tickets | Riders fill it again within seconds |
| RabbitMQ | Orders waiting for a rider, news for the tracking screens | Waiting orders are queued again after 5 seconds |

The dotted lines are helpers. Without TomTom, the ETA comes from our own formula. Without AI, support lists the plain facts.

On the [live site](https://friday-rush.up.railway.app), a small web server stands in front. It hands out the website and passes API calls on to the backend. Anyone can call the API there, with or without the website. Only the databases and RabbitMQ are closed to the outside. [Running Tomato](docs/running.md#railway) shows the setup.

## Code map

Tomato is one program made of modules. An arrow means "may use":

```mermaid
flowchart TD
    support --> fulfillment
    tracking --> fulfillment
    payment --> fulfillment
    identity --> fulfillment
    fulfillment --> location
    support --> location
    tracking --> location
    identity --> location
```

Everybody may use `common`, which is left out of the picture.

| Module | Its job | What others may use |
|---|---|---|
| `fulfillment` | Menus, orders, offers, dispatch, ETA | `OrdersApi` and the records next to it, `RefundDue` |
| `location` | Where riders are, and who is online | `RiderLocations` and the records next to it |
| `tracking` | The WebSocket | nothing |
| `payment` | The payment webhook and refunds | nothing |
| `identity` | Accounts, sign-in, test accounts | nothing |
| `support` | AI answers and tickets | nothing |
| `common` | Tokens, IDs, JSON, errors, rate limits, locks | everything |

Classes at the top of a module are for the others. `domain` holds its rules and tables, `web` its endpoints, and both are private. `ModularityTest` fails the build when somebody reaches past the border or against an arrow.

Sometimes news has to travel against an arrow. Fulfillment doesn't know that payments exist, but a cancelled order may need a refund. So it announces `RefundDue`, and `payment` reacts in the same transaction.

### Where is the code that…

| …does this | Look for |
|---|---|
| decides which status may follow which | `OrderStatus.canMoveTo` |
| decides who may change a status, and what happens then | `OrderService` |
| creates an order only once per key | `OrderPlacementService` |
| picks a rider, and handles accept and decline | `DispatchService` |
| takes orders from the queue, and closes old offers | `DispatchWorker` |
| fits several orders into one trip | `RoutePlanner` |
| locks orders | `OrderLock` |
| sends messages to RabbitMQ | `OutboxPublisher` |
| works out the ETA and why an order is late | `OrderQueryService`, `RemainingTrip`, `TrafficClient` |
| stores positions and finds riders nearby | `PositionStore` |
| pushes updates to the customer's screen | `TrackingSocketHandler` |
| checks a payment signature | `Signatures` |
| talks to the AI model, and checks what it chose | `SupportModelClient`, `SupportAnswerService` |
| checks tokens and rate limits | `RequestFilter` |
| turns errors into answers | `ErrorHandler` |

## Data model

Every module has its own schema in PostgreSQL. These are the tables an order touches:

```mermaid
erDiagram
    accounts ||--o{ refresh_sessions : "signs in with"
    accounts |o..o{ orders : places
    restaurants ||--o{ menu_items : sells
    restaurants ||--o{ orders : cooks
    riders |o--o{ orders : delivers
    orders ||--o{ offers : "is offered in"
    riders ||--o{ offers : gets
    offers ||--o| assignments : "becomes, if accepted"
    orders ||--o{ assignments : has
    riders ||--o{ assignments : has
    orders ||--o{ order_events : "is logged in"
    orders ||--o{ idempotent_requests : "was created by"
    orders ||..o| payments : "is paid by"
    payments ||--o| refunds : "is paid back by"
    orders ||..o{ tickets : "is asked about in"

    orders {
        uuid id PK
        uuid restaurant_id FK
        uuid rider_id FK
        text status
        text payment_status
        bigint total_paise
        jsonb cart
        bigint version
    }
    riders {
        uuid id PK
        int capacity
        int reserved
        int assigned
    }
    offers {
        uuid id PK
        text status
        timestamptz expires_at
    }
    assignments {
        uuid id PK
        text status
    }
```

A dotted line crosses from one module to another. The database doesn't check those links, because a module only knows its own tables.

| Choice | Why |
|---|---|
| Money is a whole number of paise | No rounding mistakes |
| `riders` counts reserved and assigned orders | One check in the table keeps a rider within capacity |
| `orders.version` goes up with every change | Tracking can tell old news from new |
| The cart is saved inside the order | A later price change doesn't touch old orders |

Three tables stand alone: `outbox` holds messages to send, `provider_events` the payment events already seen, and `tool_audit` what the AI looked up. `ticket_audit` keeps the history of each ticket. Rider positions aren't here at all, because they live in Redis.

## Rules that always hold

If a change breaks one of these, the change is wrong.

1. **An order never has two riders.** The unique index `assignments_one_active_per_order` refuses the second one, and `offers_one_pending_per_order` allows only one open offer.
2. **A rider never has more than they can carry.** Open offers count too. The check `riders_within_capacity` is part of the table.
3. **A web request never looks for a rider.** It only leaves a message. The dispatch worker does the looking.
4. **A restaurant can't accept an order that isn't paid.**
5. **A message is never lost.** It's saved together with the change it's about, and stays saved until RabbitMQ confirms it.
6. **Rider positions never reach PostgreSQL.**
7. **The AI never writes a sentence.** It only chooses from sentences the program wrote.

## Life of an order

```mermaid
sequenceDiagram
    actor C as Customer
    actor S as Restaurant
    participant T as Tomato
    participant Q as RabbitMQ
    participant W as Dispatch worker
    actor R as Rider
    C->>T: Order
    Note over T: PLACED
    C->>T: Pay, through the provider
    S->>T: Accept
    Note over T: ACCEPTED
    S->>T: Food is ready
    Note over T: READY
    T->>Q: This order needs a rider
    Q->>W: Next order
    W->>R: Offer, for 30 seconds
    R->>T: Accept
    T-->>C: Your rider is on the way
    R->>T: Picked up
    Note over T: PICKED_UP
    R->>T: Delivered
    Note over T: DELIVERED
```

Marking the food ready saves the new status and the message "needs a rider" in one transaction, and then answers. Nobody waits on an open connection while we look for a rider.

## Dispatch

```mermaid
flowchart TD
    A[An order is ready] --> B[Ask Redis who is near<br/>2 km, then 5, then 8]
    B --> C[Drop riders who are full<br/>or passed on this order]
    C --> D{Next rider?}
    D -- nobody left --> E[Try again after 5 seconds] --> B
    D -- yes --> F{Still free under lock,<br/>and it fits the trip?}
    F -- no --> D
    F -- yes --> G[Reserve a place<br/>and make the offer]
    G --> H{Accepted within<br/>30 seconds?}
    H -- yes --> I[The rider has the order]
    H -- no --> B
```

The nearest rider is asked first. When more orders wait than riders are free, riders who already carry something move down the list, so the work spreads out.

### Why two riders never get the same order

Before an offer is made or accepted, `OrderLock.lockedWithTrip` locks the restaurant and then the order. If two workers pick up the same order, the second one waits, finds the offer that already exists, and stops.

If that code were ever wrong, the two unique indexes would still refuse a second offer or a second rider.

### Why a rider never gets too much

An offer reserves a place before the rider has seen it. The worker locks the rider's row, checks that there's room, and adds one, all in the same transaction. The table refuses anything above the limit.

If another worker is busy with the same rider, ours doesn't wait. It skips to the next one.

### What happens when a rider accepts too late

The offer carries its end time. When the rider accepts, and all locks are held, we ask the database whether that time has passed. The rider's phone has no say in it.

```mermaid
sequenceDiagram
    actor A as Rider A
    participant T as Tomato
    actor B as Rider B
    T->>A: Offer, for 30 seconds
    A->>T: Accept, after 31 seconds
    T-->>A: 409 OFFER_EXPIRED
    Note over T: once a second: close old offers,<br/>free the place, queue the order again
    T->>B: Offer, for 30 seconds
    B->>T: Accept
    T-->>B: It's yours
```

It doesn't matter whether the late accept or the cleanup job comes first. Rider A isn't asked about this order again for a minute.

### Two orders, one trip

A rider can take several orders if they come from the same restaurant and nothing has been picked up yet. `RoutePlanner` tries the new order at every place in the trip and keeps the best one. If a customer would wait more than five minutes longer than with a rider of their own, the order goes to somebody else.

## Rider positions

Every rider sends a position every five seconds. One position is worth almost nothing, because the next one is already on its way.

Each ping runs one small script inside Redis. In a single step it saves the position and time, puts the rider on a map (Redis GEO), and refuses pings that arrive out of order.

A rider who has been silent for 60 seconds is offline. Every search checks that itself, so nothing depends on the cleanup job.

### How location writes scale

10,000 riders send 2,000 pings a second. Each ping is three calls to Redis: the rate limit, the script, and the news for the tracking screens. PostgreSQL never notices.

All riders share one map today, so one Redis server carries all of them. For many cities, the next step is one map per city, because riders in Pune don't matter to Bengaluru. After that, each ping should go only to the copies of the program where somebody follows that rider.

## Live tracking

```mermaid
flowchart LR
    P[Rider sends a position] --> R[(Redis)]
    O[Order changes] --> Q[[RabbitMQ]]
    R --> M{Is somebody here<br/>watching this?}
    Q --> M
    M -- yes --> F[Read the order fresh,<br/>work out the ETA] --> W([Customer's screen])
    M -- no --> X[Forget it]
```

The news only says that something changed. Up to four times a second, the program reads the changed orders fresh and sends them out. So a burst of pings becomes one update, and a customer who was in a tunnel simply gets the current state.

### The ETA

The ETA adds up everything that still has to happen, so there is one from the moment you order:

| Step | Time |
|---|---|
| The restaurant accepts | 2 minutes |
| Cooking | 15 minutes, counting down, never less than 2 |
| A rider is found and collects the food | 4 minutes |
| The drive | TomTom, or distance × 1.3 at 20 km/h |
| Each stop | 2 minutes |

Once a rider accepts, the first three lines disappear. The drive then starts where the rider is and includes every stop before yours. If the rider goes silent, we use the last place we know.

TomTom doesn't allow storing its answers, so we ask again for every update. When it doesn't answer, we use our formula and leave it alone for 30 seconds. Dispatch never asks TomTom. It compares many riders for every order, and distance is good enough for that.

## Payments

```mermaid
flowchart LR
    W[Webhook] --> S{Signature right,<br/>at most 5 minutes old?}
    S -- no --> N[401]
    S -- yes --> A{Amount right?}
    A -- no --> M[422]
    A -- yes --> E{Event seen<br/>before?}
    E -- yes --> D[409, nothing changes]
    E -- no --> P[Save event, payment<br/>and paid order together] --> OK[200]
```

The last box is one transaction, so a crash never leaves an order half paid. If somebody cancels and pays in the same second, there is exactly one refund, whichever comes first.

A refund is saved together with the cancellation, and a background job pays it. One that fails is tried again in the next round and doesn't hold up the others.

## Support

```mermaid
flowchart LR
    Q([Why is it late?]) --> M[Model asks for facts]
    M --> T[Order, tracking, delays]
    T --> P[The program writes<br/>true sentences]
    P --> M2[Model picks the ones<br/>that answer]
    M2 --> A([Your order is later than promised.<br/>The restaurant took longer to cook.])
```

The model may only read the order the customer asked about. It answers with the names of sentences, not with text, and anything that isn't on the list is refused. For questions about something else, there's a sentence that says what support can help with.

When the model is down, too slow, or breaks these rules, the customer gets every sentence about the order. All of them are true.

## Ideas used everywhere

### Locks

There are two, and they are always taken in this order:

1. **The restaurant**, for everything that changes a rider's trip: offer, accept, decline, expire, pick up, deliver. A trip holds several orders of one restaurant, so they have to change together.
2. **The order's row**, for every change to an order.

Paying, accepting, cooking and cancelling don't touch a trip, so they only lock the order. That keeps them out of dispatch's way.

### The outbox

A message for RabbitMQ is first saved in the `outbox` table, in the same transaction as the change it's about. `OutboxPublisher` sends what's waiting in batches and marks only what RabbitMQ has confirmed.

After a crash, a message may be sent twice. That does no harm: the second worker finds the offer already made and stops.

### Background jobs

| Job | How often |
|---|---|
| Send saved messages | 0.1 seconds after the last round |
| Refresh the tracking screens | 0.25 seconds |
| Close offers whose time is up | 1 second |
| Queue waiting orders again | 1 second, for orders that waited 5 |
| Pay refunds | 5 seconds |
| Check that tracking screens are still there | 15 seconds |
| Take silent riders off the map | 30 seconds |

Every copy of the program runs all of them. That's safe because each job checks the database again under a lock before it changes anything.

### IDs

`rider_01h455vb4pex5vsknk084sn02q` shows at a glance what it belongs to. The format is [TypeID](https://github.com/jetify-com/typeid), the open version of what Stripe does.

The prefix exists only in the API. PostgreSQL keeps plain `uuid` columns, filled with version 7 UUIDs. Those start with the time, so new rows land next to each other in the index. In the code, every kind has its own type in `common.id`, so passing a `RiderId` where an `OrderId` belongs doesn't compile.

### Requests, answers and errors

Every request and answer is a record. The rules for a field stand next to it, and the API docs are made from the same record. `Json` reads strictly: a number where text belongs is an error, not a guess.

`ErrorHandler` knows three kinds of trouble: the caller's mistake (4xx), a store we can't reach (503, try again), and our own bug (500). A bug is logged with its full stack trace, and the caller only gets a `request_id`.

## When something breaks

We stopped each part while the system was running:

| What stops | What still works | What happens afterwards |
|---|---|---|
| RabbitMQ | Ordering, paying, cooking | No new offers. The messages wait in PostgreSQL, and offers go out a few seconds after RabbitMQ is healthy again |
| Redis | Almost nothing | Calls answer 503, because rate limits and positions live there. It continues by itself |
| PostgreSQL | Rider pings | Everything else answers 503. A payment webhook that is sent again goes through |

And these are covered by design and tests:

| What stops | What happens |
|---|---|
| TomTom | The ETA comes from our formula |
| The AI model | Support lists the facts, and `degraded_reason` says why |
| Tomato itself | Nothing that was answered is lost. Tracking screens reconnect and get the current state |
| A rider's phone | After 60 seconds the rider gets no new offers |

## How fast it is

Measured on a laptop, with everything in Docker on the same machine, unless the row says otherwise.

| What we did | Result |
|---|---|
| One order becomes ready, riders are free | Offer after 0.1 to 0.2 seconds |
| The load test: 100 riders, 300 orders ready within 15 seconds | Typical order: offer after 2 to 6 seconds. All 300 delivered after 43 to 90 seconds |
| The same load test against the live site in Singapore, sent from India | All 300 delivered after 101 seconds, no errors |
| Orders with two riders, in every run | 0 |

`scripts/simulator.py` repeats the load test.

## Decisions

Every choice costs something. These are ours.

| We chose | Because | It costs us |
|---|---|---|
| One program with modules | One thing to run, and a payment and its order are saved together | All modules grow together |
| PostgreSQL decides, not Redis | Locks, indexes and checks in one place that can't be skipped | More work for the database |
| Reserving a place with the offer | A rider can never accept too much | A place stays blocked for up to 30 seconds |
| One lock per restaurant for trips | Simple, and easy to get right | Trips of one very busy restaurant change one after another |
| One restaurant per trip | Food stays warm, ETAs stay honest | A rider with room doesn't stop next door |
| An accepted order stays with its rider | Nobody loses an order in a tunnel | A rider who breaks down before pickup keeps the order |
| WebSocket instead of SSE | The server can notice when a phone is gone | Clients need a ticket first |
| The AI only chooses sentences | It can't invent a status | Questions we have no sentence for get a poor answer |

## Known limits

- **Old rows are never deleted.** Sent messages, idempotency keys and expired sessions pile up. At 50,000 orders a day, the outbox alone grows by several hundred thousand rows.
- **No metrics.** There's a health check and a log, but no graph of the queue length or the time until an offer.
- **`GET /api/admin/delays` asks the database several times per order.** That's fine for hundreds of late orders, not for thousands.
- **The website is a demo.** It uses the test hooks and signs its own payments.

## Rules for changing the code

- **Lock first, load later.** If you load an order before you lock it, Hibernate hands you the old copy. `OrderRepository.restaurantOf` shows how to look something up without loading the order.
- **Does it touch a rider's trip?** Then use `OrderLock.lockedWithTrip`. For everything else, `OrderLock.locked` is enough. Never ask for the restaurant's lock while you hold an order.
- **Check the role before the fields.** Call `Checks.valid` after the role check, so that strangers get a 403 and not a list of our fields.
- **Leave `open-in-view` off.** With it on, a row read early in a request could stand in for the one under the lock.
- **Change tables only through `db/migration`.** The program refuses to start if its classes and the tables don't match. Default values live in the constructors, not in SQL.
- **Changed dispatch?** Run `DispatchRaceIT` and the simulator. If a sentence on this page is no longer true, fix it in the same commit.
