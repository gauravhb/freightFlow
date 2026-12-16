#!/usr/bin/env bash
# Starts PostgreSQL 16 in Docker and the FreightFlow jar with the e2e profile (test clock, mocks, /api/test).
# Usage: ./run-stack.sh   (then: npm test)   ·   stop: ./run-stack.sh stop
set -euo pipefail
cd "$(dirname "$0")/.."
if [[ "${1:-}" == "stop" ]]; then
  pkill -f "freightflow.jar --spring.profiles.active=e2e" || true
  docker rm -f ff-e2e-db >/dev/null 2>&1 || true
  exit 0
fi
docker rm -f ff-e2e-db >/dev/null 2>&1 || true
docker run -d --name ff-e2e-db -e POSTGRES_DB=freightflow -e POSTGRES_USER=freightflow -e POSTGRES_PASSWORD=freightflow \
  -p 5433:5432 postgres:16-alpine >/dev/null
until docker exec ff-e2e-db pg_isready -U freightflow >/dev/null 2>&1; do sleep 1; done
(cd frontend && npm ci --silent && npm run build --silent)
(cd backend && mvn -q package -DskipTests)
DB_URL=jdbc:postgresql://localhost:5433/freightflow FF_PUBLIC_BASE_URL=http://localhost:8080 \
  nohup java -jar backend/target/freightflow.jar --spring.profiles.active=e2e > e2e/stack.log 2>&1 &
until curl -sf http://localhost:8080/api/test/clock >/dev/null; do sleep 1; done
echo "FreightFlow e2e stack is up on http://localhost:8080"
