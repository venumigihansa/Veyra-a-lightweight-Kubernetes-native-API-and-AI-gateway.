# Local verification — 2026-09-10

## Completed evidence

- Official Gateway API **v1.5.0 Standard HTTP core** suite: **PASS**, 33 core test groups. Requested features were `Gateway,HTTPRoute,ReferenceGrant`; no mandatory tests were excluded. Unsupported extended/GAMMA/other-protocol cases were skipped by the official runner according to that feature selection.
- A fresh rerun after listener/snapshot hardening also passed. The tests created their own independent echo backends and exercised HTTP, HTTPS, hostname/path/header matching, weighted backends, references/grants, listener updates and status behavior.
- Dedicated Kind cluster: `minigateway-integration`; two controller replicas and two proxy replicas per Gateway. Existing unrelated Kind clusters were not changed.
- Outage smoke test: installed proxies kept routing with both controllers stopped; a replacement proxy remained unready without an initial snapshot; it recovered after controllers restarted.
- Maven tests run with Docker available, including PostgreSQL/Redis integration tests, snapshot validation, ownership/restart-safe revision tests, namespace/stale-edit tests, TLS certificate rotation and CSRF contract tests.
- Admin UI production build and five Vitest tests pass. Two read-only migration-export tests pass. Helm lint/render and `git diff --check` pass.

## Exact conformance artifacts

Official suite source commit: `3797b631d20f9ff4e2b4571f62d91d84a1fbdf5a`.

Fresh-run container image IDs:

```text
minigateway-controller:integration7
sha256:aad1229d84f032d3c5276739d39b3289b6b31e60695831dc9d3262a74a5ec983

minigateway-proxy:integration7
sha256:5fa06ee82081a75d5f09361c23f7d0697d8b9ee2f878db1bb157363b9e746009
```

Complete local log: `/tmp/minigateway-integration.yzPpSj/conformance-final.log`.
Log SHA-256: `cbde71ac70664c7c53b73ca37abb42b80022ac8f98c4e8f084245ac8e6a8d7e6`.
The earlier successful fixed-image run is also retained as `conformance-r2.log` in that directory. An initial diagnostic run failed and led to the Host-header, headless-port and status corrections; it is not counted as successful evidence.

This records tests of these artifacts, not an upstream conformance submission or a guarantee for future builds. Final admin-login/CSRF and controller error-reporting edits were additionally covered by local tests; rerun conformance when promoting release artifacts.

## Remaining release acceptance / explicit limits

- Full browser-driven Keycloak login, UI creation and rollout through the external HTTPS hostname still require an end-to-end run with that configured identity provider and admin backend. CSRF/API unit tests are not a replacement for this.
- NetworkPolicy enforcement needs a enforcing CNI test. Default Kind networking does not prove egress isolation. API endpoint CIDRs and customer backend CIDRs must be configured per cluster.
- ALB/NLB exposure and EKS readiness are **not verified** by these Kind results. No AWS resources were provisioned during this work.
- Full Kubernetes API outage, certificate-reference revocation during active connections, and pod-termination tests with sustained HTTP/WebSocket load still require release failure-test runs. Controller outage and certificate-rotation checks cover only their stated scenarios.
- Changing an already-bound physical port from HTTP to HTTPS requires a new port at present; listener additions/removals and certificate rotation are supported. Headless named ports that resolve to mixed endpoint port numbers fail closed.
- Internal TLS plus projected-token authentication is implemented. Per-Gateway asymmetric signing, full multi-tenant isolation, a generic plugin system, and external LLM-provider Kubernetes resources are not added.

The local test cluster and its test-only fixtures are left available for inspection. They are not production installations. No Git commit or push was performed by this continuation.
