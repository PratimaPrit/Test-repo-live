#!/bin/sh
set -eu
for name in identity fulfillment payment support; do
  var="$(printf '%s' "$name" | tr '[:lower:]' '[:upper:]')_DB_PASSWORD"
  eval "password=\${$var:?Missing $var}"
  psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname postgres --set=username="$name" --set=password="$password" <<'SQL'
SELECT format('CREATE ROLE %I LOGIN PASSWORD %L', :'username', :'password') WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname=:'username') \gexec
SELECT format('CREATE DATABASE %I OWNER %I', :'username', :'username') WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname=:'username') \gexec
SQL
done
