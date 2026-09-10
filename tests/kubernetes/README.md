# Isolated Kubernetes verification

Use a **dedicated disposable Kind cluster**. Never run the conformance Job against a customer cluster: its test-only ServiceAccount has cluster-admin, and the official suite creates/deletes test namespaces, Services, Secrets and Gateways. Do not include `conformance-job.yaml` in the product Helm installation.

Install Gateway API v1.5.0 Standard, cert-manager, the MiniGatewayPolicy CRD and the controller chart resources. Provide a test-only proxy runtime Secret and internal CA. Use two controller replicas and two proxies per Gateway. Pass an explicit `--kubeconfig` to every kubectl invocation so no existing cluster context is changed. The official suite supplies independent echo backends; MiniGateway must not own them.

For fast local images after a Maven package:

```bash
./mvnw -pl controller,gateway -am package -DskipTests
docker build -f tests/kubernetes/Runtime.Dockerfile --build-arg MODULE=controller -t minigateway-controller:integration .
docker build -f tests/kubernetes/Runtime.Dockerfile --build-arg MODULE=gateway -t minigateway-proxy:integration .
kind load docker-image minigateway-controller:integration minigateway-proxy:integration --name YOUR_TEST_CLUSTER
```

These runtime Dockerfiles are test helpers. Product images use the reproducible multi-stage Dockerfiles in each module.

## Official suite

Clone `https://github.com/kubernetes-sigs/gateway-api` at tag `v1.5.0` (commit `3797b631d20f9ff4e2b4571f62d91d84a1fbdf5a`). In that checkout, compile its unmodified conformance binary for the Kind node architecture:

```bash
GOOS=linux GOARCH=arm64 CGO_ENABLED=0 go test -c -o conformance.test ./conformance
```

Use `amd64` instead on an x86 cluster. Package that binary as `/conformance.test` with that path as the image entrypoint, tag `minigateway-conformance:v1.5.0`, and load it into the dedicated cluster. Apply `conformance-job.yaml` using its explicit kubeconfig.

The Job requests `Gateway,HTTPRoute,ReferenceGrant`, the HTTP core scope, without skipping mandatory tests. The official runner reports unsupported extended features as skipped; that is different from manually skipping required tests. Preserve complete logs, exact source revision and image digests for every run. A diagnostic run during image changes is not release conformance evidence; run again with fixed images.

## Additional acceptance checks

Official HTTP core tests do not cover all product promises. Separately verify authenticated admin UI login/CSRF, namespace authorization, API-key and Redis policies, invalid signatures and rollback rejection, controller/API outages, leader failover, TLS rotation, active WebSocket draining, and customer-network egress under a NetworkPolicy-enforcing CNI. Kind's default networking alone is not proof of NetworkPolicy enforcement. ALB/NLB and EKS require a separate AWS test environment.

Keep test Secrets and tokens out of captured logs and Git. Removing the dedicated Kind cluster removes its test data; do not delete unrelated clusters or customer namespaces.
