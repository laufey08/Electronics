#!/bin/sh
# Compiles the 3D materials and the room light into app/src/main/assets/scene.
# Usage: tools/materials.sh DIR, where DIR is the unpacked Filament release for Linux whose version is in gradle/libs.versions.toml.
set -e; cd "$(dirname "$0")/.."; bin="$1/bin"; out=app/src/main/assets/scene; tmp=$(mktemp -d); mkdir -p $out
for m in solid clear light; do "$bin/matc" -p mobile -a opengl -a vulkan -o $out/$m.filamat breadboard/src/materials/$m.mat; done
python3 tools/studio.py "$tmp/studio.hdr"; "$bin/cmgen" -q --format=ktx --size=64 --deploy="$tmp/ibl" "$tmp/studio.hdr"; cp "$tmp"/ibl/*_ibl.ktx $out/studio.ktx; rm -r "$tmp"
