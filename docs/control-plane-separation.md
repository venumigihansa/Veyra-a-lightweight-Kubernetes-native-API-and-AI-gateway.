# Control Plane separation

The API Gateway is split into two independently deployable Spring Boot applications.

## Data Plane (`gateway`, port 8080)

- Resolves HTTP and WebSocket routes.
- Validates bearer JWTs and API keys.
- Enforces route and client traffic policies.
- Proxies accepted traffic to backend services.
- Does not expose administration or browser-login endpoints.

## Control Plane (`control-plane`, port 8090)

- Exposes the administrator API and browser OAuth login.
- Owns API clients, API-key lifecycle and audit records.
- Owns Flyway migrations for the management database.
- Invalidates shared Redis credential and client-policy entries after changes.

PostgreSQL remains authoritative for API clients. During this transitional phase, the gateway has a
read-only PostgreSQL fallback when an API-key or client-policy value is absent from Redis. A later
configuration-distribution phase will replace that fallback with versioned data-plane snapshots.

## Change path

```text
Administrator -> Control Plane -> PostgreSQL transaction
                              -> Redis cache invalidation/event
                              -> Gateway reads fresh client state
```

Redis Pub/Sub notifications are advisory in this phase; shared Redis key deletion performs the
actual cross-replica invalidation. Durable configuration publication will use a transactional outbox
and versioned snapshots in the subsequent control-plane phase.
