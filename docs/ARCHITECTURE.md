# RedisX architecture

## Runtime components

1. **TCP listener** accepts clients on port 6380. `ClientHandler` reads RESP2 array-of-bulk-strings requests and writes RESP2 responses.
2. **CommandExecutor** validates arguments and dispatches the supported command subset, including string/key, collection, Pub/Sub, transaction, and authentication commands where enabled.
3. **RedisStore** owns the shared keyspace, type checks, expiration metadata, version tracking, and data-structure operations.
4. **Snapshot persistence** serializes the keyspace to a JSON dump using a temporary file and atomic replacement where supported.
5. **Spring Boot REST API** exposes key CRUD, metadata, metrics, and command execution. The Spring application creates one store bean shared with the TCP listener.
6. **React dashboard** calls the REST API through Vite's `/api` proxy and displays key metadata, commands, and process metrics.
7. **Optional Oracle integration** provides the user store for authentication and command-audit metadata. Oracle does not replace the RedisX keyspace.

## Keyspace model

Each key stores a type (`string`, `list`, `hash`, `set`, or `zset`), a Jackson JSON value node, and an absolute expiration timestamp in milliseconds. A zero timestamp means no expiration. Expired keys are lazily removed when accessed or during keyspace-size/snapshot operations.

## Concurrency and transactions

Store operations are synchronized to keep type/value/expiration mutations and snapshot writes consistent. The keyspace is backed by a concurrent map. `WATCH` tracks key versions and `EXEC` checks watched-key changes before executing a queued transaction. This is a teaching-project implementation, not a claim of full Redis transaction compatibility.

## Persistence behavior

A valid version-1 dump is loaded at startup. Expired keys are purged. If the dump is invalid or uses an unsupported version, RedisX moves it to a timestamped `.corrupt-*` sibling file, logs a warning, and starts with an empty keyspace. Review the preserved file before deleting it.

## Security profiles

- **Standalone profile:** REST `/api/**` endpoints are permitted without JWT authentication; TCP `AUTH` is unsupported.
- **Oracle profile:** registration and login use the Oracle `REDISX_USERS` table and issue JWTs for protected REST endpoints. TCP `AUTH` uses the same Oracle-backed user records. `FLUSHDB` requires the ADMIN role.
- The Oracle profile also supports optional command-name auditing for `POST /api/commands`; command arguments and stored values are not recorded by that audit feature.

## Performance scope

The store synchronizes operations and persists snapshots to JSON. This favors understandable consistency for an educational project; it is not designed or benchmarked here as a high-throughput production Redis replacement.
