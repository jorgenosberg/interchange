import AppKit
import SwiftUI

@Observable
final class SettingsModel {
    var rules: [Rule] = []
    var targets: [Target] = []
    var blocked: [BlockedBrowser] = []
    var hidden: Set<String> = []
    var fallback = ""   // Target id, or "" to show the chooser
    var fallbackPrivate = false
    var cleanTracking = false

    var prefs: Preferences {
        Preferences(hiddenTargets: Array(hidden), fallbackTarget: fallback.isEmpty ? nil : fallback,
                    fallbackPrivate: fallbackPrivate, cleanTracking: cleanTracking)
    }

    var visible: [Target] { visibleTargets(targets, hidden: hidden) }

    func reload() {
        targets = loadTargets()
        blocked = blockedBrowsers
        let p = PrefStore.load()
        hidden = Set(p.hiddenTargets)
        fallback = p.fallbackTarget.flatMap { resolveTarget($0, in: targets)?.id } ?? p.fallbackTarget ?? ""
        fallbackPrivate = p.fallbackPrivate
        cleanTracking = p.cleanTracking
        // Rules from older versions name their target by title; switch them to stable ids.
        rules = RuleStore.load().map { r in
            var r = r
            if let t = resolveTarget(r.target, in: targets) { r.target = t.id }
            return r
        }
    }
}

final class SettingsController {
    private var window: NSWindow?
    private let model = SettingsModel()

    func show() {
        model.reload()
        if window == nil {
            let w = NSWindow(contentViewController: NSHostingController(rootView: SettingsView(model: model)))
            w.title = "Interchange Settings"
            w.styleMask = [.titled, .closable, .miniaturizable, .resizable]
            w.isReleasedWhenClosed = false
            w.setContentSize(NSSize(width: 820, height: 600))
            w.center()
            window = w
        }
        NSApp.activate(ignoringOtherApps: true)
        window?.makeKeyAndOrderFront(nil)
    }
}

struct SettingsView: View {
    @Bindable var model: SettingsModel
    @State private var testURL = ""
    @State private var testSource = ""
    @State private var loginOn = LoginItem.isOn

    private var testContext: LinkContext? {
        var s = testURL.trimmingCharacters(in: .whitespaces)
        guard !s.isEmpty else { return nil }
        if !s.contains("://") { s = "https://" + s }
        guard var url = URL(string: s) else { return nil }
        if model.cleanTracking { url = Interchange.cleanTracking(url) }
        let src = testSource.trimmingCharacters(in: .whitespaces)
        return LinkContext(url: url, sourceBundleID: src.isEmpty ? nil : src, sourceName: src.isEmpty ? nil : src)
    }

    private var testHit: Decision? {
        testContext.map { decide(model.rules, $0, model.targets, fallback: (model.fallback.isEmpty ? nil : model.fallback, model.fallbackPrivate)) }
    }

    private var testRuleIndex: Int? {
        switch testHit {
        case let .open(_, _, rule)?, let .chooser(rule)?: rule
        case nil: nil
        }
    }

    private var fallbackTarget: Target? { resolveTarget(model.fallback, in: model.targets) }

