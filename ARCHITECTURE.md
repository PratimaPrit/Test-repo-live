# How Tomato works

Finding the nearest rider is the easy part, because Redis does it in one call. The hard part is Friday at eight, when 300 orders ask that question in the same second. Two of them will pick the same rider, two riders will want the same order, and someone's phone will lose its connection halfway through paying.

Almost everything on this page follows from one decision.

**Redis suggests, PostgreSQL decides.** Redis knows who is near, and it's allowed to be a little wrong. PostgreSQL has the last word on who gets an order, and it isn't.

To run it yourself, start with the [README](README.md#run-it).

## The big picture

```mermaid
flowchart LR
    C([Customer]) --> APP
    S([Restaurant]) --> APP
    D([Rider]) --> APP
    APP[Tomato<br/>one program]
    APP <--> DB[(PostgreSQL<br/>what must be right)]
    APP <--> R[(Redis<br/>what is happening now)]
    APP <--> Q[[RabbitMQ<br/>what is waiting]]
    APP -.-> TT[TomTom<br/>traffic]
    APP -.-> AI[Gemini or Claude<br/>support]
```

The three stores have very different jobs. Accounts, orders, offers and payments live in PostgreSQL, because losing one of those costs somebody money. Redis holds the things that go stale by themselves, like rider positions, rate limits and tracking tickets, and riders fill it again within seconds. RabbitMQ holds the orders that wait for a rider.

The dotted lines are helpers, and orders go out with or without them. Without AI, support answers with plain facts. Without TomTom, the ETA comes from a formula of our own.

### Why one program

A payment and its order are saved in one step, there's one thing to start, and there's one log to read. Inside, the program is split into modules with clear borders:

```mermaid
flowchart TD
    support --> fulfillment
    tracking --> fulfillment
    payment --> fulfillment
    identity --> fulfillment
    identity --> location
    tracking --> location
    fulfillment --> location
```

Each box is a package with its own tables. A module may use the classes at the top of another module, but never what's inside its `domain` or `web` folder, and only in the direction of the arrows.

That isn't a promise, it's a test. `ModularityTest` checks every import on every build.

Sometimes news has to travel against an arrow. Fulfillment has no idea that payments exist, yet a cancelled order may need a refund, so it announces `RefundDue` and payment picks that up in the same transaction.

## One order, start to finish

```mermaid
sequenceDiagram
    actor C as Customer
    actor S as Restaurant
    participant T as Tomato
    participant Q as RabbitMQ
    participant W as Dispatch worker
    actor R as Rider
    C->>T: Order dinner
    Note over T: PLACED
    C->>T: Pay
    S->>T: We'll cook it
    Note over T: ACCEPTED
    S->>T: Food is ready
    Note over T: READY
    T->>Q: This order needs a rider
    Q->>W: Here you go
    W->>R: Yours, if you say yes in 30 seconds
    R->>T: Yes
    T-->>C: Your rider is on the way
    R->>T: Picked up
    Note over T: PICKED_UP
    R->>T: Delivered
    Note over T: DELIVERED
```

When the restaurant marks the food ready, that call saves the new status, saves a note next to it that says "needs a rider", and answers. Nobody holds a connection open while we look for someone on a scooter.

The dispatch worker picks up the note and does the looking. It lives in the same program, but only the queue wakes it, never a web request.

Which status may follow which is written down in exactly one place, `OrderStatus.canMoveTo`. Who may ask for the move, and what happens because of it, is up to `OrderService`.

## Finding a rider

```mermaid
flowchart TD
    A[An order is ready] --> B[Ask Redis who is near<br/>2 km, then 5, then 8]
    B --> C{Next rider<br/>on the list?}
    C -- nobody left --> D[Wait 5 seconds] --> B
    C -- yes --> E{Online, has room,<br/>and it fits the route?}
    E -- no --> C
    E -- yes --> F[Reserve a place<br/>and make the offer]
    F --> G{Yes within<br/>30 seconds?}
    G -- yes --> H[The rider has the order]
    G -- no --> B
```

Nearest first, with one exception for the busy hours. When more orders are waiting than there are riders with room, riders who already carry something move down the list, so that the work spreads out instead of piling up on whoever happens to live near a popular kitchen. Prices never change.

### Why two riders never get the same order

Before anything about an order may change, `OrderLock.locked` takes a lock on its restaurant and then on the order itself. If two workers grab the same order, one of them has to wait, and by the time it gets its turn it finds the offer that already exists and walks away.

The database checks it a second time.

Two unique indexes in the database allow one open offer per order (`offers_one_pending_per_order`) and one active rider per order (`assignments_one_active_per_order`). Whatever the code does, PostgreSQL refuses a second rider.

### Why a rider never gets too much

An offer takes up a place in the rider's bag before the rider has even seen it. The worker locks that rider's row, checks that offers plus orders are below the limit, and counts one up, all in a single transaction.

If another worker is busy with the same rider, ours doesn't queue up behind it. It skips to the next one, which matters a lot when 300 orders are all looking at the same handful of people.

The table has the same limit built in, so it holds no matter which code writes to it.

### When a rider says yes too late

Who decides that it's too late? Not the rider's phone, and not the job that cleans up old offers. The offer carries its end time, and at the very last moment, with every lock held, we ask the database whether that time has passed.

```mermaid
sequenceDiagram
    actor A as Rider A
    participant T as Tomato
    actor B as Rider B
    T->>A: Offer, 30 seconds
    Note over A: stuck at a red light
    A->>T: Yes! (31 seconds)
    T-->>A: 409, too late
    Note over T: once a second: close old offers,<br/>free the place, queue the order again
    T->>B: Offer, 30 seconds
    B->>T: Yes
    T-->>B: It's yours
```

The late "yes" gets refused and nothing more. Closing the offer, freeing rider A's place and finding rider B is the work of a job that runs every second, and it doesn't matter which of the two comes first.

Rider A isn't asked about this order again for a minute.

### Two dinners, one trip

A rider can take several orders along, as long as they're from the same restaurant and nothing has been picked up yet. `RoutePlanner` tries the new order at every place in the route and keeps the best one. If any customer would end up waiting more than five minutes longer than with a rider of their own, the order goes to somebody else.

## Where the riders are

Every rider sends a position every five seconds. A single position is worth almost nothing, because the next one is already on its way, so we never write them to PostgreSQL.

Each ping runs one small script in Redis. In one step it saves the position and the time, puts the rider on a map (Redis GEO), and throws away pings that arrive out of order.

A rider who's been quiet for 60 seconds counts as offline. Every search checks that itself, so nobody depends on the cleanup job.

How far does that go? 100 riders make 20 pings a second, and 10,000 riders make 2,000. Each ping costs three calls to Redis: one for the rate limit, one for the script, and one for the message that tells the tracking screens. With 100 riders under load, half of the pings were answered within 2 milliseconds. That's as far as we've measured.

For a whole country we'd change two things. Today all riders share one map, which lives on one Redis server, and a search reads every rider inside the radius. One map per city would spread that out, since the riders of Pune don't matter to Bengaluru anyway. We'd also send each ping only to the copies of the program where somebody is following that rider.

## Watching it arrive

```mermaid
flowchart LR
    P[Rider sends a position] --> R[(Redis)]
    O[Order changes] --> Q[[RabbitMQ]]
    R --> M{Is somebody here<br/>watching this?}
    Q --> M
    M -- yes --> F[Read the order fresh,<br/>work out the ETA] --> W([Customer's screen])
    M -- no --> X[Forget it]
```

A message never carries the news itself. It only says that something about this order changed, and up to four times a second the program reads the changed orders fresh and sends them out. A burst of pings becomes one update, and a customer who was in a tunnel simply gets the current state, because there's nothing to catch up on.

### The ETA

The ETA adds up everything that still has to happen, which is why there is one the moment you order:

| Step | Time |
|---|---|
| The restaurant accepts | 2 minutes |
| Cooking | 15 minutes, counting down, never less than 2 |
| A rider is found and collects the food | 4 minutes |
| The drive | TomTom, or distance × 1.3 at 20 km/h |
| Each stop | 2 minutes |

Once a rider has said yes, the first three lines disappear and the drive starts wherever the rider is, including every stop before yours. If the rider goes silent, we count from the last place we know.

TomTom's terms don't allow keeping an answer, so we ask again for every update and store nothing. Our free plan allows five calls a second. When we go over that, only that one update uses our own formula, and the next one asks TomTom again. If TomTom doesn't answer at all, we give it a 30-second break.

Reading an order may wait for TomTom, but never longer than two seconds. Dispatch doesn't ask it at all, because it compares many riders for every order, and for that the plain distance is good enough.

## Money

```mermaid
flowchart LR
    W[Webhook] --> S{Signature right,<br/>not older than 5 minutes?}
    S -- no --> N[401]
    S -- yes --> A{Amount right?}
    A -- no --> M[422]
    A -- yes --> E{Seen this event<br/>before?}
    E -- yes --> D[409, nothing changes]
    E -- no --> P[Save event, payment<br/>and paid order together] --> OK[200]
```

The last box is a single transaction. Either all three are saved or none of them is, so a crash in the middle leaves nothing half-paid, and once we've answered 200 the restaurant can accept straight away.

Customers do cancel and pay in the same second. Whichever arrives first, there's exactly one refund.

## Support that can't make things up

An AI that tells a hungry customer "it's been delivered" when it hasn't is worse than no AI at all. So ours isn't allowed to write anything.

```mermaid
flowchart LR
    Q([Why is it late?]) --> M[AI model]
    M -- which facts? --> T[Order, tracking, delays]
    T --> P[The program writes<br/>true sentences]
    P --> M2[AI model picks<br/>the ones that answer]
    M2 --> A([Your order is later than promised.<br/>The restaurant took longer to cook.])
```

The model gets three tools that read the order. The program turns what they return into plain sentences, and the model picks from that list. It can pick badly, but it can't lie.

When the model is down, too slow, or picks something that isn't on the list, the customer gets all the sentences. Every one of them is true.

## Notes that don't get lost

Once an order is ready, a rider must be found for it, even if the program restarts at that very moment.

That's why the note goes into PostgreSQL first (the `outbox` table), in the same transaction as the change it's about. A job sends it on and waits until RabbitMQ confirms it. After a restart the same note may go out twice, and that does no harm, because the second worker finds the offer already made and stops.

## Rules for changing the code

Keep these four in mind.

- **Lock first, load later.** If you load an order before you lock it, Hibernate hands you the old copy. `OrderRepository.restaurantOf` shows how to look something up without loading the order.
- **The restaurant comes first.** `OrderLock.locked` always takes the restaurant and then the order, which keeps two transactions from waiting for each other. Payment calls `OrdersApi.hold` before it touches a payment or refund.
- **Leave `open-in-view` off.** With it on, a row read early in a request could stand in for the one under the lock.
- **Tables change only through `db/migration`.** The program refuses to start if its classes and the tables don't match. Default values live in the constructors, not in SQL.

## The choices we made

Every design trades one thing for another. These are our trades.

| We chose | Because | In return |
|---|---|---|
| One lock per restaurant | It's simple, and no order gets two riders | Orders of the same restaurant are handled one after another |
| One restaurant per trip | The food stays warm and the ETA stays honest | A rider with room doesn't stop at the place next door |
| An accepted order stays with its rider | Nobody takes a job away from a rider in a tunnel | An administrator decides when to hand it to someone else |
| TomTom's free plan | Live traffic without a bill | On a busy evening, some ETAs come from our formula |
| One program | One thing to run and understand | All modules grow together |

As for speed: when 300 orders became ready in the very same second, a typical one had its rider after about 11 seconds, and all 300 were delivered in time. For a bigger city we'd send several notes to RabbitMQ at once instead of one by one.
