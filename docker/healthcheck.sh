#!/bin/bash
#
# The container's health check: healthy when the server answers a request that reads the database.
#
# GET /api/v1/setup needs no sign-in, counts the accounts in the database and changes nothing. The image has
# neither curl nor wget, so the request goes through bash's own /dev/tcp.
#
set -euo pipefail

port="${SERVER_PORT:-8080}"

exec 3<>"/dev/tcp/127.0.0.1/${port}"
printf 'GET %s/api/v1/setup HTTP/1.1\r\nHost: 127.0.0.1:%s\r\nConnection: close\r\n\r\n' \
  "${SERVER_SERVLET_CONTEXT_PATH:-}" "$port" >&3
read -r -t 8 _ status _ <&3

if [ "$status" != '200' ]; then
  echo "GET /api/v1/setup answered $status"
  exit 1
fi
