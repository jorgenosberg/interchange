import Foundation
import ServiceManagement

/// The dev build (`DEV=1 ./build.sh`) has its own bundle ID and config directory, so it can run next to a released install.
let isDev = Bundle.main.bundleIdentifier?.hasSuffix(".dev") == true
let configDir = FileManager.default.homeDirectoryForCurrentUser.appendingPathComponent(isDev ? ".config/interchange-dev" : ".config/interchange")

/// App preferences, stored next to rules.json. The file's existence also marks the first run as done.
struct Preferences: Codable, Equatable {
    /// Target ids hidden from the chooser and the rule target menu. Existing rules to them still route.
    var hiddenTargets: [String] = []
    /// Where links that match no rule go. Nil shows the chooser.
    var fallbackTarget: String? = nil
    var fallbackPrivate = false
    /// Strip known tracking parameters (utm_*, fbclid, ...) before routing and opening.
    var cleanTracking = false

    init(hiddenTargets: [String] = [], fallbackTarget: String? = nil, fallbackPrivate: Bool = false, cleanTracking: Bool = false) {
        self.hiddenTargets = hiddenTargets; self.fallbackTarget = fallbackTarget
        self.fallbackPrivate = fallbackPrivate; self.cleanTracking = cleanTracking
    }

    // Tolerant decoding: settings.json from older versions lacks the newer keys.
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        hiddenTargets = try c.decodeIfPresent([String].self, forKey: .hiddenTargets) ?? []
        fallbackTarget = try c.decodeIfPresent(String.self, forKey: .fallbackTarget)
        fallbackPrivate = try c.decodeIfPresent(Bool.self, forKey: .fallbackPrivate) ?? false
        cleanTracking = try c.decodeIfPresent(Bool.self, forKey: .cleanTracking) ?? false
    }
}

enum PrefStore {
    static let file = configDir.appendingPathComponent("settings.json")

    static var exists: Bool { FileManager.default.fileExists(atPath: file.path) }

    static func load() -> Preferences {
        guard let data = try? Data(contentsOf: file) else { return Preferences() }
        return (try? JSONDecoder().decode(Preferences.self, from: data)) ?? Preferences()
    }

    static func save(_ prefs: Preferences) {
        var prefs = prefs
        prefs.hiddenTargets.sort()
        let enc = JSONEncoder()
        enc.outputFormatting = [.prettyPrinted, .withoutEscapingSlashes, .sortedKeys]
        try? FileManager.default.createDirectory(at: file.deletingLastPathComponent(), withIntermediateDirectories: true)
        if let data = try? enc.encode(prefs) { try? data.write(to: file, options: .atomic) }
    }
}

/// Targets to offer in the chooser. Falls back to all of them so hiding everything can't leave an empty chooser.
func visibleTargets(_ all: [Target], hidden: Set<String>) -> [Target] {
    let v = all.filter { !hidden.contains($0.id) }
    return v.isEmpty ? all : v
}

enum LoginItem {
    /// macOS owns this state (users can also change it in System Settings), so read it back instead of storing it.
    static var isOn: Bool {
        switch SMAppService.mainApp.status {
        case .enabled, .requiresApproval: true
        default: false
        }
    }

    static func set(_ on: Bool) {
        if on == isOn { return }
        if on { try? SMAppService.mainApp.register() } else { try? SMAppService.mainApp.unregister() }
    }
}

/// True when macOS started the app as a login item, so it should stay quiet in the menu bar.
func launchedAsLoginItem() -> Bool {
    let d = NSAppleEventManager.shared().currentAppleEvent?.paramDescriptor(forKeyword: AEKeyword(keyAEPropData))
    return d?.enumCodeValue == OSType(keyAELaunchedAsLogInItem)
}
