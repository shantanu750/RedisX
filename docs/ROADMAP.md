# RedisX roadmap and honest scope

## Included in this package
- RESP2 TCP server and shared REST/TCP store.
- String, list, hash, set and sorted-set command subsets.
- TTL and lazy expiration.
- Local JSON snapshot persistence and restart loading.
- React key explorer, command console and process metrics.
- Docker Compose, CI workflow, tests and documentation.
- Optional Oracle command-audit profile.

## Future work (not implemented in this package)
- Replication with replication IDs, offsets, full synchronization and reconnect handling.
- Cluster/sharding, slot routing, failover and distributed consistency.
- Memory-aware eviction policies and accurate per-key memory accounting.
- Pub/Sub, transactions, Lua scripting, streams and RESP3.
- Authentication, ACLs, TLS, rate limits and hardened production operations.
- More efficient append-only persistence, checksums and crash-recovery tests.

These are intentionally listed as future work rather than represented as completed features. RedisX is a strong educational project when its implemented subset, architecture, limitations and tests are demonstrated accurately.
