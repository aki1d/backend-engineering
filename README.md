# backend-engineering

A Spring Boot 4 backend for a small shop domain (users, products, orders, payments, files), built as a **modular monolith**. Each module solves one production problem that simple CRUD examples skip: refresh-token theft, double orders on retry, overselling under concurrency, lost events between the database and Kafka, retry storms against a failing provider, and unbounded uploads.

The domain is intentionally simple; the engineering around it is the point.

## 1. Overview

| Module | Engineering problem | Key technique |
|---|---|---|
| [`auth`](src/main/java/io/github/aki1d/backend/auth) | Stateless authentication with revocable sessions | JWT access tokens, rotating refresh tokens with reuse detection (RFC 9700) |
| [`security`](src/main/java/io/github/aki1d/backend/security) | Authorization | OAuth2 resource server, role-based access (URL and method level) |
| [`catalog`](src/main/java/io/github/aki1d/backend/catalog) | Search and safe concurrent edits | JPA Specifications, whitelisted sorting, ETag/If-Match optimistic locking, Redis cache, API v1/v2 |
| [`orders`](src/main/java/io/github/aki1d/backend/orders) | No double orders on retry, no overselling | `Idempotency-Key` with a deferred FK, `SELECT ... FOR UPDATE` in id order, state machine |
| [`outbox`](src/main/java/io/github/aki1d/backend/outbox) | Database and Kafka never disagree | Transactional outbox, `FOR UPDATE SKIP LOCKED` relay |
| [`notifications`](src/main/java/io/github/aki1d/backend/notifications) | Exactly-once effects on at-least-once delivery | Idempotent consumer, dead-letter topic, STOMP over WebSocket with JWT |
| [`jobs`](src/main/java/io/github/aki1d/backend/jobs) | Reliable background work without extra infrastructure | PostgreSQL queue, leases, exponential backoff with jitter |
| [`payments`](src/main/java/io/github/aki1d/backend/payments) | Calling an unreliable third party | Timeouts, Resilience4j retry and circuit breaker, idempotent charges |
| [`files`](src/main/java/io/github/aki1d/backend/files) | Safe uploads | Magic-byte type detection, streaming SHA-256, content-addressed storage |
| [`ratelimit`](src/main/java/io/github/aki1d/backend/ratelimit) | Fair use across many instances | Token bucket as an atomic Redis Lua script |
| [`shared`](src/main/java/io/github/aki1d/backend/shared) | Consistent errors and traceability | RFC 9457 problem details, request id in every log line |

## 2. Engineering objectives

- Every write path is correct under **concurrency and retries**, and tests prove it with real threads against real PostgreSQL.
- Every outbound or asynchronous interaction has an explicit **failure mode**: timeout, retry policy, dead letter or fail-open decision.
- Module boundaries are **enforced** by [ArchUnit rules](src/test/java/io/github/aki1d/backend/ArchitectureTest.java), not just suggested by package names.
- Infrastructure in tests is **real** (Testcontainers), so tests exercise the actual SQL, Lua and Kafka semantics.

## 3. Technology stack

| Concern | Choice |
|---|---|
| Runtime | Java 21, Spring Boot 4.1 (Spring Framework 7, Spring Security 7), virtual threads enabled |
| Persistence | PostgreSQL 18, Spring Data JPA / Hibernate 7, Flyway |
| Cache and rate limiting | Redis 8 |
| Messaging | Apache Kafka 4 (KRaft), Spring for Apache Kafka |
| Resilience | Resilience4j 2.4 |
| API docs | springdoc-openapi (Swagger UI) |
| Observability | Actuator, Micrometer/Prometheus, ECS structured JSON logs |
| Testing | JUnit 6, AssertJ, Mockito, Spring MockMvc, Testcontainers 2, WireMock, ArchUnit, Awaitility |
| Quality | Spotless (google-java-format), Checkstyle, SpotBugs, JaCoCo, CodeQL, Dependabot |

## 4. Repository structure

