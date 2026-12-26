<p align="center"><img src="docs/icon.png" width="128" alt="Interchange icon"></p>

<h1 align="center">Interchange</h1>

A small app for macOS and Android that acts as your default browser and sends each link to the right browser and profile. Rules route links automatically, and anything without a match shows a chooser.

Interchange lists every installed browser that handles web links. Firefox profiles (including the newer profile groups) and Chromium profiles (Chrome, Brave, Edge, Vivaldi) show up as separate entries.

> [!NOTE]
> **macOS 27 (Golden Gate):** macOS now blocks apps from reading other browsers' application folders. Interchange needs your permission to read each browser's folder before it can list that browser's profiles. Settings shows a "Profile access" section with an **Allow access** button for each blocked browser. Pick the folder it opens and the profiles appear. Rules you already made keep working without it.

## Install

    brew install --cask jorgenosberg/tap/interchange

Or download the DMG from the [latest release](https://github.com/jorgenosberg/interchange/releases/latest) and drag Interchange to Applications. The app is not notarized yet, so macOS blocks the first launch of the DMG version. Right-click the app and choose Open, or run `xattr -dr com.apple.quarantine /Applications/Interchange.app`. The Homebrew install does this for you.

Launch it once. A short welcome window sets the default browser, picks which browsers and profiles to offer, and turns on open at login.

## Android

Download `Interchange-<version>.apk` from the newest `android-v` entry in the [releases](https://github.com/jorgenosberg/interchange/releases) and open it on the phone (Android 10 or later). Open Interchange and tap **Set as default**.

Rules, the fallback browser, hidden browsers and tracking cleanup work as on the Mac. The differences:

- The chooser lists browsers, not profiles.
- Firefox has a **Private** button. Chrome has a **Temporary tab** button: its data is deleted when you close it, but it is not incognito. Chrome doesn't let other apps open a link in incognito.
- Share a link to Interchange to get the chooser despite the rules.
- Source app rules can use any app with a launcher icon, picked from a list, or a package name you type in. Some apps don't say who they are.
- Mac rules can't be copied over, since browser IDs differ.

Links never reach Interchange if an app shows them in its own web view, sends them straight to a particular browser, or if another app has claimed them (YouTube, for example).

## Rules

This describes the Mac app. Open Settings from the menu bar icon (or ⌘,). A rule is a field, an operator and a value, pointing at a browser or profile. The first enabled rule that matches wins.

Fields: URL, host, domain (including subdomains), subdomain, path, query parameter, scheme, and source app (the app the link was clicked in). Operators: contains, is, starts with, ends with, matches regex. The "Try a link" box shows which rule would handle a URL. Hold ⌥ while clicking a link to skip the rules and see the chooser.

A rule can also show the chooser for matching links ("Show the chooser" as the target), or open a browser or profile in a private window (the eye icon). Private windows work in Firefox, Chrome, Brave, Edge and Vivaldi. In the chooser, hold ⇧ while picking to open in a private window.

"Other links" in Settings sends every link that matches no rule to one browser or profile, instead of showing the chooser. It also has an opt-in switch that strips tracking parameters (`utm_*`, `fbclid`, `gclid` and similar) before rules run and before the link opens.

Rules are stored in `~/.config/interchange/rules.json`. Settings also lets you hide browsers and profiles from the chooser and turn open at login on or off. Those choices are stored in `settings.json` in the same folder.

## Build

Needs Xcode and macOS 14 or later.

    ./build.sh

This builds a universal release binary, installs `~/Applications/Interchange.app` and registers it. Run the tests with `swift test`.

`DEV=1 ./build.sh` installs a separate "Interchange Dev" with its own bundle ID and config folder (`~/.config/interchange-dev`), so it can run next to a released install.

### Android

Needs the Android SDK and JDK 17 or later.

    cd android
    ./gradlew testDebugUnitTest
    ./gradlew installDebug    # "Interchange Dev", next to a released install

## Releases

Commits use the conventional format. The Mac and Android apps have separate versions, changelogs and release PRs, which pushes to main keep up to date (release-please). A commit that only touches `android/` counts for Android. Anything outside it counts for the Mac app, so put Android README changes in their own `docs:` commit.

Merging the Mac PR tags `v<version>`, builds the DMG on GitHub Actions, attaches it, and updates the cask in `jorgenosberg/homebrew-tap`. Merging the Android PR tags `android-v<version>` and attaches the signed APK.

The workflow needs these secrets: `HOMEBREW_TAP_GITHUB_TOKEN` with write access to the tap, `ANDROID_KEYSTORE_BASE64` (the signing keystore, key alias `interchange`) and `ANDROID_KEYSTORE_PASSWORD`. Keep a copy of the keystore. Without it, an update can only be installed by uninstalling first.

## Notes

Source app detection depends on macOS reporting which process sent the link. Some apps open links through a helper, in which case the source can be missing.
