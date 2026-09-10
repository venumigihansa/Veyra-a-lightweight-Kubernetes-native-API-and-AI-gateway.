# MiniGateway Kubernetes integration

## Ownership and configuration

`controller/` is a separate Spring Boot process running as ordinary namespace Pods, not inside the Kubernetes control-plane node. It watches Gateway API resources and `MiniGatewayPolicy`, translates them using `gateway-core/`, and provisions two proxy replicas for each supported Gateway. Existing customer Services and Deployments are never created or changed by this controller.

The admin backend writes Kubernetes objects with namespace-scoped RBAC. `kubectl`, Helm and GitOps write the same objects. PostgreSQL route history is retained but route-publication writes are disabled in Kubernetes mode. API clients, keys, sessions and client-specific limits remain in their existing stores.

Each Gateway UID owns its Deployment, ClusterIP Service, ServiceAccount, PDB, certificates, runtime Secret copies and snapshot ConfigMap. Deleting the Gateway lets Kubernetes garbage collection remove those owned objects. The controller refuses to adopt objects with an unrelated owner. Do not manually edit its generated workloads.

## Prerequisites

- Gateway API **v1.5.0 Standard** CRDs, installed separately by the cluster administrator. The controller checks their bundle/channel annotations at startup.
- cert-manager; use an existing issuer or the chart's private CA issuer. Controller TLS trust is mounted independently from snapshots.
- Published controller, gateway, control-plane and admin-ui images. Pin immutable image tags/digests for releases.
- PostgreSQL, Redis and Keycloak required by the existing security functionality. The umbrella chart retains the pre-existing CNPG/External Secrets/dependency integration; install those operators and configure their credentials before installing the full platform.
- Explicit `kubernetes.network.apiServerCidrs` covering the Kubernetes API endpoints as seen by the CNI, and `backendCidrs` covering allowed backend/Redis/database/identity-provider destinations. Account for pre/post-DNAT behavior of your CNI. The chart refuses an empty API egress allowlist instead of installing a controller that cannot reach Kubernetes.
- An explicit list of existing `kubernetes.adminNamespaces`. Helm creates Roles there, not the namespaces or customer applications.

Controller installation requires cluster-scoped RBAC and CRD installation privileges. Proxy ServiceAccounts have no general Kubernetes API permissions. Their projected, short-lived token has audience `minigateway-controller`; the controller uses TokenReview and bound Pod UID checks to restrict snapshot access to that Pod's Gateway.

Create the Secret named by `kubernetes.controller.runtimeSecret` in the installation namespace. Its keys are **environment variable names**, not the older umbrella chart's hyphenated secret keys. Provide at least:

```text
GATEWAY_SNAPSHOT_SECRET                  # cryptographically random, at least 32 characters
GATEWAY_SECURITY_ENABLED=true
GATEWAY_API_KEY_PEPPER
GATEWAY_SECURITY_ISSUER_URI              # exact publicly issued token issuer
SPRING_SECURITY_OAUTH2_RESOURCESERVER_JWT_ISSUER_URI
SPRING_R2DBC_URL                        # namespace-qualified database DNS
SPRING_R2DBC_USERNAME
SPRING_R2DBC_PASSWORD
SPRING_DATA_REDIS_HOST                  # namespace-qualified DNS
SPRING_DATA_REDIS_PASSWORD
```

Use your secret manager, not committed literal values. The controller copies this dedicated proxy runtime Secret to owned proxy workloads, so it must **not** contain Keycloak administrator credentials or unrelated application secrets. The signing secret and certificate private keys never appear in snapshot ConfigMaps. HMAC signing means proxies share verification/signing material: an asymmetric signing protocol would provide stronger isolation against a compromised proxy and is not implemented here.

For the admin backend, configure the confidential Keycloak `gateway-browser` client with the exact redirect URI `https://<admin-host>/login/oauth2/code/keycloak`. The Kubernetes profile requires `CONTROL_PLANE_PUBLIC_URL`, `CONTROL_PLANE_ISSUER_URI` and `KEYCLOAK_CLIENT_SECRET`; Helm sets the two URLs from `global.domain`. It uses an explicit callback URL instead of trusting incoming forwarded headers. Login returns to `/admin/`; cookies remain Secure and HttpOnly, with CSRF required for session-authenticated changes.

## Connect an existing Service

