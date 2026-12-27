# Tomato Live

It's eight o'clock on a Friday evening. 300 orders are ready, 100 riders are out on the road, and every order has to reach exactly one of them within seconds. This is the backend for that evening.

It takes the order and the payment, finds the nearest free rider, and lets the customer watch the delivery come closer. We ran those numbers through it: every order was delivered, and none was ever given to two riders.

It's one Java 21 / Spring Boot program with PostgreSQL, Redis and RabbitMQ next to it. How it works, and why we built it this way, is in [ARCHITECTURE.md](ARCHITECTURE.md).

## Run it

The easy way is Docker with Compose v2, because it brings everything along. If you'd rather not use it, [that works too](#without-docker).

```bash
git clone https://github.com/PratimaPrit/Test-repo-live.git && cd Test-repo-live
awk -F= '/=change-me$/{c="openssl rand -hex 24"; c|getline s; close(c); $0=$1"="s} 1' .env.example > .env
docker compose up --build -d
```

The `awk` line copies `.env.example` to `.env` and fills in random secrets. On Windows, run `.\scripts\bootstrap.ps1` instead.

Wait until http://localhost:8080/health says `UP`.

### Without Docker

You need Java 21, PostgreSQL, Redis and RabbitMQ on your own machine. On Ubuntu or Debian:

```bash
sudo apt install openjdk-21-jdk postgresql redis-server rabbitmq-server
```

On a Mac with Homebrew:

```bash
brew install openjdk@21 postgresql@17 redis rabbitmq
brew services start postgresql@17 && brew services start redis && brew services start rabbitmq
export JAVA_HOME="$(brew --prefix openjdk@21)/libexec/openjdk.jdk/Contents/Home" PATH="$(brew --prefix postgresql@17)/bin:$PATH"
```

Then clone the repository, make the `.env` with the same `awk` line as above, and load it into your terminal:

```bash
set -a; . ./.env; set +a
```

PostgreSQL and RabbitMQ each need a user for Tomato. You do this once:

```bash
sudo -u postgres psql -c "create role tomato login password '$POSTGRES_PASSWORD'" -c "create database tomato owner tomato"
sudo rabbitmqctl add_user tomato "$RABBITMQ_PASSWORD"
sudo rabbitmqctl set_permissions tomato ".*" ".*" ".*"
```

(On a Mac, leave out `sudo` and write `psql postgres` instead of `sudo -u postgres psql`.) Now start it:

```bash
DATABASE_PASSWORD=$POSTGRES_PASSWORD ./mvnw -DskipTests spring-boot:run
```

The tables appear by themselves on the first start. Next time you only need the `set -a` line and this one.

### Look around

There are two ways in.

**Click through it.** The website has a screen for everyone: customers order and follow their food on a map, the restaurant works through its orders and edits the menu, and the rider takes deliveries. Open http://localhost:5173 after:

```bash
cd frontend && npm install && npm run build && npm run preview -- --port 5173
```

Order something, then switch to "Restaurant" and "Rider" at the top to move it along. A red number shows where somebody is waiting. While the site is open, the rider rides by itself.

**Or call it.** http://localhost:8080/docs lists every endpoint with its request body.

You don't need to sign anyone up to try things. While `ENABLE_EVAL_HOOKS=true`, `POST /api/eval/actors` hands you riders, restaurants and customers, each with a token:

```json
{"riders": 1, "restaurants": 1, "customers": 1, "near": {"lat": 12.9716, "lng": 77.5946}, "rider_capacity": 2}
```

There's an administrator too. The email and password are `BOOTSTRAP_ADMIN_EMAIL` and `BOOTSTRAP_ADMIN_PASSWORD` in your `.env`.

## How an order moves

```mermaid
stateDiagram-v2
    [*] --> PLACED: customer orders
    PLACED --> ACCEPTED: restaurant, once it's paid
    ACCEPTED --> READY: restaurant
    READY --> PICKED_UP: the assigned rider
    PICKED_UP --> DELIVERED: the assigned rider
    PLACED --> CANCELLED
    ACCEPTED --> CANCELLED
```

Those are the only moves. Anything else gets a 409, and so does asking for the status the order already has.

