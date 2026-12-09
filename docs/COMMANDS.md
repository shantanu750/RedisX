# RedisX command reference

All TCP requests use RESP2 arrays of bulk strings. Examples below use Redis command syntax; the server implements only the listed forms.

| Command | Form | Result |
|---|---|---|
| PING | `PING [message]` | PONG or echoed bulk string |
| SET | `SET key value [EX seconds]` | Stores a string |
| GET | `GET key` | String or null bulk string |
| DEL | `DEL key [key ...]` | Number of removed keys |
| EXISTS | `EXISTS key [key ...]` | Number of existing keys |
| EXPIRE | `EXPIRE key seconds` | 1 if key existed; non-positive seconds delete it |
| TTL | `TTL key` | -2 missing, -1 persistent, otherwise remaining seconds |
| PERSIST | `PERSIST key` | Removes key expiration |
| DBSIZE | `DBSIZE` | Number of live keys of all types |
| FLUSHDB | `FLUSHDB` | Clears all keys |
| LPUSH/RPUSH | `LPUSH key value [value ...]` | Inserts list values and returns length |
| LPOP/RPOP | `LPOP key` / `RPOP key` | Removes and returns one list element |
| LRANGE | `LRANGE key start stop` | Inclusive range; negative indexes count from tail |
| HSET | `HSET key field value [field value ...]` | Number of newly added fields |
| HGET | `HGET key field` | Field value or null |
| HGETALL | `HGETALL key` | RESP array of alternating field/value strings |
| SADD | `SADD key member [member ...]` | Number of newly added members |
| SREM | `SREM key member [member ...]` | Number of removed members |
| SMEMBERS | `SMEMBERS key` | Members as a RESP array |
| ZADD | `ZADD key score member [score member ...]` | Number of newly added members |
| ZRANGE | `ZRANGE key start stop` | Members ordered by score, then member name |

A key can hold one data type at a time. A command that accesses it as another type returns a `WRONGTYPE` error. List/hash/set/sorted-set operations currently do not support all Redis options (for example `WITHSCORES`, `NX`, `XX`, `COUNT`, blocking list operations, or set algebra).