Apply `tests/kubernetes/examples/customer-route.yaml` after replacing its namespace, Service name and Service port. It creates only a Gateway, HTTPRoute and authentication policy. For a Service in a different namespace, create a narrowly scoped ReferenceGrant in that Service's namespace; the supplied example keeps route and backend together.

The Gateway API backend port is a **Service port**, not a container port. For ordinary ClusterIP Services, the proxy connects to `service.namespace.svc.cluster.local:servicePort`; Kubernetes selects Pods. For headless Services, DNS returns endpoint addresses directly, so translation uses the endpoint/target port. Headless named ports with differing endpoint port numbers cannot be represented by a single DNS destination and fail closed.

Watch `kubectl describe gateway` and `kubectl describe httproute`. `Accepted` describes configuration acceptance; `ResolvedRefs` describes references/permissions; `Programmed` becomes true only when ready proxy replicas acknowledge the current revision. Invalid weighted backend allocations return errors rather than moving their weight to healthy backends.

## Exposure through ALB or NLB

Gateway API is the configuration API. ALB/NLB is the externally reachable load balancer; these are complementary. The AWS Load Balancer Controller and its IAM permissions remain cluster prerequisites.

The generated Service name is `mg-<Gateway UID>`. Obtain it with:

```bash
kubectl -n apps get gateway public-api -o jsonpath='{.metadata.uid}'
```

For ALB, create an Ingress in that Gateway's namespace referencing its generated ClusterIP Service and listener Service port. Choose `alb` as ingressClassName and configure ACM/listeners/target-type according to your cluster's AWS controller. The ALB can terminate TLS and send HTTP to MiniGateway. Do not expose controller port 9443 or management port 9091 publicly.

For NLB, create a **separate installer-owned LoadBalancer Service** whose selector is `minigateway.io/gateway-uid: <UID>` and whose targetPort is the generated Service's targetPort. Use the AWS controller's supported `loadBalancerClass` and annotations. This avoids fighting the controller over its ClusterIP Service. An HTTPS Gateway listener terminates TLS in MiniGateway; NLB TCP pass-through preserves that handshake. A replacement Gateway has a new UID, so installer-owned exposure must be updated. These exposure paths require separate AWS smoke tests; Kind does not validate AWS behavior.

## Snapshot and failure behavior

The controller persists monotonically increasing revisions with optimistic concurrency. Both synchronized controller replicas can serve signed snapshots; only the elected leader reconciles managed resources. Proxies poll over TLS every five seconds with ETags. They verify Gateway UID, version, checksum and HMAC, compile locally, then atomically install a runtime snapshot. New proxies remain unready until a valid installation. Invalid updates or outages preserve the last valid state; observed route deletions, revoked grants and invalid required policies remove/block access in subsequent snapshots.

TLS certificate bytes are projected separately. Certificate refresh uses the Kubernetes Secret projection's atomic symlink so a key/certificate pair comes from the same revision. New TLS handshakes use refreshed certificates. Existing requests retain their captured routing configuration.

The maximum serialized snapshot is 512 KiB. Oversize publication fails rather than truncating. This limit and the simple global reconciliation queue intentionally bound this implementation to small installations; do not claim large-cluster scaling from the current tests.

## Migration and rollback

Export the old configuration **document** (not credentials) and create a target map such as `{"orders-1":{"service":"orders","port":8080}}`. Then run:

```bash
node tests/kubernetes/export-legacy.mjs configuration.json targets.json apps public-api
```

The command never writes to Kubernetes or PostgreSQL. It emits a Kubernetes JSON List only when conversion is supported. Numeric priority, custom limits/timeouts/header restrictions, unmapped localhost targets, incompatible base paths and policy combinations produce explicit errors and no output; resolve these intentionally before rerunning. Review output and use Kubernetes server-side dry run before applying. Do not pipe an unreviewed export straight to `kubectl apply`.

Kubernetes-mode rollback restores previous resource specifications through the owning UI/GitOps source. Do not roll back controller snapshot revision numbers manually. Keep database configuration history read-only for reference. Standalone local YAML/LLM mode remains available; external LLM provider resources are not introduced by this integration.

## Verification and limits

```bash
./mvnw clean verify
cd admin-ui && npm run build && npm test
node --test tests/kubernetes/export-legacy.test.mjs
```

Run the export test from the repository root. See `tests/kubernetes/README.md` for the separate official conformance test. Application unit/integration tests, official conformance, failure tests and AWS smoke tests are distinct evidence. Do not describe this implementation as conformant or EKS-ready merely because Maven passes.
