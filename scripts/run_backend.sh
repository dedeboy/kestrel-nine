#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../backend"
if [ -f .env ]; then
  set -a
  # shellcheck disable=SC1091
  . ./.env
  set +a
fi
if [ -z "${KESTREL_API_KEY:-}" ] || [ "${KESTREL_API_KEY:-}" = "replace-with-a-32-byte-random-key" ]; then
  echo "Set KESTREL_API_KEY in backend/.env (or the environment) to a long random secret before starting the desk." >&2
  exit 1
fi
if [ ! -x .venv/bin/python ]; then
  python3 -m venv .venv
  .venv/bin/pip install --upgrade pip
  .venv/bin/pip install -r requirements.txt
fi
export PYTHONPATH="$PWD${PYTHONPATH:+:$PYTHONPATH}"
exec .venv/bin/python -m kestrel.main
