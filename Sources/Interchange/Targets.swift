import AppKit
import SQLite3

struct Target: Identifiable {
    let id: String
    let title: String
    let icon: NSImage
    /// Whether `open` can honor `private: true`.
    var canPrivate = false
    let open: (URL, Bool) -> Void

    var menuIcon: NSImage {
        let i = icon.copy() as! NSImage
        i.size = NSSize(width: 16, height: 16)
        return i
    }
}

private let support = FileManager.default.homeDirectoryForCurrentUser
    .appendingPathComponent("Library/Application Support")

// Chromium browsers keep profiles in "Local State" under their support dir.
private let chromiumSupportDirs: [String: String] = [
    "com.google.Chrome": "Google/Chrome",
    "com.brave.Browser": "BraveSoftware/Brave-Browser",
    "com.microsoft.edgemac": "Microsoft Edge",
    "com.vivaldi.Vivaldi": "Vivaldi",
]

// Flag that opens a private window. Safari has none, so it stays out.
private let privateFlags: [String: String] = [
    "org.mozilla.firefox": "--private-window",
    "com.google.Chrome": "--incognito",
    "com.brave.Browser": "--incognito",
    "com.vivaldi.Vivaldi": "--incognito",
    "com.microsoft.edgemac": "--inprivate",
]

private func run(_ exe: URL, _ args: [String]) {
    let p = Process()
    p.executableURL = exe
    p.arguments = args
    try? p.run()
}

/// A browser whose profile folder macOS refuses to let us read (macOS 27 protects these).
struct BlockedBrowser: Identifiable {
    let id: String
    let name: String
    let folder: URL
}

/// Set by `loadTargets`: installed browsers whose profile list we couldn't read.
var blockedBrowsers: [BlockedBrowser] = []

private func isBlocked(_ dir: URL) -> Bool {
    FileManager.default.fileExists(atPath: dir.path) && (try? FileManager.default.contentsOfDirectory(atPath: dir.path)) == nil
}

/// Asks the user to pick the browser's folder; a folder the user picks is normally readable afterwards.
@discardableResult
func requestAccess(_ b: BlockedBrowser) -> Bool {
    let panel = NSOpenPanel()
    panel.directoryURL = b.folder
    panel.canChooseDirectories = true
    panel.canChooseFiles = false
    panel.prompt = "Allow Access"
    panel.message = "Choose the \u{201C}\(b.folder.lastPathComponent)\u{201D} folder so Interchange can list \(b.name) profiles."
    NSApp.activate(ignoringOtherApps: true)
    guard panel.runModal() == .OK else { return false }
    return !isBlocked(b.folder)
}

/// Short, readable name for a target id that no longer resolves ("Profile 6" instead of the full path).
func unavailableName(_ key: String) -> String {
    let rest = key.split(separator: "|", maxSplits: 1).last.map(String.init) ?? key
    return (rest as NSString).lastPathComponent
}

/// Rebuilds a profile target from its stored id, so rules keep working when the profile list can't be read.
func rememberedTarget(_ key: String) -> Target? {
    let parts = key.split(separator: "|", maxSplits: 1).map(String.init)
    guard parts.count == 2, let appURL = NSWorkspace.shared.urlForApplication(withBundleIdentifier: parts[0]),
          let exe = Bundle(url: appURL)?.executableURL else { return nil }
    let base: [String], profileDir: String
    if parts[0] == "org.mozilla.firefox" { base = ["--profile", parts[1]]; profileDir = parts[1] }
    else if let dir = chromiumSupportDirs[parts[0]] {
        base = ["--profile-directory=\(parts[1])"]
        profileDir = support.appendingPathComponent(dir).appendingPathComponent(parts[1]).path
    } else { return nil }
    // Both browsers create a missing profile on launch, so only rebuild ones that still exist.
    guard FileManager.default.fileExists(atPath: profileDir) else { return nil }
    let flag = privateFlags[parts[0]]
    let name = FileManager.default.displayName(atPath: appURL.path)
    return Target(id: key, title: "\(name) \u{00B7} \((parts[1] as NSString).lastPathComponent)",
                  icon: NSWorkspace.shared.icon(forFile: appURL.path), canPrivate: flag != nil) { url, priv in
        run(exe, base + (priv ? [flag].compactMap { $0 } : []) + [url.absoluteString])
    }
}

