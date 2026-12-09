# RedisX architecture

## Runtime components

1. **TCP listener** accepts clients on port 6380. `ClientHandler` repeatedly reads RESP2 array-of-bulk-strings requests and writes encoded responses.
2. **CommandExecutor** validates argument counts and dispatches the supported command subset.
3. **RedisStore** owns the concurrent keyspace, type checks, expiration metadata and data-structure operations.
4. **Snapshot persistence** serializes the keyspace to a JSON dump using a temporary file and atomic replacement where supported.
5. **Spring Boot REST API** exposes string-key CRUD, metadata, metrics and a command execution endpoint. The Spring application creates one store bean shared with the TCP listener.
6. **React dashboard** calls the REST API through Vite's `/api` proxy and displays key metadata, commands and process metrics.
7. **Optional Oracle audit profile** stores REST command audit metadata only. It does not replace the RedisX keyspace.

## Keyspace model

Each key stores a type (`string`, `list`, `hash`, `set`, or `zset`), a Jackson JSON value node and an absolute expiration timestamp in milliseconds. A zero timestamp means no expiration. Expired keys are lazily removed when accessed or during keyspace-size/snapshot operations.

## Concurrency

Store operations are synchronized to keep type/value/expiration mutations and snapshot writes consistent. The keyspace is backed by a concurrent map. This favors straightforward correctness for a teaching project; serializing writes to a full JSON snapshot is not suitable for high write throughput.

## Persistence failure behavior

A valid version-1 dump is loaded at startup. Expired keys are purged. If the dump is invalid or uses an unsupported version, RedisX moves it to a timestamped `.corrupt-*` sibling file, logs a warning and starts with an empty keyspace. Review the preserved file before deleting it.
