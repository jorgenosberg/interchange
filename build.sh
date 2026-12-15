#!/bin/sh
# Builds Interchange.app and installs it to ~/Applications.
set -e
cd "$(dirname "$0")"
APP="$HOME/Applications/Interchange.app"
pkill -x Interchange 2>/dev/null || true
mkdir -p "$HOME/Applications"
scripts/bundle.sh "$HOME/Applications"
/System/Library/Frameworks/CoreServices.framework/Frameworks/LaunchServices.framework/Support/lsregister -f "$APP"
echo "Installed $APP"
