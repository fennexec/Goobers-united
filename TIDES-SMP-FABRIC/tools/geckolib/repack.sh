#!/usr/bin/env bash
# GeckoLib published no build for Minecraft 1.21.9: the nearest is the one for 1.21.10. Everything it
# uses exists in 1.21.9 too (see README.md here), but its fabric.mod.json refuses to load there, so this
# changes that one line, and nothing else, and writes the result to libs/.
# Usage: tools/geckolib/repack.sh   (needs curl, python3)
set -euo pipefail
cd "$(dirname "$0")/../.."

version=5.3-alpha-3
sha256=3b134881380ef92512018ad713366cde039d4c765c140a1946f48770b8354d01
url=https://dl.cloudsmith.io/public/geckolib3/geckolib/maven/software/bernie/geckolib/geckolib-fabric-1.21.10/$version/geckolib-fabric-1.21.10-$version.jar
out=libs/software/bernie/geckolib/geckolib-fabric-1.21.9/$version

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
curl -sSfL "$url" -o "$work/in.jar"
echo "$sha256  $work/in.jar" | sha256sum -c -

mkdir -p "$out"
python3 -I - "$work/in.jar" "$out/geckolib-fabric-1.21.9-$version.jar" <<'PY'
import sys, zipfile
source, target = sys.argv[1:]
with zipfile.ZipFile(source) as old, zipfile.ZipFile(target, "w", zipfile.ZIP_DEFLATED) as new:
    for entry in old.infolist():
        data = old.read(entry)
        if entry.filename == "fabric.mod.json":
            text = data.decode()
            line = '"minecraft": ">=1.21.10"'
            assert text.count(line) == 1, "fabric.mod.json is not what this script expects"
            data = text.replace(line, '"minecraft": ">=1.21.9"').encode()
        new.writestr(entry, data)
PY
cat > "$out/geckolib-fabric-1.21.9-$version.pom" <<XML
<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0">
  <modelVersion>4.0.0</modelVersion>
  <groupId>software.bernie.geckolib</groupId>
  <artifactId>geckolib-fabric-1.21.9</artifactId>
  <version>$version</version>
</project>
XML
echo "Wrote $out"
