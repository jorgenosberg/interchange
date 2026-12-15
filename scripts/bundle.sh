#!/bin/sh
# Builds a universal, ad-hoc signed Interchange.app into the given directory.
# DEV=1 builds "Interchange Dev.app" with its own bundle ID, executable and config directory.
set -e
cd "$(dirname "$0")/.."
DEST="${1:?usage: bundle.sh <dest-dir>}"
ARCHS="--arch arm64 --arch x86_64"
swift build -c release $ARCHS
if [ -n "$DEV" ]; then APP="$DEST/Interchange Dev.app"; else APP="$DEST/Interchange.app"; fi
rm -rf "$APP"
mkdir -p "$APP/Contents/MacOS"
cp "$(swift build -c release $ARCHS --show-bin-path)/Interchange" "$APP/Contents/MacOS/"
# SwiftPM records the deployment target as the SDK version, which makes macOS 26 use the pre-Liquid Glass look.
BIN="$APP/Contents/MacOS/Interchange"
vtool -set-build-version macos 14.0 "$(xcrun --show-sdk-version)" -replace -output "$BIN.tmp" "$BIN"
mv "$BIN.tmp" "$BIN"
cp Info.plist "$APP/Contents/"
if [ -n "$DEV" ]; then
  mv "$APP/Contents/MacOS/Interchange" "$APP/Contents/MacOS/InterchangeDev"
  for kv in "CFBundleIdentifier io.github.jorgenosberg.interchange.dev" "CFBundleExecutable InterchangeDev" \
            "CFBundleName Interchange Dev" "CFBundleDisplayName Interchange Dev"; do
    /usr/libexec/PlistBuddy -c "Set :${kv%% *} ${kv#* }" "$APP/Contents/Info.plist"
  done
fi
mkdir -p "$APP/Contents/Resources"
xcrun actool Resources/Assets.xcassets Resources/AppIcon.icon --compile "$APP/Contents/Resources" \
  --platform macosx --minimum-deployment-target 14.0 --app-icon AppIcon \
  --output-partial-info-plist "$(mktemp)" >/dev/null
if [ -n "$BUILD_NUMBER" ]; then
  /usr/libexec/PlistBuddy -c "Set :CFBundleVersion $BUILD_NUMBER" "$APP/Contents/Info.plist"
fi
codesign --force --sign - "$APP"
