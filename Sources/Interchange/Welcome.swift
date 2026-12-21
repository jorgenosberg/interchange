import AppKit
import SwiftUI

func isDefaultBrowser() -> Bool {
    ["http", "https"].allSatisfy {
        NSWorkspace.shared.urlForApplication(toOpen: URL(string: "\($0)://example.com")!) == Bundle.main.bundleURL
    }
}

func makeDefaultBrowser() {
    for scheme in ["http", "https"] {
        NSWorkspace.shared.setDefaultApplication(at: Bundle.main.bundleURL, toOpenURLsWithScheme: scheme) { _ in }
    }
}

/// One toggle per browser or profile; on means it is offered in the chooser.
struct TargetToggles: View {
    let targets: [Target]
    @Binding var hidden: Set<String>

    var body: some View {
        ForEach(targets) { t in
            Toggle(isOn: Binding(
                get: { !hidden.contains(t.id) },
                set: { if $0 { hidden.remove(t.id) } else { hidden.insert(t.id) } }
            )) {
                Label { Text(t.title) } icon: { Image(nsImage: t.menuIcon) }
            }
        }
    }
}

/// Shown while macOS hides a browser's profile folder. Offers the folder picker, then Full Disk Access.
struct ProfileAccessSection: View {
    let blocked: [BlockedBrowser]
    let onChange: () -> Void

    var body: some View {
        if !blocked.isEmpty {
            Section {
                ForEach(blocked) { b in
                    HStack {
                        Label("\(b.name) profiles are hidden by macOS", systemImage: "lock.fill")
                        Spacer()
                        Button("Allow access\u{2026}") { requestAccess(b); onChange() }
                    }
                }
            } header: {
                Text("Profile access")
            } footer: {
                VStack(alignment: .leading, spacing: 6) {
                    FootNote("Interchange needs to read the browser's folder to list its profiles. If choosing the folder doesn't unlock them, add Interchange under Full Disk Access, then reopen it.")
                    Button("Open Full Disk Access") {
                        NSWorkspace.shared.open(URL(string: "x-apple.systempreferences:com.apple.preference.security?Privacy_AllFiles")!)
                    }.buttonStyle(.link)
                }
            }
        }
    }
}

final class WelcomeController {
    private var window: NSWindow?

    func show(onDone: @escaping () -> Void) {
        if let window, window.isVisible {
            NSApp.activate(ignoringOtherApps: true)
            window.makeKeyAndOrderFront(nil)
            return
        }
        let view = WelcomeView(targets: loadTargets()) { [weak self] hidden, login, skipped in
            var prefs = PrefStore.load()
            prefs.hiddenTargets = Array(hidden)
            PrefStore.save(prefs)
            LoginItem.set(login)
            if skipped, !isDefaultBrowser() { makeDefaultBrowser() }
            self?.window?.close()
            onDone()
        }
        let w = NSWindow(contentViewController: NSHostingController(rootView: view))
        w.title = ""
        w.styleMask = [.titled, .closable, .fullSizeContentView]
        w.titlebarAppearsTransparent = true
        w.isReleasedWhenClosed = false
        w.center()
        window = w
        NSApp.activate(ignoringOtherApps: true)
        w.makeKeyAndOrderFront(nil)
    }
}

/// Liquid Glass on macOS 26, the standard prominent button before that.
private struct PrimaryButton: ViewModifier {
    func body(content: Content) -> some View {
        if #available(macOS 26, *) {
            content.buttonStyle(.glassProminent).controlSize(.large)
        } else {
            content.buttonStyle(.borderedProminent).controlSize(.large)
        }
    }
}

/// Glass separates itself from the scrolling form on macOS 26. Older systems get a fade instead.
private struct FadeBehind: ViewModifier {
    func body(content: Content) -> some View {
        if #available(macOS 26, *) {
            content
        } else {
            content.background(
                LinearGradient(colors: [Color(nsColor: .windowBackgroundColor).opacity(0), Color(nsColor: .windowBackgroundColor)],
                               startPoint: .top, endPoint: .init(x: 0.5, y: 0.45))
            )
        }
    }
}

private struct WelcomeView: View {
    @State var targets: [Target]
    @State private var blocked = blockedBrowsers
    /// Hidden target ids, open at login, and whether the user skipped setup (use defaults).
    let finish: (Set<String>, Bool, Bool) -> Void
    @State private var page = 0
    @State private var hidden: Set<String> = []
    @State private var login = true
    @State private var isDefault = isDefaultBrowser()

    var body: some View {
        Group {
            if page == 0 { intro } else { setup }
        }
        .frame(width: 480, height: 560)
        .onReceive(NotificationCenter.default.publisher(for: NSApplication.didBecomeActiveNotification)) { _ in
            isDefault = isDefaultBrowser()
        }
    }

    private var intro: some View {
        VStack(spacing: 14) {
            Spacer()
            Image(nsImage: NSApp.applicationIconImage)
                .resizable().frame(width: 128, height: 128)
            Text("Interchange").font(.system(size: 30, weight: .semibold))
            Text("Send each link to the right browser and profile.")
                .font(.title3).foregroundStyle(.secondary).multilineTextAlignment(.center)
            Spacer()
            VStack(spacing: 10) {
                Button { withAnimation { page = 1 } } label: { Text("Continue").frame(maxWidth: .infinity) }
                    .modifier(PrimaryButton())
                    .keyboardShortcut(.defaultAction)
                Button("Skip and use defaults") { finish([], true, true) }
                    .buttonStyle(.plain).foregroundStyle(.secondary)
            }
            .padding(.horizontal, 60).padding(.bottom, 32)
        }
        .padding(.horizontal, 30)
    }

    private var setup: some View {
        Form {
            Section {
                HStack {
                    Label(isDefault ? "Interchange is your default browser" : "Interchange is not your default browser yet",
                          systemImage: isDefault ? "checkmark.circle.fill" : "circle")
                        .foregroundStyle(isDefault ? Color.green : Color.primary)
                    Spacer()
                    if !isDefault { Button("Make default") { makeDefaultBrowser() } }
                }
            } header: {
                Text("Default browser")
            } footer: {
                FootNote("macOS asks you to confirm this.")
            }

            ProfileAccessSection(blocked: blocked) { targets = loadTargets(); blocked = blockedBrowsers }

            Section {
                TargetToggles(targets: targets, hidden: $hidden)
            } header: {
                Text("Browsers and profiles to offer")
            } footer: {
                FootNote("Untick any you never want in the chooser. You can change this later in Settings.")
            }

            Section {
                Toggle("Open Interchange at login", isOn: $login)
            } header: {
                Text("Startup")
            }
        }
        .formStyle(.grouped)
        .safeAreaInset(edge: .bottom, spacing: 0) {
            Button { finish(hidden, login, false) } label: { Text("Done").frame(maxWidth: .infinity) }
                .modifier(PrimaryButton())
                .keyboardShortcut(.defaultAction)
                .padding(.horizontal, 24).padding(.top, 24).padding(.bottom, 20)
                .modifier(FadeBehind())
        }
    }
}
