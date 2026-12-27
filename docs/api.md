# Using the API

How to call Tomato, with one complete order as an example. Every endpoint with its request and response bodies is in the [API reference](https://friday-rush.up.railway.app/docs), or at http://localhost:8080/docs on your own computer. The tracking WebSocket is described in the [README](../README.md#live-tracking).

[One order from start to finish](#one-order-from-start-to-finish) · [Calls](#calls) · [Rules for every call](#rules-for-every-call) · [Order status](#order-status) · [Payment webhook](#payment-webhook) · [Support](#support)

## One order from start to finish

`POST /api/eval/actors` hands out test accounts with tokens, so you don't have to sign anyone up. This takes one order from payment to delivery. It needs `jq` and `openssl`.

```bash
API=https://friday-rush.up.railway.app   # or http://localhost:8080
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

It prints `{"received":true}` for the payment, then `ACCEPTED` and `READY` from the restaurant, and `ACCEPTED`, `PICKED_UP` and `DELIVERED` from the rider.

## Calls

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
| `POST /api/tracking/tickets` | customer | Start [live tracking](../README.md#live-tracking) |
| `POST /api/support/ask` | customer | Ask about an order |
| `GET /api/admin/delays` | admin | Late and stuck orders, with the reasons |
| `POST /api/admin/actors` | admin | Add a restaurant or a rider |
| `POST /api/eval/actors` | anyone, while test hooks are on | Create test accounts |

## Rules for every call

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

## Order status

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

## Payment webhook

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

## Support

```json
{ "order_id": "order_01h455vb4pex5vsknk084sn02q", "question": "Where is my order?" }
```

Leave out `order_id` to ask about the newest order. The model reads the order through tools and then chooses which of the program's own sentences answer the question, so it can't invent a status. Questions about anything else are politely declined. The answer lists the `tool_calls` it made and the `facts` behind it.

Without an AI key, or when the model is down, `ai_used` is `false` and the answer lists everything known about the order.
