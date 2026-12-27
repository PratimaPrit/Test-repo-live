#!/usr/bin/env python3
"""Simulates many orders and riders at once."""
import argparse
import concurrent.futures
import hashlib
import hmac
import json
import math
import random
import threading
import time
import http.client
import urllib.parse
import uuid

METRES_PER_DEGREE = 111_320


def step(position, target, metres):
    """Moves a position towards a target without passing it, and returns it with the metres moved."""
    metres_per_lng = METRES_PER_DEGREE * math.cos(math.radians(position['lat']))
    distance = math.hypot((target['lat'] - position['lat']) * METRES_PER_DEGREE,
                          (target['lng'] - position['lng']) * metres_per_lng)
    if distance <= metres:
        return dict(target), distance
    share = metres / distance
    return {key: position[key] + (target[key] - position[key]) * share for key in ('lat', 'lng')}, metres


def is_replayed_location(method, path, body, status, data, uncertain_previous_attempt):
    return (uncertain_previous_attempt and method == 'POST'
            and path.startswith('/api/riders/') and path.endswith('/location')
            and isinstance(body, dict) and bool(body.get('session_id'))
            and isinstance(body.get('sequence'), int) and status == 409
            and data.get('error', {}).get('code') == 'STALE_LOCATION')


def is_repeated_status(method, path, status, data, uncertain_previous_attempt):
    return (uncertain_previous_attempt and method == 'POST'
            and path.startswith('/api/orders/') and path.endswith('/status') and status == 409
            and data.get('error', {}).get('message', '').startswith('The order is already '))


def validate_workload(data):
    reserved, assigned = data["reserved"], data["assigned"]
    if min(reserved, assigned) < 0 or reserved + assigned > data["capacity"]:
        raise AssertionError(f"Rider capacity violation: {data}")
    if reserved != data["pending_offers"] or assigned != data["active_assignments"]:
        raise AssertionError(f"Rider counters disagree with database records: {data}")


