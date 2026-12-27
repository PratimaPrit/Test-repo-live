# Running Tomato

Settings, going live, and what to do when something doesn't work. To start Tomato for the first time, follow the [local setup](../README.md#local-setup).

[Settings](#settings) · [Going live](#going-live) · [Running without Docker](#running-without-docker) · [Troubleshooting](#troubleshooting)

## Settings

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

## Going live

Any server with Docker can run it with `docker compose up --build -d`. Before real customers use it:

- [ ] Connect a real payment provider and set `ENABLE_EVAL_HOOKS=false`. Until then, anyone who knows the webhook secret can mark an order as paid. The website needs the hooks too, so it's a demo.
- [ ] Give every secret its own random value.
- [ ] Put a proxy with TLS in front, set `TRUSTED_PROXY_ADDRESSES` to its address and let it send `X-Real-IP`. Otherwise everybody shares one sign-in limit.
- [ ] Set `ALLOWED_ORIGINS` to your own address.
- [ ] Set a spending limit with your AI provider. Tomato has none of its own.

To grow, run several copies behind a load balancer, with the same PostgreSQL, Redis and RabbitMQ.

### The website

`frontend/Dockerfile` builds a small server for it. The server hands out the website and passes `/api`, `/ws`, `/docs` and `/health` on to the backend, so both share one address. Set `API_ADDRESS` to the backend, for example `app:8080`.

### Railway

The [live site](https://friday-rush.up.railway.app) runs on [Railway](https://railway.com) as five services. The website and the backend API share the public address of `web`, so anyone can call the API there, with or without the website:

| Service | Built from | Volume |
|---|---|---|
| `web` | `frontend/Dockerfile` | none |
| `app` | `Dockerfile` | none |
| `postgres` | `postgres:17.7-alpine` | `/var/lib/postgresql/data` |
| `redis` | `redis:8.4.0-alpine` | `/data` |
| `rabbitmq` | `rabbitmq:4.2.2-management-alpine` | `/var/lib/rabbitmq` |

The settings are the ones in `compose.yaml`, with these differences:

- `app` reaches the others at `postgres.railway.internal`, `redis.railway.internal` and `rabbitmq.railway.internal`.
- `ALLOWED_ORIGINS` is the public address, and `TRUSTED_PROXY_ADDRESSES` is `web.railway.internal`.
- `PGDATA` is a folder inside the volume, `/var/lib/postgresql/data/pgdata`.
- `RABBITMQ_NODENAME` is `rabbit@localhost`, so the queue survives a restart.

To put a new version online:

```bash
railway up --service app
railway up --service web
```

## Running without Docker

You need Java 21, PostgreSQL, Redis and RabbitMQ on your machine.

```bash
# Ubuntu or Debian
sudo apt install openjdk-21-jdk postgresql redis-server rabbitmq-server

# macOS
brew install openjdk@21 postgresql@17 redis rabbitmq
brew services start postgresql@17 && brew services start redis && brew services start rabbitmq
export JAVA_HOME="$(brew --prefix openjdk@21)/libexec/openjdk.jdk/Contents/Home" PATH="$(brew --prefix postgresql@17)/bin:$PATH"
```

Create `.env` as in the [local setup](../README.md#local-setup), load it, and create the two users once. On macOS, leave out `sudo` and write `psql postgres` instead of `sudo -u postgres psql`.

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

## Troubleshooting

| You see | What to do |
|---|---|
| Calls answer 503 | Run `docker compose ps` to see what isn't running |
| Calls answer 500 | It's a bug. Search `docker compose logs app` for the `request_id` to find the stack trace |
| `password authentication failed` in the log | The passwords in `.env` changed after the first start. Put the old ones back, or change them in PostgreSQL and RabbitMQ too |
| Orders stay `READY` without an offer | Check that RabbitMQ is up, and that a free rider within 8 km sent a position in the last minute |
| `degraded_reason` in a support answer | It says why no AI was used, for example `AI_NOT_CONFIGURED` or `AI_AUTH_FAILED` |
