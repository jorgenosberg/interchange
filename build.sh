#!/bin/sh
# Builds Interchange.app and installs it to ~/Applications.
# DEV=1 ./build.sh installs a separate "Interchange Dev" next to a released install.
set -e
cd "$(dirname "$0")"
if [ -n "$DEV" ]; then NAME="Interchange Dev"; PROC=InterchangeDev; else NAME=Interchange; PROC=Interchange; fi
APP="$HOME/Applications/$NAME.app"
pkill -x "$PROC" 2>/dev/null || true
mkdir -p "$HOME/Applications"
scripts/bundle.sh "$HOME/Applications"
/System/Library/Frameworks/CoreServices.framework/Frameworks/LaunchServices.framework/Support/lsregister -f "$APP"
echo "Installed $APP"
