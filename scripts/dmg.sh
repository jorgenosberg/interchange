#!/bin/sh
# Packs dist/Interchange.app into dist/Interchange-<version>.dmg.
set -e
cd "$(dirname "$0")/.."
VERSION="${1:?usage: dmg.sh <version>}"
STAGE="$(mktemp -d)"
trap 'rm -rf "$STAGE"' EXIT
cp -R dist/Interchange.app "$STAGE/"
ln -s /Applications "$STAGE/Applications"
hdiutil create -volname Interchange -srcfolder "$STAGE" -format UDZO -ov "dist/Interchange-$VERSION.dmg"
