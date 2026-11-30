# Interview guide: backend-engineering

For each module: the questions an interviewer is likely to ask about this code, the answers the code supports, alternatives, how it breaks, and an exercise. Try answering before reading.

---

## 1. Authentication (`auth`, `security`)

**Q: Why two tokens instead of one long-lived JWT?**
A JWT is validated without a database lookup, which is what makes it cheap, and also why it cannot be revoked before it expires. A 15-minute access token limits the damage of a leak. The refresh token is opaque, stored (hashed) in the database and therefore revocable.

**Q: What is refresh token rotation with reuse detection?**
Every refresh consumes the presented token and issues a new one in the same *family*. If an already-used token is presented again, someone has a copy. The server cannot tell the attacker from the user, so it revokes the whole family and both must log in again. See `TokenService.refresh`.

**Q: Why `@Transactional(noRollbackFor = ApiException.class)` on refresh?**
Reuse detection revokes the family *and* throws 401. Without `noRollbackFor`, the exception would roll back the revocation, and the attacker's token would stay valid.

**Q: Why the pessimistic lock on the refresh token row?**
Two concurrent refreshes with the same token would both see it unused and both succeed. With the lock, the second waits and then sees it as used.

**Q: How do you prevent user enumeration on login?**
Same error code and message for unknown email and wrong password, and a bcrypt comparison against a dummy hash when the user does not exist, so response times are similar.

**Q: HS256 vs RS256?**
HS256 uses one shared secret: whoever can verify can also sign. That is fine when issuer and verifier are the same service. With several services you want RS256/ES256 and a JWKS endpoint, so verifiers hold only the public key.

**Q: Why are roles inside the token, and what is the downside?**
It saves a lookup per request. The downside is that a role change takes effect only when a new access token is issued (at most 15 minutes later). For instant revocation you need a lookup or a denylist.

**Exercise:** add `POST /auth/logout-all` that revokes every refresh token of the user. Test that a refresh after it fails.

---

## 2. Catalog: search, caching, locking, versioning

**Q: How is the dynamic search built safely?**
Each present filter becomes a JPA `Specification` with bound parameters. User input never becomes SQL text. LIKE wildcards in the search term are escaped, otherwise `%` would match everything (`ProductSearchCriteria.escapeLike`).

**Q: Why whitelist sort fields?**
Sorting by arbitrary columns allows sorting by internal data and by unindexed columns (a cheap denial of service on a large table).

**Q: Why add `id` as a secondary sort?**
With many rows sharing the same price, the database may return them in any order, so items can repeat or vanish between pages.

**Q: Explain ETag/If-Match.**
`GET` returns the entity version as an ETag. `PUT` must send it in `If-Match`. If someone changed the product meanwhile, the versions differ and the server answers 412 instead of overwriting their change (lost update). With no `If-Match` it answers 428. `@Version` also protects the race between check and write.

**Q: Why is the cache transaction-aware?**
Eviction before commit leaves a window: another request reads the *old* row (the new one is not committed yet) and puts it back into the cache. With `transactionAware()` the eviction happens after commit.

**Q: What if Redis is down?**
`LoggingCacheErrorHandler` turns cache errors into misses, so requests go to the database. An eviction lost during the outage leaves a stale entry until the TTL expires. That is the price of availability, and it is bounded by the 10-minute TTL.

**Q: Why cache `ProductView` and not the entity?**
Entities are mutable, attached to a session and may contain lazy proxies. A cached entity could be modified by one request and seen by another.

**Q: How do v1 and v2 differ, and how do clients find out about v1's retirement?**
v2 returns price as a string object and availability instead of exact stock. v1 responses carry `Deprecation`, `Sunset` and `Link: rel="successor-version"` headers.

**Exercise:** add a cursor-based (keyset) pagination endpoint `GET /api/v2/products?after=<price,id>` and explain why it is faster than `OFFSET` on deep pages.

---

## 3. Orders: idempotency and concurrency

**Q: Walk me through placing an order.**
1. Hash the request (order-independent, duplicates merged).
2. If the key exists with the same hash, replay; with a different hash, return 422.
3. Insert the key row and flush. The FK to `orders` is deferred, so the order does not exist yet.
4. Lock products in id order, check stock, decrement.
5. Insert the order and an outbox row.
6. Commit. The deferred FK is checked now.

