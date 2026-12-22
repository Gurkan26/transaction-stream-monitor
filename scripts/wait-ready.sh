#!/bin/sh
# Waits until both services are healthy and the simulator's start-up history has been processed.
for _ in $(seq 1 60); do
  if curl -fs http://localhost:8081/actuator/health >/dev/null &&
     curl -fs http://localhost:8082/actuator/health >/dev/null; then
    lag=$(docker compose exec -T postgres psql -U postgres -d tsm -At -c \
      "SELECT count(*) FROM fraud.card_transaction WHERE occurred_at > now() - interval '3 seconds'")
    [ "${lag:-0}" -gt 0 ] && exit 0
  fi
  sleep 1
done
echo "services are not ready" >&2
exit 1
