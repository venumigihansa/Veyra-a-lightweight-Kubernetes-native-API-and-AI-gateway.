#!/usr/bin/env bash
# Destructive ONLY to MiniGateway test Pods in the explicitly named disposable cluster.
set -euo pipefail
task_kubeconfig=${1:?Pass the dedicated Kind kubeconfig}
kc() { kubectl --kubeconfig "$task_kubeconfig" -n minigateway "$@"; }
test "$(kc config current-context)" = "kind-minigateway-integration" || { echo 'Refusing to run outside kind-minigateway-integration'; exit 2; }
task_gateway_uid=$(kc get gateway public-api -o jsonpath='{.metadata.uid}')
task_selector="minigateway.io/gateway-uid=$task_gateway_uid"
kc wait --for=condition=Ready pod -l "$task_selector" --timeout=60s >/dev/null
task_keeper=$(kc get pods -l "$task_selector" -o jsonpath='{.items[0].metadata.name}')
task_victim=$(kc get pods -l "$task_selector" -o jsonpath='{.items[1].metadata.name}')
test -n "$task_keeper" && test -n "$task_victim"
request() { kc exec "$task_keeper" -- wget -qO- http://127.0.0.1:8080/smoke | jq -e '.path == "/smoke" and .namespace == "minigateway"' >/dev/null; }
request
trap 'kc scale deployment/minigateway-controller --replicas=2 >/dev/null' EXIT
kc scale deployment/minigateway-controller --replicas=0 >/dev/null
kc wait --for=delete pod -l app=minigateway-controller --timeout=60s >/dev/null
request
echo 'PASS: installed proxy routes remain available with both controllers stopped'
kc delete pod "$task_victim" --wait=true --timeout=60s >/dev/null
sleep 5
task_new=$(kc get pods -l "$task_selector" -o json | jq -r --arg keep "$task_keeper" '.items[] | select(.metadata.name != $keep and .metadata.deletionTimestamp == null) | .metadata.name' | head -n 1)
test -n "$task_new"
test "$(kc get pod "$task_new" -o jsonpath='{.status.conditions[?(@.type=="Ready")].status}')" != 'True'
request
echo 'PASS: a replacement proxy remains unready without its initial authenticated snapshot'
kc scale deployment/minigateway-controller --replicas=2 >/dev/null
kc rollout status deployment/minigateway-controller --timeout=90s >/dev/null
kc wait --for=condition=Ready pod -l "$task_selector" --timeout=90s >/dev/null
request
echo 'PASS: replacement proxy recovers after controller restart'
