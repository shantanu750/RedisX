# Optional Oracle integration

RedisX keeps its primary keyspace in its Java data engine and local JSON snapshot. Oracle is a supporting integration for authentication and optional audit metadata; it is not the RedisX key-value store.

## Configuration

Enable the Spring profile `oracle` and provide these environment variables:
- `ORACLE_JDBC_URL` (example: `jdbc:oracle:thin:@//localhost:1521/XEPDB1`)
- `ORACLE_USERNAME`
- `ORACLE_PASSWORD`
- `REDISX_JWT_SECRET` (Base64-encoded secret with at least 32 decoded bytes)

Never commit real credentials or JWT secrets. Use environment variables or a local secret manager.

## User authentication schema

The Oracle authentication profile requires the `REDISX_USERS` table. The application uses this table for registration, login, JWT identity claims, and TCP authentication.

Before starting RedisX with the `oracle` profile, connect to the Oracle schema configured by `ORACLE_USERNAME` and run:

`database/oracle/001_create_redisx_users.sql`

Run the script as the application schema owner. It creates the table and case-insensitive unique indexes for usernames and email addresses.

New registrations are assigned the `USER` role by the application. Do not grant ordinary users the `ADMIN` role. Provision an administrator through a separately controlled database-administration procedure.

## REST and TCP authentication

- `POST /api/auth/register` and `POST /api/auth/login` are public authentication endpoints.
- Login returns a JWT access token. Protected `/api/**` endpoints require a valid bearer token in the Oracle profile.
- TCP clients authenticate with `AUTH username password` against the same Oracle-backed user records.
- `FLUSHDB` is restricted to users with the ADMIN role in the Oracle profile.
- In the standalone profile, REST `/api/**` endpoints are permitted without JWT authentication and TCP `AUTH` is unsupported.

## Command auditing

The Oracle profile creates `REDISX_AUDIT` if absent and records command names submitted to `POST /api/commands`; it does not record command arguments or stored values. Audit write failures are logged and do not change the command response. The user table is provisioned separately by the SQL script above.

The Oracle integration requires network access to an Oracle Database and valid credentials. Oracle-specific behavior is not exercised by the default test suite unless an Oracle-backed test environment is configured.
