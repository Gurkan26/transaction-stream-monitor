# Transaction Stream Monitor

**English** | [Türkçe](README.tr.md)

Watches a stream of card payments, flags suspicious ones in under a second, and measures every night how
good those alerts were. It simulates the architecture of a payment fraud system; all data is synthetic.

**Java 21, Spring Boot 4, Kafka Streams, PostgreSQL, Airflow, React, Docker**

![Dashboard](docs/dashboard.jpg)

```mermaid
flowchart LR
    T[transaction-service] -->|transactions| K[(Kafka)]
    K --> S[fraud-service<br/>rules + card state]
    S -->|transactions.evaluated| K2[(Kafka)] --> W[fraud-service<br/>writer] --> P[(PostgreSQL)]
    S -->|broken messages| D[(transactions.dead-letter)]
    T -->|answer key| P
    A[Airflow, nightly] <--> P
    P --> R[React dashboard]
```

## Run it

Only Docker is needed.

```sh
docker compose up -d --build                    # dashboard: http://localhost:3000
docker compose --profile batch up -d            # adds Airflow (about 2 GB of memory): http://localhost:8080
```

The simulator first publishes one day of history, then 5 transactions per second with a fraud scenario about
every 20 seconds. `docker compose --profile batch down` stops everything; add `-v` to delete the data too.

## Rules

| Rule | Fires when | Known weakness |
|---|---|---|
| `VELOCITY` | 5 transactions of a card fall within one minute | A patient thief stays below 5 |
| `IMPOSSIBLE_TRAVEL` | Two in-store payments need a speed above 900 km/h | A merchant registered in the wrong city |
| `UNUSUAL_AMOUNT` | More than 5 times the card's average (after 5 payments) | An honest big purchase |

The simulator produces these weak spots on purpose, so precision and recall are not a meaningless 100%.
`fraud-service` cannot see the answer key: its database role has no access to that schema.

## Design decisions

**The card number is the message key.** Kafka only keeps order within a partition. With `cardId` as the key, all
payments of a card go to one partition and one thread, so the rules need no locks.

**Rules use event time.** A payment that arrives late is counted in the minute in which it happened.

**Kafka instead of RabbitMQ.** Events stay in the log after processing, so new or corrected rules can be run over
old payments. For handing out independent jobs, RabbitMQ would be the simpler choice.

**Card state lives in Kafka Streams.** Each card's recent payments are in a local store, with a changelog in Kafka.
A crashed instance restores its counters from there. Redis would work too, but it is one more system to run and
is not part of Kafka's transactions.

**Exactly once, and where that ends.** Reading, state and output are one Kafka transaction (`exactly_once_v2`).
PostgreSQL is not part of it, so the writer is idempotent: `transaction_id` is the primary key and inserts use
`ON CONFLICT DO NOTHING`.

**Broken messages do not block the queue.** They go to `transactions.dead-letter` with the reason.

**Why Airflow?** For one daily query, `@Scheduled` would do. Airflow adds retries, run history, a consistency check
and backfills of past days after a rule change.

**Why two services?** The payment system must not slow down or stop because fraud detection does. The writer and the
rules stay in one service: they change together, and splitting them would only add a deployment.

## Failure scenarios and tests

| What goes wrong | What happens | Verified by |
|---|---|---|
| The same message arrives twice | Counted and stored once | `FraudTopologyTest`, `FraudServiceIT` |
| The local card state is lost | Restored from Kafka, the rule still fires | `FraudServiceIT` |
| The service is killed under load | Nothing lost | `scripts/crash-test.sh` |
| A message is broken | Dead-letter topic, processing continues | `FraudTopologyTest`, `FraudServiceIT` |
| A message arrives late | Counted in the right minute | `FraudRulesTest` |

```sh
scripts/test.sh transaction-service
scripts/test.sh fraud-service
scripts/test.sh fraud-service test -Dtest=FraudServiceIT     # real Kafka and PostgreSQL (Testcontainers)
docker compose exec airflow python /opt/airflow/tests/test_daily_report.py
scripts/crash-test.sh
scripts/load-test.sh 1000 30
```

On Windows, run the scripts in Git Bash and put `MSYS_NO_PATHCONV=1` in front of the Airflow line.

## Results

Measured on one laptop (Docker Desktop, 12 CPU threads, 12 GB for Docker), everything including Kafka on it.

| Test | Result |
|---|---|
| 1,000 payments/s for 20 s | 20,000 of 20,000 stored; p50 158 ms, p95 420 ms, p99 614 ms from Kafka to PostgreSQL |
| `fraud-service` killed at 500 payments/s | 10,000 of 10,000 stored; 31 s without inserts, 5 s of them deliberate |
| Rules on one simulated day (20,156 payments, 100 fraud scenarios) | precision 66.2%, recall 63.0% |


## Limits

- One Kafka broker without replication: fine for a demo, not for production.
- The rules are thresholds chosen by hand. Precision and recall describe the simulator's fraud, not real fraud.
- There is no login on the dashboard or Airflow. All ports are bound to `127.0.0.1`.
- Duplicates are recognised within a card's last two hours of payments; older ones still get stopped by the
  primary key, but would count again in the averages.
