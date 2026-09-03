# Phase 2 local development

## Start the dependencies

Docker Desktop must be running. Copy `.env.example` to `.env`, replace every placeholder with a
local-only secret, and generate `GATEWAY_API_KEY_PEPPER` with `openssl rand -base64 32`.

```bash
docker compose up -d
docker compose ps
```

Keycloak is available at `http://localhost:8180`, Redis at `localhost:6379`, and PostgreSQL at
`localhost:5432`. The imported `api-gateway` realm contains browser, service and administration
clients. Realm imports are skipped after the realm already exists; recreate the Keycloak container
and its development state when changing the import.

## Start the applications

Run the Orders and Products applications, then start the Control Plane and gateway with the local
profile. Both local profiles read `.env`; secrets do not need to be installed as global macOS
environment variables.

```bash
./mvnw -pl services/orders-service spring-boot:run
./mvnw -pl services/products-service spring-boot:run
./mvnw -pl control-plane spring-boot:run -Dspring-boot.run.profiles=local
./mvnw -pl gateway spring-boot:run -Dspring-boot.run.profiles=local
```

The gateway data plane listens on `8080`. The Control Plane and browser administration endpoints
listen on `8090`. The Control Plane owns PostgreSQL migrations and API-client administration; the
gateway owns routing, security enforcement, limiting and proxying.

## Obtain a development JWT

```bash
ACCESS_TOKEN=$(curl -fsS -u "gateway-service:${KEYCLOAK_SERVICE_CLIENT_SECRET}" \
  -d grant_type=client_credentials \
  http://localhost:8180/realms/api-gateway/protocol/openid-connect/token | jq -r .access_token)

curl -H "Authorization: Bearer ${ACCESS_TOKEN}" http://localhost:8080/api/orders/42
```

Use the separate `gateway-admin-cli` client to obtain an administration JWT. Its only permission is
`gateway.admin`.

```bash
ADMIN_TOKEN=$(curl -fsS -u "gateway-admin-cli:${KEYCLOAK_ADMIN_CLIENT_SECRET}" \
  -d grant_type=client_credentials \
  http://localhost:8180/realms/api-gateway/protocol/openid-connect/token | jq -r .access_token)

curl -X POST http://localhost:8090/internal/admin/clients \
  -H "Authorization: Bearer ${ADMIN_TOKEN}" \
  -H 'Content-Type: application/json' \
  -d '{"name":"local-client","scopes":["orders.read"],"requestLimit":{"capacity":20,"refillTokens":10,"refillPeriodMillis":1000}}'
```

Create a key with `POST /internal/admin/clients/{clientId}/keys`. The returned `apiKey` is shown only
once. Send it as `X-API-Key`; never place it in a query string or log.

Browser login starts at `http://localhost:8090/oauth2/authorization/keycloak`. Session-authenticated
POST/PATCH requests must first obtain `/auth/csrf` and return the token in `X-XSRF-TOKEN`.

The gateway intentionally returns `404` for `/internal/admin/**`, `/oauth2/**` and `/auth/**` because
those endpoints are no longer part of the public data plane.

## Failure behavior

- Invalid or missing credentials return `401`; insufficient scopes return `403`.
- Exceeded HTTP/handshake limits return `429` with `RateLimit-*` and `Retry-After` headers.
- Redis failure returns `503` before new traffic is proxied.
- Active WebSockets close with `1008` for a message-policy violation and `1013` for Redis failure.
