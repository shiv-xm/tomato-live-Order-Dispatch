#!/usr/bin/env python3
"""
Configurable end-to-end load simulator for Tomato Food Delivery & Dispatch API.

Uses only Python standard library (no pip install required).

Example:
    python scripts/simulate-delivery.py --base-url http://localhost:8080 --orders 200 --riders 100
"""

from __future__ import annotations

import argparse
import concurrent.futures
import hashlib
import hmac
import json
import math
import statistics
import sys
import threading
import time
import urllib.error
import urllib.request
import uuid
from dataclasses import dataclass, field


def http_json(
    method: str,
    url: str,
    payload: dict | None = None,
    token: str | None = None,
    extra_headers: dict[str, str] | None = None,
    timeout: float = 20.0,
) -> tuple[int, dict, str]:
    raw_body = json.dumps(payload, separators=(",", ":")).encode("utf-8") if payload is not None else None
    headers = {"Accept": "application/json"}
    if raw_body is not None:
        headers["Content-Type"] = "application/json"
    if token:
        headers["Authorization"] = f"Bearer {token}"
    if extra_headers:
        headers.update(extra_headers)

    req = urllib.request.Request(url, data=raw_body, headers=headers, method=method)
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            text = resp.read().decode("utf-8")
            return resp.status, (json.loads(text) if text else {}), text
    except urllib.error.HTTPError as e:
        text = e.read().decode("utf-8")
        try:
            body = json.loads(text) if text else {}
        except json.JSONDecodeError:
            body = {"raw": text}
        return e.code, body, text


def sign_webhook(secret: str, raw_body: bytes) -> str:
    ts = str(int(time.time()))
    mac = hmac.new(secret.encode("utf-8"), ts.encode("utf-8") + b"." + raw_body, hashlib.sha256).hexdigest()
    return f"t={ts},v1={mac}"


@dataclass
class Metrics:
    lock: threading.Lock = field(default_factory=threading.Lock)
    total_orders: int = 0
    assigned_orders: int = 0
    delivered_orders: int = 0
    api_requests: int = 0
    api_errors: int = 0
    double_assignments: int = 0
    capacity_violations: int = 0
    expired_offers: int = 0
    dispatch_latencies_ms: list[float] = field(default_factory=list)
    order_to_rider: dict[str, str] = field(default_factory=dict)
    rider_active_load: dict[str, int] = field(default_factory=dict)
    rider_capacity: dict[str, int] = field(default_factory=dict)

    def record_api(self, ok: bool) -> None:
        with self.lock:
            self.api_requests += 1
            if not ok:
                self.api_errors += 1

    def record_assignment(self, order_id: str, rider_id: str, latency_ms: float) -> None:
        with self.lock:
            if order_id in self.order_to_rider and self.order_to_rider[order_id] != rider_id:
                self.double_assignments += 1
                return
            if order_id in self.order_to_rider:
                return
            self.order_to_rider[order_id] = rider_id
            load = self.rider_active_load.get(rider_id, 0) + 1
            self.rider_active_load[rider_id] = load
            cap = self.rider_capacity.get(rider_id, 1)
            if load > cap:
                self.capacity_violations += 1
            self.assigned_orders += 1
            self.dispatch_latencies_ms.append(latency_ms)

    def record_delivery(self, rider_id: str) -> None:
        with self.lock:
            self.delivered_orders += 1
            self.rider_active_load[rider_id] = max(0, self.rider_active_load.get(rider_id, 0) - 1)


def percentile(values: list[float], pct: float) -> float:
    if not values:
        return 0.0
    s = sorted(values)
    idx = min(len(s) - 1, max(0, math.ceil((pct / 100.0) * len(s)) - 1))
    return s[idx]


