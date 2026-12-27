# Tomato Live

Food delivery backend that gives every ready order to exactly one nearby rider and shows it live on a map.

[![CI](https://github.com/PratimaPrit/Test-repo-live/actions/workflows/ci.yml/badge.svg)](https://github.com/PratimaPrit/Test-repo-live/actions/workflows/ci.yml)
![Java 21](https://img.shields.io/badge/Java-21-b07219)
![Spring Boot 4](https://img.shields.io/badge/Spring%20Boot-4.0-6db33f)
![PostgreSQL 17](https://img.shields.io/badge/PostgreSQL-17-4169e1)

**[Try it live](https://friday-rush.up.railway.app)** · [API reference](https://friday-rush.up.railway.app/docs)

![A customer follows the rider on a map, with the time left until delivery](docs/images/tracking.png)

Tomato gives each order to one rider, never gives a rider more than they can carry, and shows the customer where the food is. PostgreSQL enforces the first two rules, so they hold with any number of workers.

In our load test, 100 riders delivered 300 orders in under 95 seconds on a laptop and in 101 seconds on the live server. No order ever had two riders. You can [run it yourself](#testing).

[Live URLs](#live-urls) · [Quick start](#quick-start) · [Test logins](#test-logins) · [Try the API](#try-the-api) · [Live tracking](#live-tracking) · [How it works](#how-it-works) · [Testing](#testing) · [Feature status](#feature-status) · [Contributing](#contributing)

## Live URLs

| What | URL |
|---|---|
| Website | https://friday-rush.up.railway.app |
| Backend API | `https://friday-rush.up.railway.app/api` |
| API reference, to read and try out | https://friday-rush.up.railway.app/docs |
| Live tracking | `wss://friday-rush.up.railway.app/ws/tracking` |
| Health check | https://friday-rush.up.railway.app/health |

Put a path behind the backend address to call it, for example `POST https://friday-rush.up.railway.app/api/orders`. Most calls need a token, which you get with the [test logins](#test-logins).

## Features

- **Dispatch.** Offers each ready order to the nearest free rider, who has 30 seconds to accept before the next one is asked.
- **Safe under load.** Row locks, unique indexes and a capacity check in the database. Tests race many workers for the same order.
- **Live tracking.** Position, status and ETA over a WebSocket, with live traffic from TomTom if you have a key.
- **Order rules.** Only legal status changes, and creating an order twice with the same key gives you one order.
- **Payments.** Signed webhooks. Forged ones are rejected and repeated ones change nothing.
- **AI support that can't make things up.** Claude or Gemini looks up the order and picks from sentences the program wrote from real data.
- **Extras.** Two orders on one trip, surge-aware assignment, rate limits, and a website for customers, restaurants and riders.

## Quick start

To look around without installing anything, open the [live site](https://friday-rush.up.railway.app). To run Tomato on your own computer, read on.

You need [Docker](https://docs.docker.com/get-docker/) with Compose v2.

```bash
git clone https://github.com/PratimaPrit/Test-repo-live.git
cd Test-repo-live

# Create .env with random secrets. On Windows, run this in Git Bash
awk -F= '/=change-me$/{c="openssl rand -hex 24"; c|getline s; close(c); $0=$1"="s} 1' .env.example > .env

docker compose up --build -d --wait
```

Tomato now runs at http://localhost:8080. [`/health`](http://localhost:8080/health) says `UP` when everything works, and [`/docs`](http://localhost:8080/docs) lists every endpoint.

To order something in the browser, start the website too. It needs Node 22.18 or newer.

```bash
cd frontend
npm ci && npm run build
npm run preview -- --port 5173
```

Open http://localhost:5173 and order something as **Customer**. Then accept it as **Restaurant** and deliver it as **Rider**, using the links at the top. The rider moves by itself while the site is open.

| Customer | Restaurant |
|---|---|
| ![The menu with a filled cart](docs/images/order.png) | ![New orders waiting to be accepted](docs/images/restaurant.png) |

Something doesn't work? See [Troubleshooting](docs/running.md#troubleshooting).

## Test logins

The website needs no login: it creates its own test customer, restaurant and rider for every visitor. For the API on the live server, use these accounts:

| Role | Email | Password |
|---|---|---|
| Customer | `customer@tomato.demo` | `tomato-demo-2026` |
| Restaurant | `restaurant@tomato.demo` | `tomato-demo-2026` |
| Rider | `rider@tomato.demo` | `tomato-demo-2026` |

1. Log in:

   ```bash
   curl -X POST https://friday-rush.up.railway.app/api/auth/login -H "Content-Type: application/json" \
     -d '{"email":"customer@tomato.demo","password":"tomato-demo-2026"}'
   ```

2. Copy the `access_token` from the answer. It lasts 15 minutes.
3. Call the backend with it, for example to list the customer's orders:

   ```bash
   curl https://friday-rush.up.railway.app/api/orders -H "Authorization: Bearer <access_token>"
   ```

In the browser, open the [API reference](https://friday-rush.up.railway.app/docs), click **Authorize** and paste the token there.

The administrator can change real data, so that login isn't public. On your own computer, it's `BOOTSTRAP_ADMIN_EMAIL` and `BOOTSTRAP_ADMIN_PASSWORD` from `.env`.

## Try the API

Automated tests can get any number of accounts at once, each with its token:

```bash
curl -X POST https://friday-rush.up.railway.app/api/eval/actors -H "Content-Type: application/json" \
  -d '{"riders":1,"restaurants":1,"customers":1,"near":{"lat":28.6139,"lng":77.2090},"rider_capacity":2}'
```

```json
{
  "riders": [{"id": "rider_01maw3e2hvfvqb8w36gnbtzvj1", "token": "eyJ…", "capacity": 2}],
  "restaurants": [{"id": "restaurant_01maw3e2rgf4srmn38j7jp2wg3", "token": "eyJ…"}],
  "customers": [{"id": "customer_01maw3e2sbfkyssc74b32y2ywj", "token": "eyJ…"}]
}
```

Send a token as `Authorization: Bearer <token>`. An order then goes through these calls:

| Call | Who | What it does |
|---|---|---|
| `POST /api/orders` | customer | Place an order. Needs an `Idempotency-Key` header |
| `POST /api/payments/webhook` | payment provider | Mark it as paid, with a signed event |
| `POST /api/orders/{id}/status` | restaurant, rider | Move it on: `ACCEPTED`, `READY`, `PICKED_UP`, `DELIVERED` |
| `GET /api/riders/{id}/offers` | rider | See open offers |
| `POST /api/riders/{id}/offers/{offerId}/accept` | rider | Take the order, within 30 seconds |
| `POST /api/riders/{id}/location` | rider | Report a position, every 5 seconds |
| `GET /api/orders/{id}` | its customer, restaurant, rider | Read it, with rider and ETA |
| `POST /api/support/ask` | customer | Ask "where is my order?" |

[Using the API](docs/api.md) has a script that takes an order from payment to delivery, and explains the webhook signature, errors and rate limits.

## Live tracking

Tracking uses a WebSocket. Browsers can't send a token when they open one, so you trade it for a ticket first.

1. `POST /api/tracking/tickets` with `{"order_id": "<id>"}`. The ticket works once, for 60 seconds.
2. Open `wss://friday-rush.up.railway.app/ws/tracking?ticket=<ticket>`, or `ws://localhost:8080/ws/tracking?ticket=<ticket>` on your own computer.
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

## How it works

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

1. The restaurant marks an order as ready. The change and a message about it are saved together, so neither can get lost.
2. A worker takes the message from RabbitMQ and asks Redis which riders are near.
3. PostgreSQL decides. With the order locked, the nearest rider with room gets an offer for 30 seconds. After that, the next one is asked.

[ARCHITECTURE.md](ARCHITECTURE.md) explains how double assignment is prevented, what happens when a rider accepts too late, how location writes scale, and where to find things in the code.

## Configuration

All settings live in `.env`. Tomato runs without any outside account. These keys add more:

| Setting | What you get |
|---|---|
| `AI_PROVIDER`, with a Gemini or Claude key and model | Support answers chosen by AI. Without a key, support lists the facts about the order |
| `TOMTOM_API_KEY` | An ETA with live traffic. Without a key, it comes from the distance |

[Running Tomato](docs/running.md) lists every setting, how to run without Docker, and what to do before real customers use it.

## Testing

You need Java 21, Docker and Python 3.

```bash
./mvnw verify   # unit tests, and dispatch races on a real PostgreSQL
```

The simulator runs against a running system:

```bash
python3 scripts/simulator.py --orders 300 --riders 100 --duration 120
```

It fails if an order ever has two riders. Add `--base https://friday-rush.up.railway.app` to run it against the live server.

CI runs both on every push, against the same Docker setup.

## Feature status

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

## AI usage log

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

[MIT](LICENSE) © Pratima Prit
