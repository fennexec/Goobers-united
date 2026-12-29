#!/usr/bin/env bash
# Start a development client and join the local dev server.
# Usage: scripts/dev-client.sh [alice|bob] [--menu]   (--menu: start at the title screen)
set -euo pipefail
cd "$(dirname "$0")/.."

case "${1:-alice}" in
	alice) task=runClient ;;
	bob) task=runClient2 ;;
	*) echo "Usage: $0 [alice|bob] [--menu]" >&2; exit 2 ;;
esac

args=(-Pconnect=127.0.0.1:25565)
[[ ${2:-} == --menu ]] && args=()

exec ./gradlew "$task" --console=plain "${args[@]}"
