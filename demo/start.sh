#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
mkdir -p .cache
if [ ! -e .cache/demo.env ]; then
  (umask 077; printf 'APP_PORT=18082\nPOSTGRES_PASSWORD=%s\nSEED_PASSWORD=%s\n' "$(openssl rand -hex 24)" "$(openssl rand -hex 18)" >.cache/demo.env)
fi
set -a
. ./.cache/demo.env
set +a
docker compose -p stockflow-demo -f compose.yaml -f tests/stock.compose.yaml up -d --no-build
curl --retry-all-errors --retry 15 --retry-delay 2 -fs http://127.0.0.1:18082/api/v1/health
docker compose -p stockflow-demo exec -T db psql -U stockflow -d stockflow -v ON_ERROR_STOP=1 < demo/seed.sql
