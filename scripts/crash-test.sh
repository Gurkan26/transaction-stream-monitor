#!/bin/sh
# Kills fraud-service while it is processing transactions and checks that every one is still stored.
set -eu
cd "$(dirname "$0")/.."
scripts/wait-ready.sh
sql() { docker compose exec -T postgres psql -U postgres -d tsm -At -c "$1"; }
start=$(sql "SELECT now()")
new="card_id LIKE 'LOAD-%' AND published_at >= '$start'"
output=$(mktemp)
curl -fsS -X POST "http://localhost:8081/api/load-test?tps=500&seconds=20" > "$output" &
load=$!
before=0
for _ in $(seq 1 15); do
  before=$(sql "SELECT count(*) FROM fraud.card_transaction WHERE $new")
  [ "$before" -gt 500 ] && break
  sleep 1
done
docker compose kill fraud-service 2>/dev/null
[ "$before" -gt 500 ] || { echo "nothing was being processed, so this run proves nothing" >&2; docker compose start fraud-service; exit 1; }
echo "killed fraud-service after it had stored at least $before payments; restarting in 5 s"
sleep 5
docker compose start fraud-service 2>/dev/null
wait $load
sent=$(sed 's/.*"sent":\([0-9]*\).*/\1/' "$output"); rm -f "$output"
stored=0
for _ in $(seq 1 60); do
  stored=$(sql "SELECT count(*) FROM fraud.card_transaction WHERE $new")
  [ "$stored" -ge "$sent" ] && break
  sleep 1
done
echo "stored: $stored of $sent"
sql "SELECT 'longest gap between two inserts: ' || round(extract(epoch FROM max(gap))) || ' s'
     FROM (SELECT recorded_at - lag(recorded_at) OVER (ORDER BY recorded_at) AS gap
           FROM fraud.card_transaction WHERE $new) t"
[ "$stored" -eq "$sent" ]
