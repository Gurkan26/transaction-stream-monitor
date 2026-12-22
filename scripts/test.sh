#!/bin/sh
# Runs a service's tests in Docker, so neither Java nor Maven has to be installed.
# Usage: scripts/test.sh transaction-service|fraud-service [maven arguments]
set -eu
cd "$(dirname "$0")/.."
service=$1; shift
# On Git Bash, stop /src and the socket path from being rewritten to Windows paths.
export MSYS_NO_PATHCONV=1
root=$(pwd -W 2>/dev/null || pwd)
exec docker run --rm -v "$root/$service:/src:ro" -v tsm-maven:/root/.m2 \
  -v /var/run/docker.sock:/var/run/docker.sock \
  -e TESTCONTAINERS_HOST_OVERRIDE=host.docker.internal --add-host host.docker.internal:host-gateway \
  maven:3.9-eclipse-temurin-21 sh -c 'cp -r /src /build && cd /build && rm -rf target && exec mvn -B -ntp "$@"' sh "${@:-test}"