def validate_assignment(data):
    if data["active_assignments"] > 1 or data["total_assignments"] != 1:
        raise AssertionError(f"Duplicate or missing assignment: {data}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--base', default='http://localhost:8080')
    parser.add_argument('--orders', type=int, default=200)
    parser.add_argument('--riders', type=int, default=100)
    parser.add_argument('--customers', type=int, default=200)
    parser.add_argument('--duration', type=float, default=120)
    parser.add_argument('--secret', default='whsec_aiopen_r2_test')
    parser.add_argument('--speed', type=float, default=40, help='metres a second; faster than real riders, so that a run fits into two minutes')
    parser.add_argument('--lat', type=float, default=12.9716)
    parser.add_argument('--lng', type=float, default=77.5946)
    args = parser.parse_args()
    if not all(1 <= n <= 1000 for n in (args.orders, args.riders, args.customers)) or min(args.duration, args.speed) <= 0:
        parser.error('Counts must be 1..1000, and duration and speed must be positive.')
    if not (-85 <= args.lat <= 85 and -179 <= args.lng <= 179):
        parser.error('Choose finite coordinates within latitude +/-85 and longitude +/-179.')
    base = args.base.rstrip('/')

    endpoint = urllib.parse.urlsplit(base)
    connections = threading.local()

    def request(method, path, body=None, token=None, headers=None, timeout=5):
        hdr = {'Content-Type': 'application/json', **(headers or {})}
        if token:
            hdr['Authorization'] = 'Bearer ' + token
        raw = json.dumps(body, separators=(',', ':')).encode() if body is not None else None
        connection = getattr(connections, 'http', None)
        if connection is None:
            cls = http.client.HTTPSConnection if endpoint.scheme == 'https' else http.client.HTTPConnection
            connection = cls(endpoint.hostname, endpoint.port, timeout=timeout)
            connections.http = connection
        connection.timeout = timeout
        if connection.sock:
            connection.sock.settimeout(timeout)
        try:
            connection.request(method, endpoint.path.rstrip('/') + path, raw, hdr)
            response = connection.getresponse()
            content = response.read()
            try:
                payload = json.loads(content or b'{}')
            except ValueError:
                payload = {'error': 'Non-JSON HTTP response', 'status': response.status}
            return response.status, payload
        except (http.client.HTTPException, TimeoutError, OSError) as error:
            connection.close()
            connections.http = None
            return 599, {'error': str(error)}

    status, actors = request('POST', '/api/eval/actors', {
        'riders': args.riders, 'restaurants': min(5, args.orders),
        'customers': args.customers, 'near': {'lat': args.lat, 'lng': args.lng},
        'rider_capacity': 2,
    }, timeout=120)
    if status != 200:
        raise SystemExit(f'Actor setup failed: HTTP {status} {actors}')
    riders, restaurants, customers = (actors[k] for k in ('riders', 'restaurants', 'customers'))
    stop, lock = threading.Event(), threading.Lock()
    orders, delivered, errors, ridden = {}, set(), [], []
    start = time.monotonic()
    deadline = start + args.duration

    def remaining():
        return max(0, deadline - time.monotonic())

    def checked(method, path, body=None, token=None, headers=None, expected=(200,)):
        uncertain_previous_attempt = False
        while not stop.is_set() and remaining() > 0:
            status, data = request(method, path, body, token, headers, timeout=max(.1, min(5, remaining())))
            if status in expected:
                return data
            if is_replayed_location(method, path, body, status, data, uncertain_previous_attempt):
                return data
            if is_repeated_status(method, path, status, data, uncertain_previous_attempt):
                return data
            if status not in (429, 502, 503, 504, 599):
                raise AssertionError(f'{method} {path}: HTTP {status} {data}')
            uncertain_previous_attempt |= status in (502, 504, 599)
            stop.wait(min(.25, remaining()))
        raise TimeoutError(f'Workload deadline exceeded: {method} {path}')

    def make(index):
        customer, restaurant = customers[index % len(customers)], restaurants[index % len(restaurants)]
        rng = random.Random(index)
        destination = {'lat': args.lat + rng.uniform(-.002, .002), 'lng': args.lng + rng.uniform(-.002, .002)}
        body = {'restaurant_id': restaurant['id'], 'total': '125.00', 'delivery_location': destination}
        key = {'Idempotency-Key': str(uuid.uuid4())}
        order = checked('POST', '/api/orders', body, customer['token'], key, (200, 201))
        oid = order['id']
        if index % 20 == 0:
            replay = checked('POST', '/api/orders', body, customer['token'], key, (200,))
            if replay['id'] != oid:
                raise AssertionError('Idempotent creation returned a different order.')
        with lock:
            orders[oid] = {'customer': customer, 'destination': destination}
        event = {'id': 'sim-' + str(uuid.uuid4()), 'type': 'payment.succeeded', 'data': {'order_id': oid, 'amount': '125.00'}}
        raw = json.dumps(event, separators=(',', ':')).encode()
        stamp = str(int(time.time()))
        signature = hmac.new(args.secret.encode(), stamp.encode() + b'.' + raw, hashlib.sha256).hexdigest()
        headers = {'X-Signature': f't={stamp},v1={signature}'}
        checked('POST', '/api/payments/webhook', event, headers=headers, expected=(200, 409))
        if index % 20 == 0:
            replay = checked('POST', '/api/payments/webhook', event, headers=headers, expected=(409,))
            if replay.get('error', {}).get('code') != 'WEBHOOK_REPLAY':
                raise AssertionError(f'Unexpected replay result: {replay}')
        while remaining() > 0:
            view = checked('GET', f'/api/orders/{oid}', token=customer['token'])
            if view['payment_status'] == 'SUCCEEDED':
                break
            stop.wait(.1)
        checked('POST', f'/api/orders/{oid}/status', {'status': 'ACCEPTED'}, restaurant['token'])
        checked('POST', f'/api/orders/{oid}/status', {'status': 'READY'}, restaurant['token'])
        return oid

    def move_rider(index, rider):
        rng = random.Random(10000 + index)
        active, sequence, next_ping, next_audit, metres = {}, 0, 0, 0, 0
        restaurant = {'lat': args.lat, 'lng': args.lng}

        def nearby():
            return {'lat': args.lat + rng.uniform(-.002, .002), 'lng': args.lng + rng.uniform(-.002, .002)}

        def destination(oid):
            with lock:
                return orders[oid]['destination']

        position, wander, moved_at = nearby(), nearby(), time.monotonic()
        try:
            while not stop.is_set() and remaining() > 0:
                waiting = [oid for oid, state in active.items() if state == 'READY']
                delivering = next(iter(active)) if active and not waiting else None
                target = restaurant if waiting else destination(delivering) if delivering else wander
                now = time.monotonic()
                position, moved = step(position, target, args.speed * (now - moved_at))
                moved_at, metres = now, metres + moved
                if position == wander:
                    wander = nearby()
                if active or now >= next_ping:
                    sequence += 1
                    checked('POST', f"/api/riders/{rider['id']}/location", {**position, 'session_id': 'sim-' + rider['id'], 'sequence': sequence}, rider['token'])
                    next_ping = now + 5
                if time.monotonic() >= next_audit:
                    workload = checked('GET', f"/api/riders/{rider['id']}/workload", token=rider['token'])
                    validate_workload(workload)
                    next_audit = time.monotonic() + 5
                offers = checked('GET', f"/api/riders/{rider['id']}/offers", token=rider['token'])['offers']
                for offer in offers:
                    oid = offer['order_id']
                    with lock:
                        ours = oid in orders
                    if not ours:
                        checked('POST', f"/api/riders/{rider['id']}/offers/{offer['offer_id']}/reject", token=rider['token'])
                        continue
                    result = checked('POST', f"/api/riders/{rider['id']}/offers/{offer['offer_id']}/accept", token=rider['token'], expected=(200, 409))
                    if 'error' in result:
                        if result['error']['code'] in ('OFFER_EXPIRED', 'ASSIGNMENT_CONFLICT'):
                            continue
                        raise AssertionError(f'Unexpected acceptance conflict: {result}')
                    active.setdefault(oid, 'READY')
                if waiting and position == restaurant:
                    for oid in [oid for oid, state in active.items() if state == 'READY']:
                        checked('POST', f'/api/orders/{oid}/status', {'status': 'PICKED_UP'}, rider['token'])
                        active[oid] = 'PICKED_UP'
                elif delivering and position == target:
                    checked('POST', f'/api/orders/{delivering}/status', {'status': 'DELIVERED'}, rider['token'])
                    del active[delivering]
                    with lock:
                        delivered.add(delivering)
                stop.wait(min(.5, remaining()))
        except Exception as error:
            if not stop.is_set():
                with lock:
                    errors.append(str(error))
        finally:
            with lock:
                ridden.append(metres)

    with concurrent.futures.ThreadPoolExecutor(max_workers=args.riders) as rider_pool:
        rider_jobs = [rider_pool.submit(move_rider, i, r) for i, r in enumerate(riders)]
        with concurrent.futures.ThreadPoolExecutor(max_workers=32) as order_pool:
            creation = [order_pool.submit(make, i) for i in range(args.orders)]
            for job in concurrent.futures.as_completed(creation):
                try:
                    job.result()
                except Exception as error:
                    errors.append(str(error))
        while remaining() > 0:
            with lock:
                complete = len(delivered) == args.orders
                failed = bool(errors)
            if complete or failed:
                break
            stop.wait(.1)
        elapsed = time.monotonic() - start
        stop.set()
        for job in rider_jobs:
            job.result()

    def audit(item):
        oid, info = item
        code, data = request('GET', f'/api/orders/{oid}/assignment-audit', token=info['customer']['token'])
        if code != 200:
            raise AssertionError(f'Assignment audit unavailable: HTTP {code}')
        validate_assignment(data)
        if oid in delivered and data['active_assignments'] != 0:
            raise AssertionError('Delivered order still has an active assignment.')
    with concurrent.futures.ThreadPoolExecutor(max_workers=32) as pool:
        for job in [pool.submit(audit, item) for item in orders.items()]:
            try:
                job.result()
            except Exception as error:
                errors.append(str(error))
        def audit_rider(rider):
            code, data = request('GET', f"/api/riders/{rider['id']}/workload", token=rider['token'])
            if code != 200:
                raise AssertionError(f'Rider audit unavailable: HTTP {code}')
            validate_workload(data)
        for job in [pool.submit(audit_rider, rider) for rider in riders]:
            try:
                job.result()
            except Exception as error:
                errors.append(str(error))
    print(json.dumps({'requested': args.orders, 'created': len(orders), 'delivered': len(delivered), 'riders': args.riders, 'kilometres_ridden': round(sum(ridden) / 1000, 1), 'workload_seconds': round(elapsed, 2), 'deadline_seconds': args.duration, 'errors': errors}, indent=2))
    if errors or len(delivered) != args.orders or elapsed > args.duration:
        raise SystemExit(2)


if __name__ == '__main__':
    main()