    var body: some View {
        Form {
            Section {
                if model.rules.isEmpty {
                    Text("No rules yet. Every link shows the chooser.")
                        .foregroundStyle(.secondary)
                        .frame(maxWidth: .infinity, alignment: .center)
                        .padding(.vertical, 6)
                }
                ForEach($model.rules) { $rule in
                    // Read the id first: `rule` is a binding into model.rules, so reading it inside removeAll overlaps the mutation and aborts.
                    let ruleID = rule.id
                    RuleRow(rule: $rule, targets: model.targets.filter { !model.hidden.contains($0.id) || $0.id == rule.target }) { model.rules.removeAll { $0.id == ruleID } }
                        .listRowBackground(testRuleIndex.map { model.rules[$0].id == ruleID } == true
                                           ? Color.accentColor.opacity(0.14) : nil)
                }
                .onMove { model.rules.move(fromOffsets: $0, toOffset: $1) }
                Button {
                    model.rules.append(Rule(target: model.visible.first?.id ?? ""))
                } label: {
                    Label("Add rule", systemImage: "plus.circle.fill")
                }
                .buttonStyle(.borderless)
            } header: {
                Text("Rules")
            } footer: {
                FootNote("The first enabled rule that matches decides where a link opens. Drag to reorder. Links that match nothing go to the fallback below, or show the chooser. Holding ⌥ while clicking always shows the chooser.")
            }

            Section {
                Picker("Links that match no rule", selection: $model.fallback) {
                    Text("Show the chooser").tag("")
                    Divider()
                    if !model.fallback.isEmpty, fallbackTarget == nil {
                        Text("Unavailable: \(unavailableName(model.fallback))").tag(model.fallback)
                    }
                    ForEach(model.visible) { t in
                        Label { Text(t.title) } icon: { Image(nsImage: t.menuIcon) }.tag(t.id)
                    }
                }
                if fallbackTarget?.canPrivate == true {
                    Toggle("Open in a private window", isOn: $model.fallbackPrivate)
                }
                Toggle("Remove tracking parameters", isOn: $model.cleanTracking)
            } header: {
                Text("Other links")
            } footer: {
                FootNote("Tracking cleanup strips utm_*, fbclid, gclid and similar parameters before rules run and before the link opens. Nothing else in the URL changes.")
            }

            Section {
                LabeledContent("URL") {
                    TextField("URL", text: $testURL, prompt: Text("jira.example.com/browse/ABC-1"))
                        .labelsHidden().multilineTextAlignment(.trailing)
                }
                LabeledContent("From app") {
                    TextField("From app", text: $testSource, prompt: Text("Optional bundle ID"))
                        .labelsHidden().multilineTextAlignment(.trailing)
                }
                LabeledContent("Result") { result }
            } header: {
                Text("Try a link")
            }

            if let id = UserDefaults.standard.string(forKey: "lastSourceID") {
                let name = UserDefaults.standard.string(forKey: "lastSourceName") ?? id
                Section {
                    HStack(alignment: .top, spacing: 10) {
                        Image(systemName: "info.circle").foregroundStyle(.secondary).font(.title3)
                        VStack(alignment: .leading, spacing: 2) {
                            Text("Tip: route by source app").font(.headline)
                            Text("Your last link came from \(name) (\(id)). A Source app rule can send everything from that app to one profile.")
                                .font(.callout).foregroundStyle(.secondary)
                                .fixedSize(horizontal: false, vertical: true)
                        }
                        Spacer(minLength: 12)
                        Button("Add rule") {
                            model.rules.append(Rule(field: .sourceApp, op: .equals, value: id, target: model.visible.first?.id ?? ""))
                        }
                    }
                    .padding(.vertical, 4)
                }
            }

            Section {
                Toggle("Open at login", isOn: Binding(get: { loginOn }, set: { LoginItem.set($0); loginOn = LoginItem.isOn }))
            } header: {
                Text("General")
            }

            ProfileAccessSection(blocked: model.blocked) { model.reload() }

            Section {
                TargetToggles(targets: model.targets, hidden: $model.hidden)
            } header: {
                Text("Browsers and profiles")
            } footer: {
                FootNote("Ticked ones are offered in the chooser and the rule menu. Rules that already point at an unticked one keep working.")
            }
        }
        .formStyle(.grouped)
        .frame(minWidth: 760, minHeight: 480)
        .onAppear { loginOn = LoginItem.isOn }
        .onChange(of: model.rules) { _, new in RuleStore.save(new) }
        .onChange(of: model.prefs) { _, new in PrefStore.save(new) }
    }

    @ViewBuilder private var result: some View {
        if testContext == nil {
            Text("Enter a URL").foregroundStyle(.secondary)
        } else {
            switch testHit {
            case let .open(t, priv, rule)?:
                Label("\(rule.map { "Rule \($0 + 1)" } ?? "Fallback"), opens in \(t.title)\(priv ? " (private)" : "")", systemImage: "checkmark.circle.fill")
                    .foregroundStyle(.green)
            case let .chooser(rule)?:
                Text(rule.map { "Rule \($0 + 1), shows the chooser" } ?? "No match, shows the chooser").foregroundStyle(.secondary)
            case nil: EmptyView()
            }
        }
    }
}

private struct RuleRow: View {
    @Binding var rule: Rule
    let targets: [Target]
    let onDelete: () -> Void

