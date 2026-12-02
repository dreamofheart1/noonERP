#!/bin/bash
set -e
exec "$(cd "$(dirname "$0")" && pwd)/scripts/start-environment.sh" prod
