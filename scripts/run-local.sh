#!/usr/bin/env bash
# Build and run the app against local Postgres (localhost:5432/tomato) and Redis (localhost:6379).
# Usage: scripts/run-local.sh            (uses JAVA_HOME, or the portable JDK in .tools/ if present)
set -euo pipefail
cd "$(dirname "$0")/.."

if [ -d ".tools/jdk" ]; then
  JAVA_HOME="$(ls -d "$PWD"/.tools/jdk/*/ | head -1)"
  export JAVA_HOME
fi

mvn -B -q -DskipTests package

# Local secrets (admin login, API keys) live in .env, which is gitignored and never committed.
if [ -f .env ]; then
  set -a; . ./.env; set +a
fi

export EVAL_ENABLED="${EVAL_ENABLED:-true}"
export OTP_DEV_MODE="${OTP_DEV_MODE:-true}"
export DEMO_MODE="${DEMO_MODE:-true}"
export ADMIN_EMAIL="${ADMIN_EMAIL:-admin@tomato.local}"
export ADMIN_PASSWORD="${ADMIN_PASSWORD:-admin-pass-123}"
export DATABASE_URL="${DATABASE_URL:-postgresql://postgres@localhost:5432/tomato}"
export REDIS_URL="${REDIS_URL:-redis://localhost:6379}"

exec "${JAVA_HOME}/bin/java" -Xmx384m -jar target/tomato-live.jar
