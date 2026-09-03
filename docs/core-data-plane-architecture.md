# Core data-plane architecture

The gateway runtime separates the public API from the concrete machines that serve it.

```text
Listener -> Route -> Service -> Upstream -> Target
                    |                    |
                    |                    +-- weighted target selection
                    +-- timeouts
```

- A **listener** identifies the port, hostnames and protocols accepted by the gateway.
- A **route** matches a request and links it to a logical service.
- A **service** owns proxy behavior such as connection and response timeouts.
- An **upstream** is a load-balanced group.
- A **target** is one configured HTTP or WebSocket destination in that group.

`GatewayProperties` binds the startup YAML. `GatewayConfigurationCompiler` validates references and
produces an immutable `GatewayConfigurationSnapshot`. `ConfigurationSnapshotStore` exposes the current
snapshot atomically. A request captures that snapshot once, so a future configuration update cannot
mix old and new entities during the same request.

## Request path

```text
Classify request
  -> resolve listener
  -> resolve route/service/upstream
  -> execute ordered security and traffic policies
  -> select an enabled target
  -> construct the upstream URI
  -> stream through the HTTP or WebSocket proxy
```

Authentication and traffic configuration are named policies attached globally, to a service or to a
route. Route authentication overrides service and global authentication. Every applicable traffic
policy must allow the request. The current built-in policy phases leave stable extension points for
transformations and telemetry without loading third-party code into the request path.

Only weighted round-robin is supported in this phase. Health checking, retries, circuit breakers,
multiple physical listeners, gateway-managed TLS and control-plane snapshot delivery are intentionally
deferred. Unsupported configuration fails startup validation instead of being ignored.
