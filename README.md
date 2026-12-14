# Interchange

A small macOS app that acts as your default browser and sends each link to the right browser and profile. Rules route links automatically, and anything without a match shows a chooser.

Interchange lists every installed browser that handles web links. Firefox profiles (including the newer profile groups) and Chromium profiles (Chrome, Brave, Edge, Vivaldi) show up as separate entries.

## Rules

Open Settings from the menu bar icon (or ⌘,). A rule is a field, an operator and a value, pointing at a browser or profile. The first enabled rule that matches wins.

Fields: URL, host, domain (including subdomains), subdomain, path, query parameter, scheme, and source app (the app the link was clicked in). Operators: contains, is, starts with, ends with, matches regex. The "Try a link" box shows which rule would handle a URL. Hold ⌥ while clicking a link to skip the rules and see the chooser.

Rules are stored in `~/.config/interchange/rules.json`.

## Build

Needs Xcode and macOS 14 or later.

    ./build.sh

This builds a release binary, installs `~/Applications/Interchange.app` and registers it. Launch it once and confirm the "default browser" prompt. Run the tests with `swift test`.

## Notes

Source app detection depends on macOS reporting which process sent the link. Some apps open links through a helper, in which case the source can be missing.