```
src/main/java/io/github/aki1d/backend/
  auth/ catalog/ orders/ outbox/ notifications/ jobs/ payments/ files/ ratelimit/
  security/        SecurityFilterChain, JWT encoder/decoder
  shared/          error handling, request id, base entity, pagination
src/main/resources/
  db/migration/    Flyway migrations V1..V6
  ratelimit/       token_bucket.lua
src/test/java/...  *Test = unit and slice tests, *IT = integration tests with Testcontainers
docker/            WireMock stub for the local payment provider
docs/              architecture notes
```

## 5. Architecture

```mermaid
flowchart LR
  client([Client]) -->|REST + JWT| api[Controllers]
  client <-->|STOMP / WebSocket| ws[Notifications]
  api --> orders[Orders]
  orders --> catalog[Catalog: StockReservations]
  orders --> payments[Payments client]
  payments -->|HTTP, retry + circuit breaker| provider[(Payment provider)]
  orders -->|same transaction| outboxTable[(outbox_events)]
  relay[Outbox relay] -->|SKIP LOCKED| outboxTable
  relay --> kafka[(Kafka: orders.events)]
  kafka --> ws
  ws -->|enqueue| jobs[(jobs table)]
  worker[Job worker] --> jobs
  catalog <--> redis[(Redis: cache, rate limits)]
  orders --> pg[(PostgreSQL)]
```

The order flow from request to email:

```mermaid
sequenceDiagram
  participant C as Client
  participant O as Orders
  participant DB as PostgreSQL
  participant R as Outbox relay
  participant K as Kafka
  participant N as Notifications
  participant W as Job worker
  C->>O: POST /orders (Idempotency-Key)
  O->>DB: insert key, lock products, take stock, insert order + outbox row (one tx)
  O-->>C: 201 Created
  R->>DB: lock unpublished rows (SKIP LOCKED)
  R->>K: publish ORDER_PLACED (key = order id)
  R->>DB: mark published
  K->>N: deliver (at least once)
  N->>DB: insert processed_event + enqueue job (one tx, dedup by event id)
  N-->>C: STOMP push to /user/queue/orders
  W->>DB: claim job (lease), send email, mark succeeded
```

Design notes: [docs/architecture.md](docs/architecture.md).

## 6. Competency map

