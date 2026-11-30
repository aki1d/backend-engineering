# Architecture notes

## Module dependencies

Arrows mean "depends on". These are the only allowed directions; [`ArchitectureTest`](../src/test/java/io/github/aki1d/backend/ArchitectureTest.java) fails the build on cycles and on the forbidden edges listed below.

```mermaid
graph TD
  orders --> catalog
  orders --> outbox
  orders --> payments
  notifications --> jobs
  auth --> security
  security --> ratelimit
  orders --> security
  files --> security
  catalog --> shared
  orders --> shared
  auth --> shared
  files --> shared
```

Forbidden on purpose:

| Edge | Why |
|---|---|
| `notifications -> orders` | The consumer must only know the Kafka contract, so it can move to another service unchanged |
| `jobs`, `outbox`, `ratelimit` -> any business module | Generic infrastructure; business modules plug into it, not the other way round |
| anything -> `ProductRepository` outside `catalog` | Stock must change through `StockReservations`, which handles locking and cache eviction |
| `shared` -> any module | The shared kernel stays dependency-free |

## Consistency model

| Data | Consistency | Mechanism |
|---|---|---|
| Stock vs orders | Strong (same transaction) | `SELECT ... FOR UPDATE`, ordered by id |
| Order vs its event | Atomic | Outbox row in the same transaction |
| Event vs consumer effects | Effectively once | At-least-once delivery + `processed_events` dedup in the consumer's transaction |
| Product cache vs database | Eventually consistent, bounded | Evict after commit + 10-minute TTL |
| Access token vs account changes | Up to 15 minutes stale | Short TTL; refresh tokens are checked against the database |
| WebSocket push | Best effort | Clients reload state over REST after reconnecting |

## Failure scenarios

| Failure | Behaviour |
|---|---|
| Client times out and retries `POST /orders` | Same `Idempotency-Key` returns the original order with `Idempotent-Replayed: true` |
| Two identical retries arrive at the same moment | The second blocks on the key's primary key, then replays the first |
| Kafka is down | Orders still succeed; outbox rows accumulate (`outbox.pending` metric) and are published with backoff when Kafka returns |
| Process crashes after Kafka ack, before marking the row published | The event is sent again; the consumer's dedup table absorbs it |
| Consumer throws on a message | Retried 3 times, then sent to the dead-letter topic; malformed JSON goes there immediately |
| Payment provider returns 5xx | Retried with exponential backoff (same idempotency key); after enough failures the circuit opens and calls fail fast with 503 |
| Payment provider hangs | 2-second read timeout per attempt; the order stays `PLACED` and can be paid later |
| Job worker crashes mid-job | The lease expires and another worker re-runs the job (handlers are idempotent) |
| Redis is down | Rate limiting fails open (metric `ratelimit.errors`); cache reads fall back to the database via Spring's cache error handling |
| Refresh token stolen and used by an attacker | Whichever party refreshes second triggers reuse detection, and the whole session family is revoked |

## Why not ...

- **Microservices:** the modules share one PostgreSQL instance and one team. Splitting would add network failure modes without independent scaling needs. The outbox and the event contract are already in place for the first extraction.
- **Spring Modulith:** it would provide the boundary checks out of the box. Plain ArchUnit rules make the constraints explicit, and Spring Modulith's Boot 4 support should be checked before adopting it.
- **Kafka transactions instead of an outbox:** they make Kafka reads and writes atomic with each other, but not with the PostgreSQL commit.