**Q: Why insert the key before locking stock?**
A concurrent duplicate blocks on the primary key at step 3. It never touches stock, and after the winner commits it fails, retries and replays. If the key came last, both requests would lock and decrement stock, and one would then roll back. Correct, but wasteful under retries.

**Q: Why can't the retry happen inside the same transaction?**
After a unique violation, PostgreSQL marks the transaction as aborted and rejects every further statement. A new transaction is needed, hence `IdempotentOrderPlacement` outside `@Transactional`.

**Q: Why lock products in id order?**
Order A locks product 1 then 2, order B locks 2 then 1, and both wait forever: a deadlock. With a global order (ascending id) that cycle cannot form.

**Q: Pessimistic or optimistic for stock, and why?**
Pessimistic. During a sale one product row is extremely hot; with optimistic locking most transactions would fail the version check and retry, multiplying load. Locks serialise them in a queue instead. For rarely-conflicting writes (product edits) optimistic is better.

**Q: What does the concurrency test prove?**
20 threads buy 1 item each from stock 5: exactly 5 succeed, 15 get `insufficient-stock`, and stock ends at 0. Without the lock, the classic read-check-write race would oversell.

**Q: Why 404 rather than 403 for someone else's order?**
403 confirms that the id exists. 404 reveals nothing (no enumeration of other customers' orders).

**Exercise:** store the full response body with the idempotency key and replay it byte for byte. Discuss what changes if the order changed in the meantime.

---

## 4. Transactional outbox and Kafka

**Q: What is the dual-write problem?**
`save(order); kafka.send(event)`: if the commit succeeds and the send fails, the event is lost; if the send succeeds and the commit fails, the event describes something that never happened. No ordering of the two calls fixes this.

**Q: How does the outbox solve it?**
The event is a row written in the same transaction as the order. A relay publishes rows afterwards. Either both are committed or neither.

**Q: What delivery guarantee does that give?**
At least once. If the relay crashes after Kafka acknowledged but before marking the row, the event is sent again. Consumers must be idempotent.

**Q: What does `FOR UPDATE SKIP LOCKED` do?**
It locks the selected rows and skips rows locked by others instead of waiting. Several relay instances can then work in parallel without double-publishing.

**Q: Ordering?**
The Kafka key is the order id, so all events of an order go to one partition, in order. The relay stops a batch at the first failure so it does not publish later events before an earlier one. With several relay instances, `SKIP LOCKED` can still reorder events of one order. That is a documented limitation; consumers compare status.

**Q: Alternatives?**
Change data capture (Debezium reading the WAL) removes the polling and the relay code, at the cost of running Kafka Connect.

**Exercise:** add a cleanup job that deletes published outbox rows older than 7 days, and a metric for the age of the oldest unpublished row.

---

## 5. Notifications: idempotent consumer, DLT, WebSocket

**Q: How is "exactly once" achieved on top of at-least-once delivery?**
Not by Kafka. The consumer inserts the event id into `processed_events` in the same transaction as its side effect (enqueuing the email job). A redelivery hits the primary key and is skipped. This gives effectively-once *effects*.

**Q: What happens to a message that always fails?**
`DefaultErrorHandler` retries 3 times with 500 ms pauses, then `DeadLetterPublishingRecoverer` moves it to a dead-letter topic so the partition is not blocked. JSON parse errors are not retried at all.

**Q: Why not authenticate the WebSocket handshake with the JWT?**
Browsers cannot set headers on the WebSocket handshake, and tokens in URLs end up in logs. The token goes in the STOMP `CONNECT` frame, and the interceptor sets the session principal from it.

**Q: What breaks with two application instances?**
The simple broker is in-memory. A user connected to instance B never sees messages consumed on instance A. Fix: a STOMP broker relay (RabbitMQ), or have every instance consume the topic with a unique group id.

**Exercise:** make the WebSocket fan-out work across instances by consuming `orders.events` with an instance-specific consumer group for pushes only.

---

## 6. Background jobs

**Q: Why a database table rather than Kafka or RabbitMQ?**
Enqueuing joins the business transaction: the job exists if and only if the order does. No new infrastructure. Throughput is lower than a broker, which is fine for emails and reports.

**Q: How do two workers avoid running the same job?**
`SELECT ... FOR UPDATE SKIP LOCKED` in a short claim transaction that sets RUNNING and a lease.

**Q: What if a worker dies mid-job?**
The lease (`locked_until`) expires, and the next poll picks the job up again. Therefore handlers must be idempotent; the email handler passes a deduplication key to the mail provider.

**Q: Why jitter in the backoff?**
Jobs that failed because a dependency went down all retry at the same moment otherwise, hitting it in waves as it recovers (thundering herd).

**Q: What if the handler runs longer than the lease?**
Another worker may start it in parallel. The lease must exceed the worst-case handler time, or the worker should extend the lease periodically (heartbeat).

**Exercise:** implement lease extension for long jobs and a test that proves a slow job is not picked up twice.

---

## 7. Payments: timeouts, retries, circuit breaker

**Q: Why no `@Transactional` on `pay`?**
The provider call can take seconds. Holding a transaction means holding a pooled connection and row locks for that long; under load the pool runs dry and the whole service stalls.

**Q: Is it safe to retry a charge?**
Only because of the `Idempotency-Key: order-<id>` header: the provider charges at most once per key. Without it, a retry after a read timeout could charge twice. The first attempt may well have succeeded.

**Q: Which errors are retried?**
5xx, connection errors and timeouts (`PaymentGatewayUnavailableException`). Not 4xx declines: they are answers, not failures, and they do not count against the circuit breaker.

**Q: Why is Retry outside the CircuitBreaker?**
So that every attempt is recorded, and an open circuit stops retries immediately (`CallNotPermittedException` is not retryable).

**Q: Describe the circuit breaker states.**
CLOSED: calls go through and failures are counted over a sliding window. Over 50% failures in at least 5 calls makes it OPEN: calls fail immediately for 30 s, giving the provider room to recover. Then HALF_OPEN: 2 trial calls decide between CLOSED and OPEN.

**Q: What happens if the process crashes after the charge but before `markPaid`?**
The order stays PLACED. The client retries and the provider returns the original charge for the same key, so the order is marked paid without a second charge. A reconciliation job against the provider's records is the production safety net.

**Exercise:** add a bulkhead (max concurrent calls) to the gateway client and a test that shows excess calls are rejected quickly.

---

## 8. Files

**Q: Why not trust `Content-Type` or the extension?**
Both are chosen by the uploader. The code reads the first bytes (magic numbers) and accepts only PNG, JPEG and PDF.

**Q: How is path traversal prevented?**
User input never becomes part of a path. Files are stored under their SHA-256 hash, and the hash is validated as 64 hex characters before use.

**Q: Why write to a temp file and then move?**
An atomic move means a reader never sees a half-written file, and a crash leaves only a temp file, not a corrupt blob.

**Q: Why `Content-Disposition: attachment` and `nosniff`?**
So the browser downloads instead of rendering, and does not guess a different type (an image containing HTML).

**Exercise:** implement the storage on S3 (MinIO in Testcontainers) behind the same interface.

---

## 9. Rate limiting

**Q: Why Lua?**
Read, refill, consume and write must be atomic across all instances. A `GET` followed by a `SET` lets two instances spend the same last token.

**Q: Why use Redis `TIME` in the script?**
Application servers' clocks drift. A single clock (Redis) makes refill consistent.

**Q: Fail open or closed?**
Open here: if Redis is down, requests pass and a metric increments. Denying all traffic because the limiter failed would be worse for a capacity limit. A limit that protects security (OTP attempts) should fail closed.

**Q: Why is the login limit per IP and stricter?**
Credential stuffing targets the login endpoint before any user is authenticated, so there is no user to key by.

---

## 10. Cross-cutting

- **N+1 queries:** where they could occur (order lines) and how they are avoided (entity graph, summaries in lists).
- **`persist` vs `merge`:** `AssignedIdEntity` and why Spring Data would otherwise merge new UUID entities.
- **Open-in-view is disabled:** lazy loading in controllers would fail loudly instead of silently issuing queries during rendering.
- **Virtual threads:** what changes for blocking JDBC and Kafka calls, and why connection pool size is still the real limit.
- **Testing strategy:** why integration tests use real PostgreSQL rather than H2 (`SKIP LOCKED`, deferred constraints and the Lua script do not exist in H2), and why the containers are shared across tests.