| Competency | Implementation | Tests |
|---|---|---|
| REST API design, pagination, filtering | [`ProductController`](src/main/java/io/github/aki1d/backend/catalog/ProductController.java), [`ProductQuery`](src/main/java/io/github/aki1d/backend/catalog/ProductQuery.java), [`ProductSearchCriteria`](src/main/java/io/github/aki1d/backend/catalog/ProductSearchCriteria.java) | [`CatalogIT`](src/test/java/io/github/aki1d/backend/catalog/CatalogIT.java), [`ProductControllerTest`](src/test/java/io/github/aki1d/backend/catalog/ProductControllerTest.java) |
| API versioning and deprecation | v1/v2 controllers, `Deprecation`/`Sunset`/`Link` headers | `CatalogIT` |
| Validation and global error handling | Bean Validation, [`GlobalExceptionHandler`](src/main/java/io/github/aki1d/backend/shared/GlobalExceptionHandler.java) | `ProductControllerTest` |
| JWT, OAuth2 resource server, RBAC | [`SecurityConfig`](src/main/java/io/github/aki1d/backend/security/SecurityConfig.java), [`TokenService`](src/main/java/io/github/aki1d/backend/auth/TokenService.java) | [`AuthIT`](src/test/java/io/github/aki1d/backend/auth/AuthIT.java), [`JwtConfigTest`](src/test/java/io/github/aki1d/backend/security/JwtConfigTest.java) |
| Transactions, optimistic and pessimistic locking | [`ProductService.update`](src/main/java/io/github/aki1d/backend/catalog/ProductService.java), [`StockReservations`](src/main/java/io/github/aki1d/backend/catalog/StockReservations.java) | [`OrderIT`](src/test/java/io/github/aki1d/backend/orders/OrderIT.java) (20 concurrent buyers, 5 in stock) |
| Idempotency | [`OrderService.place`](src/main/java/io/github/aki1d/backend/orders/OrderService.java), [`IdempotentOrderPlacement`](src/main/java/io/github/aki1d/backend/orders/IdempotentOrderPlacement.java) | `OrderIT` (8 concurrent retries, 1 order) |
| Database migrations | [Flyway V1..V6](src/main/resources/db/migration) | Every IT runs them against PostgreSQL 18 |
| Caching | [`CacheConfig`](src/main/java/io/github/aki1d/backend/catalog/CacheConfig.java) (transaction-aware Redis cache) | `CatalogIT.cachedProductIsEvictedOnUpdate` |
| Rate limiting | [`token_bucket.lua`](src/main/resources/ratelimit/token_bucket.lua), [`RateLimitFilter`](src/main/java/io/github/aki1d/backend/ratelimit/RateLimitFilter.java) | [`RateLimitIT`](src/test/java/io/github/aki1d/backend/ratelimit/RateLimitIT.java), [`RateLimitFilterTest`](src/test/java/io/github/aki1d/backend/ratelimit/RateLimitFilterTest.java) |
| Event-driven architecture, transactional outbox | [`OutboxWriter`](src/main/java/io/github/aki1d/backend/outbox/OutboxWriter.java), [`OutboxRelay`](src/main/java/io/github/aki1d/backend/outbox/OutboxRelay.java) | [`OrderEventFlowIT`](src/test/java/io/github/aki1d/backend/notifications/OrderEventFlowIT.java) |
| Idempotent consumer, dead letters | [`OrderEventsListener`](src/main/java/io/github/aki1d/backend/notifications/OrderEventsListener.java), [`KafkaErrorHandlingConfig`](src/main/java/io/github/aki1d/backend/notifications/KafkaErrorHandlingConfig.java) | `OrderEventFlowIT.redeliveredEventIsProcessedOnlyOnce` |
| Background jobs, retries with backoff | [`JobWorker`](src/main/java/io/github/aki1d/backend/jobs/JobWorker.java), [`BackoffPolicy`](src/main/java/io/github/aki1d/backend/jobs/BackoffPolicy.java) | [`JobWorkerIT`](src/test/java/io/github/aki1d/backend/jobs/JobWorkerIT.java), [`BackoffPolicyTest`](src/test/java/io/github/aki1d/backend/jobs/BackoffPolicyTest.java) |
| Retry, circuit breaker, timeouts | [`PaymentGatewayClient`](src/main/java/io/github/aki1d/backend/payments/PaymentGatewayClient.java), [`OrderPaymentService`](src/main/java/io/github/aki1d/backend/orders/OrderPaymentService.java) | [`PaymentResilienceIT`](src/test/java/io/github/aki1d/backend/payments/PaymentResilienceIT.java), [`PaymentGatewayClientTest`](src/test/java/io/github/aki1d/backend/payments/PaymentGatewayClientTest.java) |
| WebSocket | [`WebSocketConfig`](src/main/java/io/github/aki1d/backend/notifications/WebSocketConfig.java), [`StompAuthenticationInterceptor`](src/main/java/io/github/aki1d/backend/notifications/StompAuthenticationInterceptor.java) | `OrderEventFlowIT`, [`StompPushTest`](src/test/java/io/github/aki1d/backend/notifications/StompPushTest.java) (real STOMP clients, per-user isolation) |
| File upload and storage | [`ContentAddressedStorage`](src/main/java/io/github/aki1d/backend/files/ContentAddressedStorage.java), [`FileController`](src/main/java/io/github/aki1d/backend/files/FileController.java) | [`FileUploadIT`](src/test/java/io/github/aki1d/backend/files/FileUploadIT.java), [`ContentAddressedStorageTest`](src/test/java/io/github/aki1d/backend/files/ContentAddressedStorageTest.java) |
| Structured logging, monitoring | ECS JSON logs, [`RequestIdFilter`](src/main/java/io/github/aki1d/backend/shared/RequestIdFilter.java), metrics `outbox.pending`, `jobs.completed`, `ratelimit.*` | — |
| Architecture rules | [`ArchitectureTest`](src/test/java/io/github/aki1d/backend/ArchitectureTest.java) | runs in every build |

