#!/bin/sh
# Builds Interchange.app and installs it to ~/Applications.
set -e
cd "$(dirname "$0")"
swift build -c release
APP="$HOME/Applications/Interchange.app"
pkill -x Interchange 2>/dev/null || true
rm -rf "$APP"
mkdir -p "$APP/Contents/MacOS"
cp .build/release/Interchange "$APP/Contents/MacOS/"
cp Info.plist "$APP/Contents/"
codesign --force --sign - "$APP"
/System/Library/Frameworks/CoreServices.framework/Frameworks/LaunchServices.framework/Support/lsregister -f "$APP"
echo "Installed $APP"
