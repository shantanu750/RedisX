# RedisX

RedisX is an educational Redis-inspired in-memory key-value database built with Java, Spring Boot, RESP2 TCP, and React.

## Technology Stack
- Java 21
- Spring Boot 4.2.0
- Maven
- React 19 and Vite
- Oracle Database integration
- Docker Compose

## Features
- Shared keyspace across TCP and REST clients
- String, list, hash, set, and sorted-set data types
- Key expiration and TTL operations
- JSON snapshot persistence
- REST key management, statistics, and metrics
- Oracle-profile JWT authentication for REST APIs
- Oracle-backed TCP authentication
- React dashboard and command console
- Optional Oracle command auditing

RedisX implements a subset of Redis behavior and is not a drop-in Redis replacement.

## Services
| Service | Port |
|---|---:|
| REST API | 8080 |
| RESP2 TCP | 6380 |
| Dashboard | 5173 |

## Local Development
Backend: `mvn spring-boot:run`

Frontend: `cd frontend && npm install && npm run dev`

## Docker
`docker compose up -d --build`

## Documentation
- [Architecture](docs/ARCHITECTURE.md)
- [Commands](docs/COMMANDS.md)
- [Oracle Integration](docs/ORACLE.md)
- [Roadmap](docs/ROADMAP.md)