## 7. Selected code highlights

1. **Idempotency that survives concurrent retries:** [`OrderService.place`](src/main/java/io/github/aki1d/backend/orders/OrderService.java). The key row is inserted *before* stock is locked, thanks to a `DEFERRABLE` foreign key, so a racing duplicate blocks on the primary key instead of reserving stock twice.
2. **Refresh token reuse detection:** [`TokenService.refresh`](src/main/java/io/github/aki1d/backend/auth/TokenService.java). A replayed refresh token revokes the whole session family, and the commit happens even though the request fails (`noRollbackFor`).
3. **Atomic distributed rate limiting:** [`token_bucket.lua`](src/main/resources/ratelimit/token_bucket.lua). Refill and consume in one Redis round trip, using Redis server time to avoid clock skew between instances.
4. **No transaction across a network call:** [`OrderPaymentService`](src/main/java/io/github/aki1d/backend/orders/OrderPaymentService.java). Two short transactions around the provider call, with the idempotency key making the gap safe.
5. **Correct `persist` vs `merge` for UUID entities:** [`AssignedIdEntity`](src/main/java/io/github/aki1d/backend/shared/AssignedIdEntity.java). A subtle Spring Data behaviour that costs an extra SELECT per insert if ignored.

## 8. Technical decisions

| Decision | Alternatives considered | Reason |
|---|---|---|
| Modular monolith, one deployable | Microservices | One team, one database; boundaries are enforced by ArchUnit and can be split later along the same lines |
| Pessimistic locking for stock, optimistic for product edits | Optimistic everywhere | Stock is a hot row during sales, so queueing beats retry storms; admin edits rarely conflict and benefit from If-Match |
| Transactional outbox | Publish to Kafka in the service; Kafka transactions | Avoids dual writes without coupling the DB transaction to the broker |
| PostgreSQL job queue | Kafka, RabbitMQ, Quartz | Enqueue joins the business transaction; `SKIP LOCKED` gives competing consumers; no new infrastructure |
| HS256 JWT issued by the service | External IdP (Keycloak) with RS256 | Self-contained demo; [`JwtConfig`](src/main/java/io/github/aki1d/backend/security/JwtConfig.java) explains the switch to JWKS |
| URL versioning (`/api/v1`, `/api/v2`) | Header or media-type versioning (Spring 7 built-in) | Visible in logs and caches, trivial for clients; v1 advertises its sunset |
| Rate limiter fails open | Fail closed | Availability over strictness for a capacity limit; documented in the filter |

## 9. Getting started

Requirements: Docker. JDK 21 only if you want to run the build outside Docker.

```bash
git clone https://github.com/aki1d/backend-engineering.git
cd backend-engineering
cp .env.example .env            # set DB_PASSWORD and APP_JWT_SECRET (openssl rand -base64 48)
docker compose up --build
```

- Swagger UI: http://localhost:8080/swagger-ui.html
- Health: http://localhost:8080/actuator/health
- Metrics: http://localhost:8080/actuator/prometheus

A first session with `curl`:

```bash
curl -X POST localhost:8080/api/v1/auth/register -H 'Content-Type: application/json' \
  -d '{"email":"me@example.com","password":"a-long-enough-password"}'
TOKEN=$(curl -s -X POST localhost:8080/api/v1/auth/login -H 'Content-Type: application/json' \
  -d '{"email":"me@example.com","password":"a-long-enough-password"}' | jq -r .accessToken)
curl localhost:8080/api/v1/auth/me -H "Authorization: Bearer $TOKEN"
```

Products can only be created by an admin. To promote your local user:
`docker compose exec postgres psql -U backend -c "update users set role='ADMIN' where email='me@example.com'"`, then log in again.

## 10. Configuration

