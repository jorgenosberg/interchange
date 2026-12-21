import Foundation

enum Field: String, Codable, CaseIterable, Identifiable {
    case url, host, domain, subdomain, path, queryParam, scheme, sourceApp
    var id: String { rawValue }

    var label: String {
        switch self {
        case .url: "URL"
        case .host: "Host"
        case .domain: "Domain"
        case .subdomain: "Subdomain"
        case .path: "Path"
        case .queryParam: "Query parameter"
        case .scheme: "Scheme"
        case .sourceApp: "Source app"
        }
    }

    var placeholder: String {
        switch self {
        case .url: "https://example.com/…"
        case .host: "jira.example.com"
        case .domain: "example.com"
        case .subdomain: "jira"
        case .path: "/orgs/acme"
        case .queryParam: "key or key=value"
        case .scheme: "https"
        case .sourceApp: "com.tinyspeck.slackmacgap"
        }
    }

    var operators: [Op] {
        switch self {
        case .domain, .queryParam: [.equals]
        default: Op.allCases
        }
    }
}

enum Op: String, Codable, CaseIterable, Identifiable {
    case contains, equals, startsWith, endsWith, regex
    var id: String { rawValue }

    func label(for field: Field) -> String {
        switch (field, self) {
        case (.domain, _): "is or under"
        case (.queryParam, _): "has"
        case (_, .contains): "contains"
        case (_, .equals): "is"
        case (_, .startsWith): "starts with"
        case (_, .endsWith): "ends with"
        case (_, .regex): "matches regex"
        }
    }
}

struct Rule: Codable, Identifiable, Equatable {
    var id = UUID()
    var enabled = true
    var field: Field = .domain
    var op: Op = .equals
    var value = ""
    /// A Target.id. Rules written by older versions hold a display title instead; see resolveTarget.
    /// Or `chooserTarget`, to show the chooser for matching links.
    var target = ""
    var privateWindow = false

    init(field: Field = .domain, op: Op = .equals, value: String = "", target: String = "", enabled: Bool = true, privateWindow: Bool = false) {
        self.field = field; self.op = op; self.value = value; self.target = target; self.enabled = enabled
        self.privateWindow = privateWindow
    }

    private enum Keys: String, CodingKey { case enabled, field, op, value, target, contains, privateWindow }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: Keys.self)
        target = try c.decodeIfPresent(String.self, forKey: .target) ?? ""
        enabled = (try? c.decodeIfPresent(Bool.self, forKey: .enabled)) ?? true
        privateWindow = (try? c.decodeIfPresent(Bool.self, forKey: .privateWindow)) ?? false
        if let legacy = try c.decodeIfPresent(String.self, forKey: .contains), !c.contains(.value) {
            field = .url; op = .contains; value = legacy   // v1 format: { contains, target }
        } else {
            field = (try? c.decodeIfPresent(Field.self, forKey: .field)) ?? .url
            op = (try? c.decodeIfPresent(Op.self, forKey: .op)) ?? .contains
            value = try c.decodeIfPresent(String.self, forKey: .value) ?? ""
        }
    }

    func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: Keys.self)
        try c.encode(enabled, forKey: .enabled)
        try c.encode(field, forKey: .field)
        try c.encode(op, forKey: .op)
        try c.encode(value, forKey: .value)
        try c.encode(target, forKey: .target)
        try c.encode(privateWindow, forKey: .privateWindow)
    }

    var usesRegex: Bool { op == .regex && field.operators.contains(.regex) }

    var regexError: String? {
        guard usesRegex, !value.isEmpty else { return nil }
        do { _ = try NSRegularExpression(pattern: value) } catch { return "Invalid regular expression" }
        return nil
    }
}

enum RuleStore {
    static let file = configDir.appendingPathComponent("rules.json")

    static func decode(_ data: Data) -> [Rule] { (try? JSONDecoder().decode([Rule].self, from: data)) ?? [] }

    static func load() -> [Rule] {
        guard let data = try? Data(contentsOf: file) else { return [] }
        return decode(data)
    }

    static func save(_ rules: [Rule]) {
        let enc = JSONEncoder()
        enc.outputFormatting = [.prettyPrinted, .withoutEscapingSlashes, .sortedKeys]
        try? FileManager.default.createDirectory(at: file.deletingLastPathComponent(), withIntermediateDirectories: true)
        if let data = try? enc.encode(rules) { try? data.write(to: file, options: .atomic) }
    }
}

// MARK: - Matching (pure, no UI)

struct LinkContext {
    var url: URL
    var sourceBundleID: String? = nil
    var sourceName: String? = nil
}

func compare(_ subject: String, _ op: Op, _ value: String) -> Bool {
    let v = op == .regex ? value : value.trimmingCharacters(in: .whitespaces)
    guard !v.isEmpty else { return false }
    switch op {
    case .contains: return subject.range(of: v, options: [.caseInsensitive, .diacriticInsensitive]) != nil
    case .equals: return subject.compare(v, options: [.caseInsensitive, .diacriticInsensitive]) == .orderedSame
    case .startsWith: return subject.range(of: v, options: [.anchored, .caseInsensitive, .diacriticInsensitive]) != nil
    case .endsWith: return subject.range(of: v, options: [.anchored, .backwards, .caseInsensitive, .diacriticInsensitive]) != nil
    case .regex:
        guard let re = try? NSRegularExpression(pattern: v, options: .caseInsensitive) else { return false }
        return re.firstMatch(in: subject, range: NSRange(subject.startIndex..., in: subject)) != nil
    }
}

