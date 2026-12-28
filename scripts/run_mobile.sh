#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../backend"
if [ -f .env ]; then
  set -a
  # shellcheck disable=SC1091
  . ./.env
  set +a
fi
# Local-only mobile mode: the Android app connects to this desk on 127.0.0.1.
export KESTREL_HOST="${KESTREL_HOST:-127.0.0.1}"
export KESTREL_PORT="${KESTREL_PORT:-8787}"
export KESTREL_API_KEY="${KESTREL_MOBILE_KEY:-kestrel-mobile-local-key-v1}"
if [ -z "${KESTREL_DATA_DIR:-}" ]; then
  export KESTREL_DATA_DIR="$PWD/data"
fi
if [ ! -x .venv/bin/python ]; then
  python3 -m venv .venv
  .venv/bin/pip install --upgrade pip
  .venv/bin/pip install -r requirements.txt
fi
export PYTHONPATH="$PWD${PYTHONPATH:+:$PYTHONPATH}"
exec .venv/bin/python -m kestrel.main
