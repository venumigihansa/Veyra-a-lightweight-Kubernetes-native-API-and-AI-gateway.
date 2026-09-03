# Gihansa Gateway

A Java 25, Spring WebFlux API and OpenAI gateway split into a request-serving data plane and a versioned
management control plane.

## Modules

- `gateway`: HTTP/WebSocket proxy, policies, load balancing, reliability and LLM traffic.
- `control-plane`: Keycloak-protected administration, API clients and signed configuration snapshots.
- `admin-ui`: React control-plane interface.
- `services`: local Orders and Products test backends.
- `deploy/helm`: Kubernetes platform release.
- `infrastructure`: Terraform for AWS networking and EKS.

## Local verification

```bash
cp .env.example .env
docker compose -f deploy/local/compose.yml up -d
./mvnw clean verify
npm --prefix admin-ui ci
npm --prefix admin-ui test
npm --prefix admin-ui run build
```

Run the services, Control Plane and gateway in separate terminals using the Maven wrapper. Run the Admin UI
with `npm --prefix admin-ui run dev`. Static YAML is the local fallback; enable signed dynamic snapshots with
`GATEWAY_CONTROL_PLANE_ENABLED=true` after the Control Plane has started.

Production deployment and incident procedures are documented in `docs/operations.md`.
