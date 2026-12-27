# Tomato Live

Food delivery backend that gives every ready order to exactly one nearby rider and shows it live on a map.

[![CI](https://github.com/PratimaPrit/Test-repo-live/actions/workflows/ci.yml/badge.svg)](https://github.com/PratimaPrit/Test-repo-live/actions/workflows/ci.yml)
![Java 21](https://img.shields.io/badge/Java-21-b07219)
![Spring Boot 4](https://img.shields.io/badge/Spring%20Boot-4.0-6db33f)
![PostgreSQL 17](https://img.shields.io/badge/PostgreSQL-17-4169e1)

[Quick start](#quick-start) · [API](#api) · [Live tracking](#live-tracking) · [Configuration](#configuration) · [Testing](#testing) · [Deployment](#deployment) · [Architecture](ARCHITECTURE.md)

![A customer follows the rider on a map, with the time left until delivery](docs/images/tracking.png)

Tomato takes an order from payment to the customer's door. The hard part is Friday evening, when hundreds of orders become ready at once and all want the same few riders. Tomato never gives an order to two riders and never gives a rider more than they can carry, and PostgreSQL enforces both rules.

In our load test on a laptop, 300 orders became ready within 15 seconds. A typical one had its offer 2 to 6 seconds later, 100 riders delivered them all in under 95 seconds, and no order ever had two riders. You can [run it yourself](#testing).

## Features

- **Dispatch.** Offers each ready order to the nearest free rider, who has 30 seconds to accept before the next one is asked.
- **Safe under load.** Row locks, unique indexes and a capacity check in the database. Tests race many workers for the same order.
- **Live tracking.** Position, status and ETA over a WebSocket, with live traffic from TomTom if you have a key.
- **Order rules.** Only legal status changes, and creating an order twice with the same key gives you one order.
- **Payments.** Signed webhooks. Forged ones are rejected and repeated ones change nothing.
- **AI support that can't make things up.** Claude or Gemini looks up the order and picks from sentences the program wrote from real data.
- **Extras.** Two orders on one trip, surge-aware assignment, rate limits, and a website for customers, restaurants and riders.

## Quick start

You need [Docker](https://docs.docker.com/get-docker/) with Compose v2.

```bash
git clone https://github.com/PratimaPrit/Test-repo-live.git
cd Test-repo-live

# Create .env with random secrets. On Windows: .\scripts\bootstrap.ps1
awk -F= '/=change-me$/{c="openssl rand -hex 24"; c|getline s; close(c); $0=$1"="s} 1' .env.example > .env

docker compose up --build -d --wait
```

| Open | What you find |
|---|---|
| http://localhost:8080/docs | Every endpoint, with request and response bodies |
| http://localhost:8080/health | `UP` when everything runs |

### Website

You need Node 22.18 or newer.

```bash
cd frontend
npm ci && npm run build
npm run preview -- --port 5173
```

To host it, serve `frontend/dist`, send `/api` and `/ws` to the API, and answer every other unknown path with `index.html`.

Open http://localhost:5173 and order something as **Customer**. Then accept it as **Restaurant** and deliver it as **Rider**, using the links at the top. The rider moves by itself while the site is open.

| Customer | Restaurant |
|---|---|
| ![The menu with a filled cart](docs/images/order.png) | ![New orders waiting to be accepted](docs/images/restaurant.png) |

### Your first order with curl

`POST /api/eval/actors` hands out test accounts with tokens, so you don't have to sign anyone up. This takes one order from payment to delivery. It needs `jq` and `openssl`.

```bash
API=http://localhost:8080
post() { curl -sS "$API$1" -H "Authorization: Bearer $2" -H "Content-Type: application/json" -d "$3"; }

# A rider, a restaurant and a customer
ACTORS=$(post /api/eval/actors "" '{"riders":1,"restaurants":1,"customers":1,"near":{"lat":12.9716,"lng":77.5946},"rider_capacity":2}')
get() { echo "$ACTORS" | jq -r "$1"; }
CUSTOMER=$(get '.customers[0].token') RESTAURANT=$(get '.restaurants[0].token') RIDER=$(get '.riders[0].token') RIDER_ID=$(get '.riders[0].id')

# Order
ORDER=$(curl -sS $API/api/orders -H "Authorization: Bearer $CUSTOMER" -H "Content-Type: application/json" -H "Idempotency-Key: order-$RANDOM$RANDOM" \
  -d "{\"restaurant_id\":\"$(get '.restaurants[0].id')\",\"total\":250,\"delivery_location\":{\"lat\":12.98,\"lng\":77.6}}" | jq -r .id)

# Pay, as the payment provider would
EVENT="{\"id\":\"evt_$RANDOM$RANDOM\",\"type\":\"payment.succeeded\",\"data\":{\"order_id\":\"$ORDER\",\"amount\":250}}"
T=$(date +%s)
V1=$(printf '%s.%s' "$T" "$EVENT" | openssl dgst -sha256 -hmac whsec_aiopen_r2_test | sed 's/^.* //')
curl -sS $API/api/payments/webhook -H "Content-Type: application/json" -H "X-Signature: t=$T,v1=$V1" -d "$EVENT"; echo

# Cook, find a rider, deliver
post /api/orders/$ORDER/status "$RESTAURANT" '{"status":"ACCEPTED"}' | jq -r .status
post /api/orders/$ORDER/status "$RESTAURANT" '{"status":"READY"}' | jq -r .status
sleep 3
OFFER=$(curl -sS $API/api/riders/$RIDER_ID/offers -H "Authorization: Bearer $RIDER" | jq -r '.offers[0].offer_id')
post /api/riders/$RIDER_ID/offers/$OFFER/accept "$RIDER" '{}' | jq -r .assignment_status
post /api/orders/$ORDER/status "$RIDER" '{"status":"PICKED_UP"}' | jq -r .status
post /api/orders/$ORDER/status "$RIDER" '{"status":"DELIVERED"}' | jq -r .status
```

<details>
<summary><b>Run without Docker</b></summary>

You need Java 21, PostgreSQL, Redis and RabbitMQ on your machine.

```bash
# Ubuntu or Debian
sudo apt install openjdk-21-jdk postgresql redis-server rabbitmq-server

# macOS
brew install openjdk@21 postgresql@17 redis rabbitmq
brew services start postgresql@17 && brew services start redis && brew services start rabbitmq
export JAVA_HOME="$(brew --prefix openjdk@21)/libexec/openjdk.jdk/Contents/Home" PATH="$(brew --prefix postgresql@17)/bin:$PATH"
```

Create `.env` as above, load it, and create the two users once. On macOS, leave out `sudo` and write `psql postgres` instead of `sudo -u postgres psql`.

```bash
set -a; . ./.env; set +a
sudo -u postgres psql -c "create role tomato login password '$POSTGRES_PASSWORD'" -c "create database tomato owner tomato"
sudo rabbitmqctl add_user tomato "$RABBITMQ_PASSWORD"
sudo rabbitmqctl set_permissions tomato ".*" ".*" ".*"
```

Start it. The tables are created on the first start.

```bash
DATABASE_PASSWORD=$POSTGRES_PASSWORD ./mvnw -DskipTests spring-boot:run
```

</details>

## Architecture

```mermaid
flowchart LR
    C([Customer]) --> API
    S([Restaurant]) --> API
    R([Rider]) --> API
    API[Tomato<br/>one Spring Boot program] <--> DB[(PostgreSQL<br/>orders, offers, payments)]
    API <--> RE[(Redis<br/>rider positions, rate limits)]
    API <--> Q[[RabbitMQ<br/>orders waiting for a rider]]
    API -. traffic .-> TT[TomTom]
    API -. support .-> AI[Claude or Gemini]
```

Redis suggests who is near, and PostgreSQL decides who gets the order. Finding a rider never happens inside a web request: a worker takes ready orders from RabbitMQ.

[ARCHITECTURE.md](ARCHITECTURE.md) explains how double assignment is prevented, what happens when a rider accepts too late, and how location writes scale.

### Project structure

| Path | What's inside |
|---|---|
| `src/main/java/com/tomato/fulfillment` | Menus, orders, offers and dispatch |
| `src/main/java/com/tomato/location` | Rider positions |
| `src/main/java/com/tomato/tracking` | The WebSocket |
| `src/main/java/com/tomato/payment` | The payment webhook and refunds |
| `src/main/java/com/tomato/identity` | Accounts and sign-in |
| `src/main/java/com/tomato/support` | AI answers and tickets |
| `src/main/java/com/tomato/common` | Tokens, IDs, errors, rate limits |
| `src/main/resources/db/migration` | Database tables, one folder per module |
| `frontend` | The website, in React |
| `scripts` | Smoke test and load simulator |

Every module keeps its rules in `domain` and its endpoints in `web`. What other modules may use sits at the top of the package, and a test fails the build when somebody reaches deeper.

## API

http://localhost:8080/docs is the full reference. These are the calls an order needs:

| Call | Who | What it does |
|---|---|---|
| `POST /api/auth/register`, `/login`, `/refresh` | anyone | Sign up and sign in |
| `POST /api/orders` | customer | Place an order. Needs an `Idempotency-Key` header |
| `GET /api/orders/{id}` | its customer, restaurant, rider | Read it, with rider and ETA |
| `POST /api/orders/{id}/status` | depends on the status | Move it on, or cancel it |
| `POST /api/payments/webhook` | payment provider | Mark it as paid |
| `POST /api/riders/{id}/location` | rider | Report a position, every 5 seconds |
| `GET /api/riders/{id}/offers` | rider | See open offers |
| `POST /api/riders/{id}/offers/{offerId}/accept` | rider | Take the order, within 30 seconds |
| `POST /api/tracking/tickets` | customer | Start [live tracking](#live-tracking) |
| `POST /api/support/ask` | customer | Ask about an order |
| `GET /api/admin/delays` | admin | Late and stuck orders, with the reasons |
| `POST /api/admin/actors` | admin | Add a restaurant or a rider |
| `POST /api/eval/actors` | anyone, while test hooks are on | Create test accounts |

**Sign-in.** Send `Authorization: Bearer <token>`. Access tokens last 15 minutes, test tokens 2 hours.

**IDs** say what they belong to: `order_01h455vb4pex5vsknk084sn02q`, `rider_…`, `restaurant_…`. Treat them as text and send them back unchanged.

**Idempotency.** The same `Idempotency-Key` with the same body returns the first order again. With a different body it's a 409.

**Rate limits** per minute: 6,000 calls and 10 support questions per account, 30 sign-in attempts per address. After that you get a 429 with `Retry-After`.

**Errors** all look alike. `details.field` names the field at fault, and `request_id` finds the call in the logs:

```json
{
  "error": {
    "code": "INVALID_INPUT",
    "message": "Idempotency-Key header is required.",
    "details": { "field": "Idempotency-Key" },
    "request_id": "3edf644f-6b04-4e72-8740-d9c5106a97e1"
  }
}
```

### Order status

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

Any other change is a 409, and so is asking for the status the order already has. Customers can cancel until the food is ready, restaurants only before they accept. If the order was paid, the refund starts by itself.

### Payment webhook

The header is `X-Signature: t=<unix seconds>,v1=<hex HMAC-SHA256(secret, "<t>.<raw body>")>`. The secret is `EVAL_WEBHOOK_SECRET`.

```json
{ "id": "evt_1", "type": "payment.succeeded", "data": { "order_id": "order_01h455vb4pex5vsknk084sn02q", "amount": 250 } }
```

| Answer | Meaning |
|---:|---|
| 200 | Paid. The restaurant can accept the order |
| 401 | The signature is wrong, or `t` is more than 300 seconds off |
| 409 | This event was already processed. Nothing changed |
| 422 | `amount` isn't what the order costs |
| 503 | The database is unreachable. Send it again |

### Support

```json
{ "order_id": "order_01h455vb4pex5vsknk084sn02q", "question": "Where is my order?" }
```

Leave out `order_id` to ask about the newest order. The model reads the order through tools and then chooses which of the program's own sentences answer the question, so it can't invent a status. Questions about anything else are politely declined. The answer lists the `tool_calls` it made and the `facts` behind it.

Without an AI key, or when the model is down, `ai_used` is `false` and the answer lists everything known about the order.

## Live tracking

Tracking uses a WebSocket. Browsers can't send a token when they open one, so you trade it for a ticket first.

1. `POST /api/tracking/tickets` with `{"order_id": "<id>"}`. The ticket works once, for 60 seconds.
2. Open `ws://localhost:8080/ws/tracking?ticket=<ticket>`.
3. Send `{"type": "subscribe", "order_id": "<id>"}`.
4. Read the events:

| `type` | When it comes |
|---|---|
| `snapshot` | First, with the whole order |
| `status` | The status or the rider changed |
| `rider_location` | The rider moved |
| `eta` | After each of these, with `eta_seconds` and `eta_method` |
| `heartbeat` | Every 15 seconds. Answer `{"type": "pong"}`, or the connection closes after 45 |
| `error` | The order couldn't be read just now. The next event catches up |

The connection closes when the access token runs out. Get a new ticket and carry on: the first `snapshot` brings you up to date.

`eta_method` says where the ETA comes from:

- `LIVE_TRAFFIC`: the driving time comes from TomTom. Show "©TomTom" next to it.
- `DISTANCE_ESTIMATE`: our own formula, for when TomTom has no key, is too slow or is over its limit. It adds up the steps still to come, the straight-line distance × 1.3 at 20 km/h, and 2 minutes per stop.

## Configuration

All settings live in `.env`. Run `docker compose up -d` after a change.

| Setting | Default | What it does |
|---|---|---|
| `POSTGRES_PASSWORD`, `RABBITMQ_PASSWORD` | required | Passwords of the two services. Choose them before the first start |
| `JWT_SECRET` | required | Signs access tokens. At least 32 characters |
| `BOOTSTRAP_ADMIN_EMAIL`, `BOOTSTRAP_ADMIN_PASSWORD` | none | The first administrator, created at startup |
| `ENABLE_EVAL_HOOKS` | `false` (`true` in `.env.example`) | Test accounts and the mock payment webhook |
| `EVAL_WEBHOOK_SECRET` | none | Signs the mock payment webhook. Required while the test hooks are on |
| `AI_PROVIDER` | `gemini` | `gemini` or `claude` |
| `GEMINI_API_KEY`, `GEMINI_MODEL` | none, `gemini-3.5-flash-lite` | For `gemini` |
| `ANTHROPIC_API_KEY`, `ANTHROPIC_MODEL` | none | For `claude`. Both are needed |
| `TOMTOM_API_KEY` | none | Live traffic in the ETA. Free at [developer.tomtom.com](https://developer.tomtom.com) |
| `TOMTOM_DAILY_CALLS` | `2000` | Stops one busy day from using up the month |
| `HTTP_PORT` | `8080` | Port of the API |
| `ALLOWED_ORIGINS` | `http://localhost:8080` | Web addresses that may open a tracking WebSocket |
| `TRUSTED_PROXY_ADDRESSES` | `127.0.0.1` | Proxies whose `X-Real-IP` header is believed |
| `LOCATION_PINGS_PER_MINUTE` | `600` | Positions a rider may send |

## Testing

You need Java 21, Docker, Node 22.18 or newer, and Python 3.

```bash
./mvnw verify                                            # unit tests, and dispatch races on a real PostgreSQL
python3 -m unittest discover -s scripts -p 'test_*.py'   # the simulator's own tests
```

These two run against a running system:

```bash
node scripts/live-smoke.mjs                                             # one order from start to finish
python3 scripts/simulator.py --orders 300 --riders 100 --duration 120   # Friday evening
```

The simulator fails if an order ever has two riders. Wait a minute between two smoke tests, because each one uses up the sign-in limit on purpose.

CI runs all of this on every push, against the same Docker setup.

## Deployment

Any server with Docker can run it with `docker compose up --build -d`. Before real customers use it:

- [ ] Connect a real payment provider and set `ENABLE_EVAL_HOOKS=false`. Until then, anyone who knows the webhook secret can mark an order as paid. The website needs the hooks too, so it's a demo.
- [ ] Give every secret its own random value.
- [ ] Put a proxy with TLS in front, set `TRUSTED_PROXY_ADDRESSES` to its address and let it send `X-Real-IP`. Otherwise everybody shares one sign-in limit.
- [ ] Set `ALLOWED_ORIGINS` to your own address.
- [ ] Set a spending limit with your AI provider. Tomato has none of its own.

To grow, run several copies behind a load balancer, with the same PostgreSQL, Redis and RabbitMQ.

### Troubleshooting

| You see | What to do |
|---|---|
| Calls answer 503 | Run `docker compose ps` to see what isn't running |
| Calls answer 500 | It's a bug. Search `docker compose logs app` for the `request_id` to find the stack trace |
| `password authentication failed` in the log | The passwords in `.env` changed after the first start. Put the old ones back, or change them in PostgreSQL and RabbitMQ too |
| Orders stay `READY` without an offer | Check that RabbitMQ is up, and that a free rider within 8 km sent a position in the last minute |
| `degraded_reason` in a support answer | It says why no AI was used, for example `AI_NOT_CONFIGURED` or `AI_AUTH_FAILED` |

## Project status

| | Feature | Status |
|---|---|---|
| M1 | Sign-in, four roles, validation, one error format | Done |
| M2 | Order state machine, idempotent order creation | Done |
| M3 | Rider positions in Redis GEO, offline after 60 seconds | Done |
| M4 | Dispatch with 30-second offers, safe with several workers | Done |
| M5 | Live tracking with a changing ETA | Done |
| M6 | Signed mock payment webhook | Done |
| M7 | AI support and delay reasons | Done, needs an AI key |
| G1, G2 | Dispatch race tests, load simulator | Done |
| Bonus | Two orders on one route, surge-aware assignment, rate limits | Done |

### How we used AI

| Step | What AI did |
|---|---|
| Architecture | We came with our own approach and discussed it with AI from there |
| Code, tests and docs | Written with Claude Opus 5.6, with Oh My OpenCode for orchestration |
| Checking | Builds, automated tests and live runs of the whole system |
| Inside the app | Claude or Gemini chooses which facts answer a support question |

## Contributing

Found a bug or have an idea? Open an [issue](https://github.com/PratimaPrit/Test-repo-live/issues). For a pull request:

1. Read the [rules for changing the code](ARCHITECTURE.md#rules-for-changing-the-code).
2. Run `./mvnw spotless:apply`, then `./mvnw verify`.
3. Say in the pull request what changes for the people who use Tomato.

## License

No license has been chosen yet, so all rights are reserved.
