#!/usr/bin/env bash
# Start the local TIDES development server (world in run/server). Type "stop" to shut it down.
set -euo pipefail
cd "$(dirname "$0")/.."

eula=run/server/eula.txt
if ! grep -qs '^eula=true' "$eula"; then
	echo "Running a Minecraft server requires accepting the EULA: https://aka.ms/MinecraftEULA"
	read -r -p "Do you accept it? [y/N] " answer
	[[ $answer == [yY] ]] || exit 1
	mkdir -p run/server
	echo 'eula=true' > "$eula"
fi

exec ./gradlew runServer --console=plain