A customer can cancel until the food is ready. A restaurant can only say no before it accepts. If the order was already paid, the refund starts by itself.

## Using the API

Send your access token as `Authorization: Bearer <token>`. It lasts 15 minutes. Customers register themselves, and an administrator adds restaurants and riders with `POST /api/admin/actors`.

Placing an order needs an `Idempotency-Key` header. If your phone loses the connection and sends the order again with the same key, you get the same order back, not a second dinner. The same key with a different body gets a 409.

Every error has the same shape, and `details.field` names the field it's about:

```json
{"error": {"code": "INVALID_INPUT", "message": "Idempotency-Key header is required.", "details": {"field": "Idempotency-Key"}, "request_id": "3edf644f-6b04-4e72-8740-d9c5106a97e1"}}
```

An account can make 6,000 calls a minute, which is plenty for a person and enough for a load test. Signing in is limited to 30 tries a minute per address, and support to 10 questions. After that you get a 429 with a `Retry-After` header.

### Paying for an order

`POST /api/payments/webhook` plays the payment provider while the test hooks are on. Sign the exact bytes you send:

```python
t = str(int(time.time()))
signature = hmac.new(secret, t.encode() + b"." + body, hashlib.sha256).hexdigest()
headers = {"X-Signature": f"t={t},v1={signature}"}
```

| Answer | What it means |
|---:|---|
| 200 | Paid. The restaurant can accept the order now |
| 401 | The signature is wrong, or `t` is more than 300 seconds off |
| 409 | We've seen this event before. Nothing changed |
| 422 | `amount` isn't what the order costs |
| 503 | The database is unreachable. Send it again |

### Asking support

`POST /api/support/ask` with `{"question": "Where is my order?"}` answers from the customer's newest order. Add an `order_id` to ask about another one. Administrators get every late or stuck order, with the reasons, from `GET /api/admin/delays`.

## Watching a delivery

Tracking runs over a WebSocket, not SSE. A browser can't send a token when it opens one, so you trade the token for a ticket first.

1. Send `{"order_id": "<id>"}` to `POST /api/tracking/tickets`. The ticket works once, for 60 seconds.
2. Open `ws://localhost:8080/ws/tracking?ticket=<ticket>`.
3. Send `{"type": "subscribe", "order_id": "<id>"}`.
4. Read the events as they come:

| `type` | When it comes |
|---|---|
| `snapshot` | First, with the whole order |
| `status` | The status or the rider changed |
| `rider_location` | The rider moved |
| `eta` | After each of these, with `eta_seconds` and `eta_method` |
| `heartbeat` | Every 15 seconds. Answer `{"type": "pong"}`, or we hang up after 45 |
| `error` | The order couldn't be read just now. The next event catches up |

The connection closes when your access token runs out. Get a new ticket and carry on; the first `snapshot` brings you up to date.

### Where the ETA comes from

There's an ETA from the second you order, and `eta_method` tells you who worked it out.

`LIVE_TRAFFIC` means the driving time comes from TomTom, with the traffic as it is right now. (Show "©TomTom" next to it, their terms ask for that.)

`DISTANCE_ESTIMATE` is our own formula. We're on TomTom's free plan, which stops at 5 calls a second and 20,000 a month. So when TomTom says no, takes too long or has no key, the formula steps in and the customer still gets an ETA:

```
ETA = steps still to come + straight-line distance × 1.3 at 20 km/h + 2 minutes per stop
```

The steps still to come are 2 minutes for the restaurant to accept, 15 to cook and 4 to find a rider. Our formula knows nothing about traffic, so the ETA can jump by a few minutes when it takes over.

## Settings

They all live in `.env`, and [`.env.example`](.env.example) explains each one. After a change, run `docker compose up -d` again. Everything works without a single key, but these make it better:

- **Smarter support answers.** Set `GEMINI_API_KEY`, or `AI_PROVIDER=claude` with `ANTHROPIC_API_KEY` and `ANTHROPIC_MODEL`. Without one, support shows all the facts instead of the ones that fit the question, and says `ai_used: false`.
- **Live traffic.** Set `TOMTOM_API_KEY`, free at [developer.tomtom.com](https://developer.tomtom.com). Every update of a watched order costs a call, and `TOMTOM_DAILY_CALLS` keeps one busy day from eating the month.

Choose your passwords before the first start, because PostgreSQL and RabbitMQ keep the ones they started with.

## Going live

Do these before the first real start:

- Connect a real payment provider, then set `ENABLE_EVAL_HOOKS=false`. That switches off the test accounts and the test payment.
- Give every secret its own random value.
- Put a proxy with TLS in front, and set `TRUSTED_PROXY_ADDRESSES` to its address. It has to pass on the caller's address as `X-Real-IP`, or everybody shares one sign-in limit.
- Set `ALLOWED_ORIGINS` to your own address.

To update, run `docker compose up --build -d`. Need more room? Run several copies behind a load balancer, all using the same PostgreSQL, Redis and RabbitMQ. Docker keeps every part running and restarts it by itself.

Some quick answers for whoever looks after it:

| You see | Look here |
|---|---|
| Calls answer 503 | `docker compose ps` shows what isn't running |
| Orders stay `READY` and nobody gets an offer | Is RabbitMQ up? Has a free rider within 8 km sent a position in the last minute? |
| A rider went silent with an order | Before pickup, an administrator can take it back with `POST /api/admin/orders/{id}/reassign` |
| A customer complains about one call | Search the logs for its `request_id` |

## Finding your way around

Each package in `src/main/java/com/tomato` is a module with one job:

| Module | What it does | What others may use |
|---|---|---|
| `identity` | Accounts and sign-in | nothing |
| `fulfillment` | Menus, orders, offers and dispatch | `OrdersApi`, `RefundDue` |
| `payment` | The payment webhook and refunds | nothing |
| `location` | Where the riders are | `RiderLocations` |
| `tracking` | The WebSocket | nothing |
| `support` | Questions and tickets | nothing |
| `common` | Tokens, errors, rate limits, messaging | everything |

Inside, they all look alike:

```
fulfillment/
  package-info.java    which modules it may use
  OrdersApi.java       what other modules may use
  domain/              entities, repositories and rules
  web/                 controllers and API schemas
```

The tables are in `src/main/resources/db/migration`, one folder per module.

## Tests

You need Java 21, Docker, Node 22.18 or newer, and Python 3. The last two commands talk to the running system.

```bash
./mvnw verify                                                           # unit tests, and dispatch races against PostgreSQL
python3 -m unittest discover -s scripts -p 'test_*.py'                  # the simulator's own tests
node scripts/live-smoke.mjs                                             # one order from start to finish
python3 scripts/simulator.py --orders 300 --riders 100 --duration 120   # the Friday evening
```

The simulator's riders ride to the restaurant and then to each customer, faster than any real scooter so that it fits into two minutes. It fails if an order ever has two riders.

Leave a minute between two smoke tests, because each one uses up the sign-in limit on purpose. If the build complains about formatting, `./mvnw spotless:apply` fixes it.

## Where it stands

Everything marked "Done" was run and checked on a laptop, with Docker.

| | Feature | Status |
|---|---|---|
| M1 | Sign-in, four roles, validation, one error format | Done |
| M2 | Order state machine, idempotent order creation | Done |
| M3 | Rider positions in Redis GEO, offline after 60 seconds | Done |
| M4 | Dispatch with 30-second offers, safe with several workers | Done |
| M5 | Live tracking with a changing ETA | Done |
| M6 | Signed mock payment webhook | Done |
| M7 | AI support and delay reasons | Done; needs a Gemini or Claude key for model answers |
| G1, G2 | Dispatch race tests, load simulator | Done |
| Bonus | Two orders on one route, surge-aware assignment, rate limits | Done |

## AI usage log

| Step | How we used AI |
|---|---|
| Architecture | We came with our own initial approach and discussed the whole architecture with AI from there |
| Code, tests and docs | Written with Claude Opus 5.6 as the model and Oh My OpenCode for orchestration. |
| Checking | Builds, automated tests and live runs of the whole system |
| Inside the app | Gemini (default) or Claude chooses which order facts answer a support question. |