| Variable | Default | Purpose |
|---|---|---|
| `APP_JWT_SECRET` | none, required | HS256 key, at least 32 bytes; startup fails without it |
| `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` | `localhost:5432/backend`, `backend`, required | PostgreSQL |
| `REDIS_HOST`, `REDIS_PORT` | `localhost`, `6379` | Redis |
| `KAFKA_BOOTSTRAP_SERVERS` | `localhost:9092` | Kafka |
| `PAYMENT_GATEWAY_URL` | `http://localhost:8089` | Payment provider (WireMock in compose) |
| `FILE_STORAGE_ROOT` | `./data/files` | Upload storage |

Tuning knobs (rate limits, outbox and job polling, circuit breaker thresholds) are in [`application.yml`](src/main/resources/application.yml).

## 11. Running tests

```bash
./mvnw verify          # unit + web-slice tests, Checkstyle, SpotBugs; integration tests need Docker
./mvnw -Pci verify     # as CI: also enforces the 80% line-coverage floor
```

- `*Test` classes are fast and need nothing but a JDK.
- `*IT` classes start PostgreSQL, Redis and Kafka with Testcontainers (shared by all tests, started once) and WireMock as the payment provider. Without Docker they are skipped; CI fails the build if anything was skipped, so they cannot silently stop running there.
- CI also builds the Docker image, starts the full `docker compose` stack and runs a smoke test against it.

## 12. Performance considerations

- Hot read path (`GET /products/{id}`) is served from Redis; list queries hit a partial index `(category, price) WHERE active`.
- `OrderRepository.findWithLinesById` uses an entity graph; the order list returns summaries without lines to avoid N+1 queries.
- Outbox and job polling use partial indexes on pending rows only, so the scan cost does not grow with history.
- Virtual threads handle blocking I/O in request handling, Kafka listeners and schedulers.
- No transaction is held across a slow network call: payments and job handlers run outside transactions. The outbox relay is the one exception; it holds a short transaction per batch while sending, bounded by a 5-second send timeout and the batch size.

## 13. Security considerations

- Passwords: bcrypt via a delegating encoder (upgradeable). Login gives the same response for unknown emails and wrong passwords, and runs a bcrypt comparison in both cases so response times are comparable.
- Tokens: 15-minute access tokens; refresh tokens stored only as SHA-256 hashes, single-use, with family revocation on reuse.
- Authorization: deny by default; admin routes by path, writes by `@PreAuthorize`; other users' orders and files answer 404, not 403.
- Input: Bean Validation on every body; whitelisted sort fields; escaped LIKE patterns; parameterised queries only.
- Uploads: type from magic bytes, never from the client; server-chosen paths; `Content-Disposition: attachment` and `nosniff` on download.
- Errors: problem responses never include stack traces or SQL. Request ids are accepted from clients only if they match a safe pattern (log injection).
- Secrets come only from the environment; `.env` is git-ignored; CodeQL and Dependabot run on the repository.

## 14. Known limitations

- **Outbox ordering** is guaranteed per order only with a single relay instance; with several, two events of one order could be published out of order. Consumers should compare state or versions.
- **WebSocket fan-out** uses Spring's in-memory broker, so it reaches only clients connected to the same instance. Scaling out needs a broker relay.
- **Files** live on local disk; several instances need S3-compatible storage behind the same interface.
- **Idempotency keys** are kept for 24 hours; a retry after that creates a new order.
- **Email** is delivered by a logging adapter; a real SMTP or provider adapter is not included.
- **Refunds** and partial payments are out of scope of the order state machine.

## 15. Future improvements

- Replace HS256 with an external OpenID Connect provider and validate via JWKS.
- Add distributed tracing (OpenTelemetry) and propagate the trace id through Kafka headers.
- Publish the event contract as a JSON Schema or Avro schema and add consumer-driven contract tests.
- Add `ShedLock` or leader election if scheduled cleanups must run on one instance only.

## Interview preparation

[INTERVIEW_GUIDE.md](INTERVIEW_GUIDE.md) walks through every module with likely questions, answers, failure scenarios and exercises.

## License

[MIT](LICENSE)
