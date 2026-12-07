#!/bin/sh
set -eu
cd "$(dirname "$0")"
exec sh ./runMukki.sh --skip-build "$@"
