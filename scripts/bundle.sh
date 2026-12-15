#!/bin/sh
# Builds a universal, ad-hoc signed Interchange.app into the given directory.
set -e
cd "$(dirname "$0")/.."
DEST="${1:?usage: bundle.sh <dest-dir>}"
ARCHS="--arch arm64 --arch x86_64"
swift build -c release $ARCHS
APP="$DEST/Interchange.app"
rm -rf "$APP"
mkdir -p "$APP/Contents/MacOS"
cp "$(swift build -c release $ARCHS --show-bin-path)/Interchange" "$APP/Contents/MacOS/"
cp Info.plist "$APP/Contents/"
mkdir -p "$APP/Contents/Resources"
xcrun actool Resources/Assets.xcassets Resources/AppIcon.icon --compile "$APP/Contents/Resources" \
  --platform macosx --minimum-deployment-target 14.0 --app-icon AppIcon \
  --output-partial-info-plist "$(mktemp)" >/dev/null
if [ -n "$BUILD_NUMBER" ]; then
  /usr/libexec/PlistBuddy -c "Set :CFBundleVersion $BUILD_NUMBER" "$APP/Contents/Info.plist"
fi
codesign --force --sign - "$APP"