def main() -> int:
    parser = argparse.ArgumentParser(description="Tomato End-to-End Load Simulator")
    parser.add_argument("--base-url", default="http://localhost:8080")
    parser.add_argument("--orders", type=int, default=200)
    parser.add_argument("--riders", type=int, default=100)
    parser.add_argument("--restaurants", type=int, default=5)
    parser.add_argument("--capacity", type=int, default=2)
    parser.add_argument("--webhook-secret", default="whsec_aiopen_r2_test")
    parser.add_argument("--max-wait-seconds", type=int, default=120)
    parser.add_argument("--workers", type=int, default=16)
    parser.add_argument("--lat", type=float, default=19.0760)
    parser.add_argument("--lng", type=float, default=72.8777)
    args = parser.parse_args()

    base = args.base_url.rstrip("/")
    metrics = Metrics(total_orders=args.orders)

    print(f"[1/5] Provisioning {args.riders} riders (cap={args.capacity}), {args.restaurants} restaurants, {args.orders} customers...")
    code, actors, raw = http_json(
        "POST",
        f"{base}/api/eval/actors",
        {
            "riders": args.riders,
            "restaurants": args.restaurants,
            "customers": args.orders,
            "near": {"lat": args.lat, "lng": args.lng},
            "rider_capacity": args.capacity,
        },
        timeout=60.0,
    )
    if code not in (200, 201):
        print(f"ERROR provisioning actors ({code}): {raw}", file=sys.stderr)
        return 1

    riders = actors["riders"]
    restaurants = actors["restaurants"]
    customers = actors["customers"]
    for r in riders:
        metrics.rider_capacity[r["id"]] = r["capacity"]

    # Background rider GPS heartbeat thread (updates every 5s)
    stop_event = threading.Event()
    rider_coords = {r["id"]: (args.lat, args.lng) for r in riders}

    def gps_heartbeat() -> None:
        while not stop_event.is_set():
            for idx, r in enumerate(riders):
                if stop_event.is_set():
                    break
                lat, lng = rider_coords[r["id"]]
                lat += ((idx % 3) - 1) * 0.0001
                lng += (((idx + 1) % 3) - 1) * 0.0001
                rider_coords[r["id"]] = (lat, lng)
                st, _, _ = http_json(
                    "POST",
                    f"{base}/api/riders/{r['id']}/location",
                    {"latitude": lat, "longitude": lng, "heading": 90, "speed": 24},
                    token=r["token"],
                    timeout=5.0,
                )
                metrics.record_api(200 <= st < 300)
            stop_event.wait(5.0)

    gps_thread = threading.Thread(target=gps_heartbeat, daemon=True)
    gps_thread.start()

    print(f"[2/5] Creating {args.orders} orders, firing signed payment webhooks, and transitioning to READY...")
    ready_timestamps: dict[str, float] = {}
    order_meta: dict[str, dict] = {}
    rest_token_map = {r["id"]: r["token"] for r in restaurants}
    rider_map = {r["id"]: r for r in riders}

    def create_and_ready(i: int) -> None:
        cust = customers[i]
        rest = restaurants[i % len(restaurants)]
        order_payload = {
            "restaurant_id": rest["id"],
            "delivery_latitude": args.lat + 0.01 * ((i % 7) + 1) * 0.3,
            "delivery_longitude": args.lng + 0.01 * ((i % 5) + 1) * 0.3,
            "delivery_address": f"Sim Tower {i}",
            "items": [{"item_name": "Biryani", "quantity": 1, "unit_price": 250.00}],
        }
        st, order, _ = http_json(
            "POST",
            f"{base}/api/orders",
            order_payload,
            token=cust["token"],
            extra_headers={"Idempotency-Key": f"sim-{uuid.uuid4()}"},
        )
        metrics.record_api(st in (200, 201))
        if st not in (200, 201):
            return

        oid = order["id"]
        wh_payload = {
            "id": f"evt_sim_{uuid.uuid4()}",
            "type": "payment.succeeded",
            "data": {"order_id": oid, "amount": float(order["total"])},
        }
        raw_wh = json.dumps(wh_payload, separators=(",", ":")).encode("utf-8")
        sig = sign_webhook(args.webhook_secret, raw_wh)
        req = urllib.request.Request(
            f"{base}/api/payments/webhook",
            data=raw_wh,
            headers={"Content-Type": "application/json", "X-Signature": sig},
            method="POST",
        )
        try:
            with urllib.request.urlopen(req, timeout=15.0) as resp:
                metrics.record_api(200 <= resp.status < 300)
        except urllib.error.HTTPError:
            metrics.record_api(False)
            return

        st, _, _ = http_json(
            "POST",
            f"{base}/api/orders/{oid}/status",
            {"status": "ACCEPTED"},
            token=rest["token"],
        )
        metrics.record_api(st == 200)
        if st != 200:
            return

        t_ready = time.perf_counter()
        st, _, _ = http_json(
            "POST",
            f"{base}/api/orders/{oid}/status",
            {"status": "READY"},
            token=rest["token"],
        )
        metrics.record_api(st == 200)
        if st == 200:
            ready_timestamps[oid] = t_ready
            order_meta[oid] = {"customer": cust, "restaurant_id": rest["id"]}

    with concurrent.futures.ThreadPoolExecutor(max_workers=args.workers) as pool:
        list(pool.map(create_and_ready, range(args.orders)))

    print(f"[3/5] {len(ready_timestamps)} orders reached READY. Polling rider offers & accepting/delivering...")
    deadline = time.time() + args.max_wait_seconds

    def poll_and_handle_rider(r: dict) -> None:
        st, body, _ = http_json("GET", f"{base}/api/riders/{r['id']}/offers", token=r["token"], timeout=10.0)
        metrics.record_api(st == 200)
        if st != 200:
            return
        for offer in body.get("offers", []):
            oid = offer["order_id"]
            offer_id = offer["offer_id"]
            ast, abody, _ = http_json(
                "POST",
                f"{base}/api/riders/{r['id']}/offers/{offer_id}/accept",
                {},
                token=r["token"],
                timeout=10.0,
            )
            if ast == 200:
                lat_ms = (time.perf_counter() - ready_timestamps.get(oid, time.perf_counter())) * 1000.0
                metrics.record_assignment(oid, r["id"], lat_ms)
                # Simulate quick pickup + delivery so capacity frees up
                pst, _, _ = http_json("POST", f"{base}/api/orders/{oid}/status", {"status": "PICKED_UP"}, token=r["token"])
                metrics.record_api(pst == 200)
                if pst == 200:
                    dst, _, _ = http_json("POST", f"{base}/api/orders/{oid}/status", {"status": "DELIVERED"}, token=r["token"])
                    metrics.record_api(dst == 200)
                    if dst == 200:
                        metrics.record_delivery(r["id"])
            elif ast == 409 and abody.get("error") == "OFFER_EXPIRED":
                with metrics.lock:
                    metrics.expired_offers += 1
            else:
                metrics.record_api(False)

    while time.time() < deadline and metrics.delivered_orders < len(ready_timestamps):
        with concurrent.futures.ThreadPoolExecutor(max_workers=args.workers) as pool:
            list(pool.map(poll_and_handle_rider, riders))
        time.sleep(0.5)

    stop_event.set()
    print("[4/5] Simulation window finished. Computing report...")

    latencies = metrics.dispatch_latencies_ms
    avg_ms = statistics.mean(latencies) if latencies else 0.0
    p95_ms = percentile(latencies, 95)
    max_ms = max(latencies) if latencies else 0.0
    unassigned = max(0, args.orders - metrics.assigned_orders)
    err_rate = (metrics.api_errors / metrics.api_requests * 100.0) if metrics.api_requests else 0.0

    print("\n================ TOMATO LOAD SIMULATION REPORT ================")
    print(f"Total orders:               {metrics.total_orders}")
    print(f"Successfully assigned:      {metrics.assigned_orders}")
    print(f"Successfully delivered:     {metrics.delivered_orders}")
    print(f"Unassigned orders:          {unassigned}")
    print(f"Avg dispatch latency (ms):  {avg_ms:.2f}")
    print(f"P95 dispatch latency (ms):  {p95_ms:.2f}")
    print(f"Max dispatch latency (ms):  {max_ms:.2f}")
    print(f"Expired offers observed:    {metrics.expired_offers}")
    print(f"Double assignments:         {metrics.double_assignments}")
    print(f"Capacity violations:        {metrics.capacity_violations}")
    print(f"API error rate:             {err_rate:.2f}% ({metrics.api_errors}/{metrics.api_requests})")
    print("===============================================================")

    if metrics.double_assignments > 0 or metrics.capacity_violations > 0:
        return 2
    return 0


if __name__ == "__main__":
    raise SystemExit(main())

