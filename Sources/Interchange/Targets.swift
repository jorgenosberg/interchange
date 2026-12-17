import AppKit
import SQLite3

struct Target: Identifiable {
    let id: String
    let title: String
    let icon: NSImage
    let open: (URL) -> Void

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

private func run(_ exe: URL, _ args: [String]) {
    let p = Process()
    p.executableURL = exe
    p.arguments = args
    try? p.run()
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

    for appURL in apps {
        let bundle = Bundle(url: appURL)
        let id = bundle?.bundleIdentifier ?? ""
        let name = FileManager.default.displayName(atPath: appURL.path)
        let icon = ws.icon(forFile: appURL.path)
        let exe = bundle?.executableURL

        if id == "org.mozilla.firefox", let exe, case let profiles = firefoxProfiles(), !profiles.isEmpty {
            for p in profiles {
                out.append(Target(id: "\(id)|\(p.path)", title: "\(name) · \(p.name)", icon: icon) { url in
                    run(exe, ["--profile", p.path, url.absoluteString])
                })
            }
        } else if let dir = chromiumSupportDirs[id], let exe, case let profiles = chromiumProfiles(dir), profiles.count > 1 {
            for p in profiles {
                out.append(Target(id: "\(id)|\(p.dir)", title: "\(name) · \(p.name)", icon: icon) { url in
                    run(exe, ["--profile-directory=\(p.dir)", url.absoluteString])
                })
            }
        } else {
            out.append(Target(id: id.isEmpty ? appURL.path : id, title: name, icon: icon) { url in
                ws.open([url], withApplicationAt: appURL, configuration: NSWorkspace.OpenConfiguration())
            })
        }
    }
    return out.sorted { $0.title.localizedCaseInsensitiveCompare($1.title) == .orderedAscending }
}