private func firefoxProfiles() -> [(name: String, path: String)] {
    let firefox = support.appendingPathComponent("Firefox")
    let groups = firefox.appendingPathComponent("Profile Groups")
    let files = (try? FileManager.default.contentsOfDirectory(atPath: groups.path)) ?? []
    var out: [(String, String)] = []
    for f in files where f.hasSuffix(".sqlite") {
        var db: OpaquePointer?
        guard sqlite3_open_v2(groups.appendingPathComponent(f).path, &db, SQLITE_OPEN_READONLY, nil) == SQLITE_OK else {
            sqlite3_close(db)
            continue
        }
        defer { sqlite3_close(db) }
        var stmt: OpaquePointer?
        guard sqlite3_prepare_v2(db, "SELECT path, name FROM Profiles", -1, &stmt, nil) == SQLITE_OK else { continue }
        defer { sqlite3_finalize(stmt) }
        while sqlite3_step(stmt) == SQLITE_ROW {
            guard let p = sqlite3_column_text(stmt, 0), let n = sqlite3_column_text(stmt, 1) else { continue }
            out.append((String(cString: n), firefox.appendingPathComponent(String(cString: p)).path))
        }
    }
    return out.sorted { $0.0.localizedCaseInsensitiveCompare($1.0) == .orderedAscending }
}

private func chromiumProfiles(_ dir: String) -> [(name: String, dir: String)] {
    let state = support.appendingPathComponent(dir).appendingPathComponent("Local State")
    guard let data = try? Data(contentsOf: state),
          let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
          let cache = (json["profile"] as? [String: Any])?["info_cache"] as? [String: [String: Any]]
    else { return [] }
    return cache.map { (($0.value["name"] as? String) ?? $0.key, $0.key) }
        .sorted { $0.0.localizedCaseInsensitiveCompare($1.0) == .orderedAscending }
}

func loadTargets() -> [Target] {
    let ws = NSWorkspace.shared
    let myID = Bundle.main.bundleIdentifier?.replacingOccurrences(of: ".dev", with: "")
    let apps = ws.urlsForApplications(toOpen: URL(string: "https://example.com")!).filter {
        guard let id = Bundle(url: $0)?.bundleIdentifier else { return true }
        return id.replacingOccurrences(of: ".dev", with: "") != myID
    }
    var out: [Target] = []
    var blocked: [BlockedBrowser] = []
    defer { blockedBrowsers = blocked }

    for appURL in apps {
        let bundle = Bundle(url: appURL)
        let id = bundle?.bundleIdentifier ?? ""
        let name = FileManager.default.displayName(atPath: appURL.path)
        let icon = ws.icon(forFile: appURL.path)
        let exe = bundle?.executableURL
        let flag = exe == nil ? nil : privateFlags[id]
        func args(_ base: [String], _ url: URL, _ priv: Bool) -> [String] {
            base + (priv ? [flag].compactMap { $0 } : []) + [url.absoluteString]
        }

        let folder = id == "org.mozilla.firefox" ? support.appendingPathComponent("Firefox")
            : chromiumSupportDirs[id].map { support.appendingPathComponent($0) }
        if let folder, isBlocked(folder) { blocked.append(BlockedBrowser(id: id, name: name, folder: folder)) }

        if id == "org.mozilla.firefox", let exe, case let profiles = firefoxProfiles(), !profiles.isEmpty {
            for p in profiles {
                out.append(Target(id: "\(id)|\(p.path)", title: "\(name) · \(p.name)", icon: icon, canPrivate: true) { url, priv in
                    run(exe, args(["--profile", p.path], url, priv))
                })
            }
        } else if let dir = chromiumSupportDirs[id], let exe, case let profiles = chromiumProfiles(dir), profiles.count > 1 {
            for p in profiles {
                out.append(Target(id: "\(id)|\(p.dir)", title: "\(name) · \(p.name)", icon: icon, canPrivate: true) { url, priv in
                    run(exe, args(["--profile-directory=\(p.dir)"], url, priv))
                })
            }
        } else {
            out.append(Target(id: id.isEmpty ? appURL.path : id, title: name, icon: icon, canPrivate: flag != nil) { url, priv in
                if priv, let exe { run(exe, args([], url, true)) }
                else { ws.open([url], withApplicationAt: appURL, configuration: NSWorkspace.OpenConfiguration()) }
            })
        }
    }
    return out.sorted { $0.title.localizedCaseInsensitiveCompare($1.title) == .orderedAscending }
}
