# RedisX command reference

RedisX accepts RESP2 arrays of bulk strings over TCP on port `6380`. The command syntax below describes the implemented subset, not the complete Redis command surface. Responses use RESP2 types.

## Strings and key management

| Command | Form | Behavior |
|---|---|---|
| PING | `PING [message]` | Returns PONG or echoes the message. |
| SET | `SET key value [EX seconds]` | Stores a string; optional expiry must be a positive number of seconds. |
| GET | `GET key` | Returns the string or a null bulk string. |
| GETSET | `GETSET key value` | Replaces a string and returns its previous value. |
| MSET | `MSET key value [key value ...]` | Stores multiple string pairs. |
| MGET | `MGET key [key ...]` | Returns values in key order. |
| TYPE | `TYPE key` | Returns the stored data type. |
| STRLEN | `STRLEN key` | Returns string length. |
| APPEND | `APPEND key value` | Appends to a string and returns its new length. |
| INCR / DECR | `INCR key` / `DECR key` | Increments or decrements an integer string. |
| DEL | `DEL key [key ...]` | Returns the number of removed keys. |
| EXISTS | `EXISTS key [key ...]` | Returns the number of existing keys. |
| RENAME | `RENAME key newkey` | Renames an existing key. |
| RENAMENX | `RENAMENX key newkey` | Renames only when the destination does not exist. |
| KEYS | `KEYS pattern` | Returns keys matching the supported pattern. |
| EXPIRE | `EXPIRE key seconds` | Sets expiry; zero or negative seconds delete an existing key. |
| TTL | `TTL key` | `-2` missing, `-1` persistent, otherwise remaining whole seconds. |
| PERSIST | `PERSIST key` | Removes expiry from an existing expiring key. |
| DBSIZE | `DBSIZE` | Returns the number of live keys across data types. |
| FLUSHDB | `FLUSHDB` | Clears the keyspace; requires ADMIN in the Oracle profile. |

## Lists

| Command | Form | Behavior |
|---|---|---|
| LPUSH / RPUSH | `LPUSH key value [value ...]` / `RPUSH key value [value ...]` | Inserts values at the left or right and returns list length. |
| LPOP / RPOP | `LPOP key` / `RPOP key` | Removes and returns one value from the left or right. |
| LRANGE | `LRANGE key start stop` | Returns an inclusive range; negative indexes count from the tail. |
| LLEN | `LLEN key` | Returns list length. |

## Hashes

| Command | Form | Behavior |
|---|---|---|
| HSET | `HSET key field value [field value ...]` | Sets fields and returns the number of newly added fields. |
| HGET | `HGET key field` | Returns a field value or null. |
| HGETALL | `HGETALL key` | Returns alternating field/value strings in a RESP array. |

## Sets

| Command | Form | Behavior |
|---|---|---|
| SADD | `SADD key member [member ...]` | Adds members and returns the number newly added. |
| SREM | `SREM key member [member ...]` | Removes members and returns the number removed. |
| SCARD | `SCARD key` | Returns set cardinality. |
| SMEMBERS | `SMEMBERS key` | Returns members as a RESP array. |

## Sorted sets

| Command | Form | Behavior |
|---|---|---|
| ZADD | `ZADD key score member [score member ...]` | Adds or updates score/member pairs; returns newly added member count. |
| ZRANGE | `ZRANGE key start stop` | Returns members ordered by score, then member name; indexes are inclusive. |
| ZCARD | `ZCARD key` | Returns sorted-set cardinality. |

## Pub/Sub, transactions, and authentication

| Command | Form | Behavior |
|---|---|---|
| PUBLISH | `PUBLISH channel message` | Publishes a message to current subscribers. |
| SUBSCRIBE | `SUBSCRIBE channel [channel ...]` | Subscribes a TCP client to channels. |
| UNSUBSCRIBE | `UNSUBSCRIBE [channel ...]` | Removes subscriptions from a TCP client. |
| WATCH | `WATCH key [key ...]` | Watches keys for changes before transaction execution. |
| UNWATCH | `UNWATCH` | Clears watched keys. |
| MULTI | `MULTI` | Starts a transaction queue. |
| DISCARD | `DISCARD` | Discards the active transaction queue. |
| EXEC | `EXEC` | Executes a queued transaction unless a watched key changed. |
| AUTH | `AUTH username password` | Authenticates a TCP client when the Oracle profile is enabled. |

## Important limitations

- A key holds one data type at a time. Accessing it through an incompatible type command returns `WRONGTYPE`.
- `SET` supports only the basic form and `EX seconds`; options such as `NX` and `XX` are not implemented.
- List, hash, set, and sorted-set commands implement subsets only. Options such as `WITHSCORES`, `COUNT`, blocking list operations, and set algebra are not implemented.
- Pub/Sub is connection-oriented and available to TCP clients; subscription commands cannot be queued inside `MULTI`.
- `WATCH`/`UNWATCH` are not allowed inside `MULTI`. `AUTH` is not allowed inside `MULTI`.
- `AUTH` depends on the Oracle user store. In the standalone profile, TCP authentication is unsupported.
- In the Oracle profile, `FLUSHDB` is restricted to users with the ADMIN role.
