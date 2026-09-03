# Gateway operations

## Release flow

1. Run `./mvnw clean verify` and `npm --prefix admin-ui run build`.
2. Build immutable gateway, control-plane and admin-ui images tagged with the Git commit SHA.
3. Run `terraform plan` for the target environment and review every replacement.
4. Upgrade the Helm release using image digests, then wait for all readiness probes.
5. Publish configuration only after the new data-plane version is healthy.

## Configuration rollback

Use the Control Plane version history to select a known-good version and invoke its rollback action.
Rollback creates a new version; it never edits history. Confirm `gateway.configuration.version` advances on
every replica within ten seconds. If the Control Plane is unavailable, gateways continue serving the last
valid in-memory snapshot.

## Credential rotation

Create a second API key, deploy it to the consumer, verify traffic, then revoke the old key. Rotate the
snapshot-signing secret by temporarily accepting old and new secrets during a maintenance release. OpenAI,
Keycloak and database credentials are sourced from AWS Secrets Manager through External Secrets.

## Backup and recovery

CloudNativePG writes scheduled PostgreSQL backups to the encrypted S3 backup bucket. Perform a restore into
a separate cluster monthly, verify Flyway history and publish a test snapshot. Redis is disposable for rate
limits and leases; loss of Redis fails new protected traffic closed until Redis recovers.

## Incident checks

- Check readiness, snapshot age and snapshot refresh failures.
- Check target health and circuit-breaker state before restarting pods.
- Compare `X-Request-Id` across gateway and upstream structured logs.
- Roll configuration back before rolling application images back when an incident follows a publication.

Initial objectives: 99.9% monthly gateway availability, p95 added gateway latency below 25 ms excluding
upstream time, and published configuration visible on healthy replicas within ten seconds.
