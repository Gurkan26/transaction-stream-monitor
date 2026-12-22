#!/bin/sh
# Usage: scripts/load-test.sh [transactions per second] [seconds]
set -eu
cd "$(dirname "$0")/.."
scripts/wait-ready.sh
tps=${1:-1000}; seconds=${2:-30}
result=$(curl -fsS -X POST "http://localhost:8081/api/load-test?tps=$tps&seconds=$seconds")
echo "$result"
run=$(echo "$result" | sed 's/.*"run":"\([^"]*\)".*/\1/')
sent=$(echo "$result" | sed 's/.*"sent":\([0-9]*\).*/\1/')
sql() { docker compose exec -T postgres psql -U postgres -d tsm -At -c "$1"; }
stored=0
for _ in $(seq 1 30); do
  stored=$(sql "SELECT count(*) FROM fraud.card_transaction WHERE card_id LIKE '$run-%'")
  [ "$stored" -ge "$sent" ] && break
  sleep 1
done
echo "stored: $stored of $sent"
# Latency = from the producer's Kafka timestamp to the insert into PostgreSQL.
sql "SELECT 'p50: ' || round(percentile_cont(0.50) WITHIN GROUP (ORDER BY ms)) || ' ms, p95: ' ||
            round(percentile_cont(0.95) WITHIN GROUP (ORDER BY ms)) || ' ms, p99: ' ||
            round(percentile_cont(0.99) WITHIN GROUP (ORDER BY ms)) || ' ms'
     FROM (SELECT extract(epoch FROM recorded_at - published_at)::float8 * 1000 AS ms
           FROM fraud.card_transaction WHERE card_id LIKE '$run-%') t"
[ "$stored" -eq "$sent" ]