/// Labels left of the registrable domain. Without a public suffix list, this assumes two labels
/// (three for common country forms like example.co.uk).
func subdomain(of host: String) -> String {
    let labels = host.split(separator: ".").map(String.init)
    if labels.allSatisfy({ Int($0) != nil }) { return "" }   // IPv4
    var keep = 2
    if let tld = labels.last, tld.count == 2, labels.count >= 2,
       ["co", "com", "org", "net", "gov", "ac", "edu"].contains(labels[labels.count - 2]) { keep = 3 }
    guard labels.count > keep else { return "" }
    return labels.dropLast(keep).joined(separator: ".")
}

func matches(_ rule: Rule, _ ctx: LinkContext) -> Bool {
    var host = (ctx.url.host ?? "").lowercased()
    if host.hasSuffix(".") { host.removeLast() }
    let v = rule.value.trimmingCharacters(in: .whitespaces)
    switch rule.field {
    case .url: return compare(ctx.url.absoluteString, rule.op, rule.value)
    case .host: return compare(host, rule.op, rule.value)
    case .subdomain: return compare(subdomain(of: host), rule.op, rule.value)
    case .path: return compare(ctx.url.path, rule.op, rule.value)
    case .scheme: return compare(ctx.url.scheme ?? "", rule.op, rule.value)
    case .domain:
        var d = v.lowercased()
        while d.hasPrefix("*") || d.hasPrefix(".") { d.removeFirst() }
        return !d.isEmpty && (host == d || host.hasSuffix("." + d))   // dot boundary: not "notacme.no"
    case .queryParam:
        guard !v.isEmpty, let items = URLComponents(url: ctx.url, resolvingAgainstBaseURL: false)?.queryItems else { return false }
        let parts = v.split(separator: "=", maxSplits: 1, omittingEmptySubsequences: false).map(String.init)
        return items.contains { item in
            guard item.name.caseInsensitiveCompare(parts[0]) == .orderedSame else { return false }
            return parts.count == 1 || (item.value ?? "").caseInsensitiveCompare(parts[1]) == .orderedSame
        }
    case .sourceApp:
        return [ctx.sourceBundleID, ctx.sourceName].compactMap { $0 }.contains { compare($0, rule.op, rule.value) }
    }
}

/// Index of the first enabled rule that matches and that `canRoute` accepts (for example, its target exists).
func firstMatch(_ rules: [Rule], _ ctx: LinkContext, canRoute: (Rule) -> Bool = { _ in true }) -> Int? {
    rules.firstIndex { $0.enabled && matches($0, ctx) && canRoute($0) }
}

func resolveTarget(_ key: String, in targets: [Target]) -> Target? {
    targets.first { $0.id == key } ?? targets.first { $0.title == key } ?? rememberedTarget(key)
}

/// Rule target meaning "show the chooser".
let chooserTarget = "__chooser__"

enum Decision {
    case open(Target, private: Bool, rule: Int?)   // rule is nil for the fallback
    case chooser(rule: Int?)
}

func decide(_ rules: [Rule], _ ctx: LinkContext, _ targets: [Target], fallback: (target: String?, private: Bool) = (nil, false)) -> Decision {
    let i = firstMatch(rules, ctx, canRoute: { $0.target == chooserTarget || resolveTarget($0.target, in: targets) != nil })
    if let i {
        if rules[i].target == chooserTarget { return .chooser(rule: i) }
        if let t = resolveTarget(rules[i].target, in: targets) { return .open(t, private: rules[i].privateWindow && t.canPrivate, rule: i) }
    }
    if let key = fallback.target, let t = resolveTarget(key, in: targets) {
        return .open(t, private: fallback.private && t.canPrivate, rule: nil)
    }
    return .chooser(rule: nil)
}

// MARK: - Tracking cleanup

private let trackingParams: Set<String> = [
    "fbclid", "gclid", "dclid", "gbraid", "wbraid", "msclkid", "yclid", "twclid", "ttclid", "li_fat_id",
    "igshid", "mc_eid", "mc_cid", "_hsenc", "_hsmi", "mkt_tok", "ref_src", "ref_url", "vero_id", "oly_enc_id", "oly_anon_id",
]

/// Removes known tracking query parameters. Leaves everything else, including the order of the rest, alone.
func cleanTracking(_ url: URL) -> URL {
    guard var c = URLComponents(url: url, resolvingAgainstBaseURL: false), let items = c.queryItems else { return url }
    let kept = items.filter { i in
        let n = i.name.lowercased()
        return !(n.hasPrefix("utm_") || trackingParams.contains(n))
    }
    guard kept.count != items.count else { return url }
    c.queryItems = kept.isEmpty ? nil : kept
    return c.url ?? url
}
