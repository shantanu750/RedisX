# RedisX roadmap and implemented scope

## Included in this package
- RESP2 TCP server and shared REST/TCP keyspace.
- String, list, hash, set, and sorted-set command subsets.
- TTL, expiration, and lazy cleanup.
- Local JSON snapshot persistence and restart loading.
- React key explorer, command console, and process metrics.
- Docker Compose, CI workflow, tests, and project documentation.
- Pub/Sub commands for connected TCP clients.
- WATCH/MULTI/EXEC transaction subset with watched-key change detection.
- Optional Oracle profile with user registration/login, JWT-protected REST routes, TCP AUTH, and role-restricted FLUSHDB.
- Optional Oracle command-name auditing.

## Future work (not implemented / not claimed as complete)
- Full Redis command and protocol compatibility, including RESP3.
- Replication, replication IDs/offsets, full synchronization, and reconnect handling.
- Cluster/sharding, slot routing, failover, and distributed consistency.
- Memory-aware eviction policies and accurate per-key memory accounting.
- Lua scripting, streams, complete Pub/Sub semantics, and full transaction compatibility.
- Fine-grained ACLs, TLS, and broader production security hardening.
- Append-only persistence, checksums, and expanded crash-recovery testing.
- Sustained load, endurance, and capacity benchmarking.

These are intentionally listed as future work rather than represented as completed features. RedisX should be demonstrated with its implemented subset, architecture, limitations, and actual test evidence.