    private var field: Binding<Field> {
        Binding(get: { rule.field }, set: { f in
            if f.operators.count > 1, rule.field.operators.count == 1 { rule.op = .contains }
            if !f.operators.contains(rule.op) { rule.op = f.operators[0] }
            rule.field = f
        })
    }

    /// The target isn't in the list (hidden browsers stay listed, so this means unreadable or removed).
    private var notListed: Bool {
        !rule.target.isEmpty && rule.target != chooserTarget && !targets.contains { $0.id == rule.target }
    }
    /// Not listed and can't be rebuilt either: the rule is skipped when matching.
    private var broken: Bool { notListed && rememberedTarget(rule.target) == nil }

    var body: some View {
        HStack(spacing: 10) {
            Toggle("Enabled", isOn: $rule.enabled)
                .labelsHidden().toggleStyle(.switch).controlSize(.mini)

            Picker("Field", selection: field) {
                ForEach(Field.allCases) { Text($0.label).tag($0) }
            }
            .labelsHidden().fixedSize()

            if rule.field.operators.count > 1 {
                Picker("Operator", selection: $rule.op) {
                    ForEach(rule.field.operators) { Text($0.label(for: rule.field)).tag($0) }
                }
                .labelsHidden().fixedSize()
            } else {
                Text(rule.op.label(for: rule.field)).foregroundStyle(.secondary)
            }

            TextField("Value", text: $rule.value, prompt: Text(rule.field.placeholder))
                .labelsHidden()
                .textFieldStyle(.plain)
                .foregroundStyle(rule.regexError == nil ? Color.primary : Color.red)
                .padding(.horizontal, 8).padding(.vertical, 4)
                .background(.quaternary.opacity(0.6), in: RoundedRectangle(cornerRadius: 6, style: .continuous))
                .help(rule.regexError ?? "")

            if rule.field == .sourceApp {
                Button { chooseApp() } label: { Image(systemName: "app.dashed") }
                    .buttonStyle(.borderless).help("Choose an app")
            }

            Image(systemName: "arrow.right").foregroundStyle(.tertiary)

            if broken {
                Image(systemName: "exclamationmark.triangle.fill").foregroundStyle(.orange)
                    .help("This profile can't be found, so this rule is skipped. Pick another browser or profile, or allow access under Profile access.")
            }

            Picker("Open in", selection: $rule.target) {
                Text("Show the chooser").tag(chooserTarget)
                Divider()
                if notListed {
                    Text(rememberedTarget(rule.target)?.title ?? "Unavailable: \(unavailableName(rule.target))").tag(rule.target)
                    Divider()
                }
                ForEach(targets) { t in
                    Label { Text(t.title) } icon: { Image(nsImage: t.menuIcon) }.tag(t.id)
                }
            }
            .labelsHidden()
            .frame(minWidth: 140, maxWidth: 230)

            if targets.first(where: { $0.id == rule.target })?.canPrivate == true {
                Toggle(isOn: $rule.privateWindow) { Image(systemName: "eye.slash") }
                    .toggleStyle(.button).buttonStyle(.borderless)
                    .foregroundStyle(rule.privateWindow ? Color.accentColor : Color.secondary)
                    .help("Open in a private window")
            }

            Button(action: onDelete) { Image(systemName: "xmark.circle.fill") }
                .buttonStyle(.borderless).foregroundStyle(.tertiary).help("Delete rule")
        }
        .opacity(rule.enabled ? 1 : 0.5)
        .padding(.vertical, 2)
        .contextMenu { Button("Delete", role: .destructive, action: onDelete) }
    }

    private func chooseApp() {
        let panel = NSOpenPanel()
        panel.allowedContentTypes = [.application]
        panel.directoryURL = URL(fileURLWithPath: "/Applications")
        if panel.runModal() == .OK, let url = panel.url, let id = Bundle(url: url)?.bundleIdentifier { rule.value = id }
    }
}

/// Section footnote. Styled explicitly because a grouped Form on macOS otherwise renders footers
/// trailing-aligned in the primary color.
struct FootNote: View {
    let text: String
    init(_ text: String) { self.text = text }
    var body: some View {
        Text(text)
            .font(.callout)
            .foregroundStyle(.secondary)
            .multilineTextAlignment(.leading)
            .frame(maxWidth: .infinity, alignment: .leading)
            .fixedSize(horizontal: false, vertical: true)
    }
}
