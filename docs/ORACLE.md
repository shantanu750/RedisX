# Optional Oracle audit integration

RedisX intentionally keeps its primary keyspace in its Java data engine and local JSON snapshot. Oracle is an optional supporting integration for audit metadata, not a replacement key-value store.

Enable the Spring profile `oracle` and provide:
- `ORACLE_JDBC_URL` (example: `jdbc:oracle:thin:@//localhost:1521/XEPDB1`)
- `ORACLE_USERNAME`
- `ORACLE_PASSWORD`

The profile creates `REDISX_AUDIT` if absent and records command names submitted to `POST /api/commands` (not the command arguments or stored values). Audit write failures are logged and do not change the command response. The Oracle profile requires network access to an Oracle Database and valid credentials; it is not exercised by the default test suite.

Never commit real credentials. Use environment variables or a local secret manager.
