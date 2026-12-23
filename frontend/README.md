# Tomato Frontend

React + TypeScript + Vite + Tailwind CSS + Leaflet frontend for the **Tomato** real-time food delivery & intelligent rider dispatch platform.

## Features

- **Customer Experience**: PostGIS radius restaurant discovery on an interactive map, cart with custom or starter dishes, idempotent checkout (`Idempotency-Key`), live SSE order tracking map with pulsing rider pin, ETA display, cancellation, and grounded AI Order Support chat.
- **Restaurant Kitchen Board**: Auto-refreshing Kanban board (`PLACED`, `ACCEPTED`, `READY`, `PICKED_UP`), payment status badges, accept paid orders, and mark ready to trigger transactional Outbox + RabbitMQ rider dispatch.
- **Rider Dispatch Console**: Redis GEO GPS broadcaster with optional 5-second auto-ping & movement simulation, live polling of expiring dispatch offers with atomic accept/reject, and active delivery pickup/delivery actions.
- **Admin Ops Dashboard**: Live telemetry from `/api/admin/metrics` — unassigned ready orders, online/offline riders, dynamic surge multiplier, active SSE streams, outbox pending/failed counts, and order/offer status breakdowns.
- **Dev Utilities**:
  - **Quick Demo Sandbox** (`POST /api/eval/actors` when `EVAL_ENABLED=true`): provisions a real Customer, Restaurant, and online Rider with one click and lets you switch sessions in the sidebar.
  - **Simulate Payment Webhook**: signs the raw webhook payload with HMAC-SHA256 in the browser via Web Crypto using your `PAYMENT_WEBHOOK_SECRET` from `.env`.

## Run Locally

1. Start the Spring Boot backend (PostgreSQL/PostGIS, Redis, RabbitMQ, App on port `8080`):
   ```bash
   docker compose up -d
   ```
2. Install dependencies & start the Vite dev server (proxies `/api` and `/actuator` to `http://localhost:8080`):
   ```bash
   cd frontend
   npm install
   npm run dev
   ```
3. Open http://localhost:5173

## Build for Production

```bash
cd frontend
npm run build
```

Or build the container image using `frontend/Dockerfile` (Nginx serves the SPA and proxies `/api/` with SSE buffering disabled and `/actuator/` to `http://app:8080`).

## Environment Variables

| Variable | Default | Description |
| --- | --- | --- |
| `VITE_API_BASE_URL` | `""` (relative, uses Vite/Nginx proxy) | Optional absolute backend URL if not using the proxy |
