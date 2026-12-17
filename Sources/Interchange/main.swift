import AppKit

final class AppDelegate: NSObject, NSApplicationDelegate {
    let picker = LinkChooser()
    let settings = SettingsController()
    let welcome = WelcomeController()
    var statusItem: NSStatusItem?
    var gotURL = false

    func applicationDidFinishLaunching(_ n: Notification) {
        setupMenus()
        // Launched by hand, not by a link or at login: set up on first run, otherwise make sure
        // we're the default browser and open settings.
        let atLogin = launchedAsLoginItem()
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.6) { [self] in
            guard !gotURL, !atLogin else { return }
            if PrefStore.exists, !isDefaultBrowser() { makeDefaultBrowser() }
            showFirstRunOrSettings()
        }
    }

    func application(_ app: NSApplication, open urls: [URL]) {
        gotURL = true
        guard var u = urls.first else { return }
        if PrefStore.load().cleanTracking { u = cleanTracking(u) }
        // Read the sender now: the Apple event is only current during this callback.
        var src: NSRunningApplication?
        if let d = NSAppleEventManager.shared().currentAppleEvent?.attributeDescriptor(forKeyword: AEKeyword(keySenderPIDAttr)) {
            src = NSRunningApplication(processIdentifier: d.int32Value)
        }
        if let id = src?.bundleIdentifier {
            UserDefaults.standard.set(id, forKey: "lastSourceID")
            UserDefaults.standard.set(src?.localizedName, forKey: "lastSourceName")
        }
        let ctx = LinkContext(url: u, sourceBundleID: src?.bundleIdentifier, sourceName: src?.localizedName)
        picker.show(ctx, forcePicker: NSEvent.modifierFlags.contains(.option))
    }

    func applicationShouldHandleReopen(_ sender: NSApplication, hasVisibleWindows flag: Bool) -> Bool {
        showFirstRunOrSettings()
        return true
    }

    private func showFirstRunOrSettings() {
        if PrefStore.exists { settings.show() } else { welcome.show { [settings] in settings.show() } }
    }

    @objc func openSettings() { settings.show() }

    private func setupMenus() {
        let main = NSMenu()
        func add(_ menu: NSMenu, _ title: String, _ action: Selector?, _ key: String, target: AnyObject? = nil) {
            let item = menu.addItem(withTitle: title, action: action, keyEquivalent: key)
            item.target = target
        }
        let appMenu = NSMenu()
        add(appMenu, "Settings…", #selector(openSettings), ",", target: self)
        appMenu.addItem(.separator())
        add(appMenu, "Quit Interchange", #selector(NSApplication.terminate(_:)), "q")
        let appItem = NSMenuItem(); appItem.submenu = appMenu; main.addItem(appItem)

        let editMenu = NSMenu(title: "Edit")
        add(editMenu, "Undo", Selector(("undo:")), "z")
        add(editMenu, "Cut", #selector(NSText.cut(_:)), "x")
        add(editMenu, "Copy", #selector(NSText.copy(_:)), "c")
        add(editMenu, "Paste", #selector(NSText.paste(_:)), "v")
        add(editMenu, "Select All", #selector(NSText.selectAll(_:)), "a")
        let editItem = NSMenuItem(); editItem.submenu = editMenu; main.addItem(editItem)

        let winMenu = NSMenu(title: "Window")
        add(winMenu, "Close", #selector(NSWindow.performClose(_:)), "w")
        let winItem = NSMenuItem(); winItem.submenu = winMenu; main.addItem(winItem)
        NSApp.mainMenu = main

        let status = NSStatusBar.system.statusItem(withLength: NSStatusItem.variableLength)
        let glyph = NSImage(named: "MenuBarIcon")
        glyph?.size = NSSize(width: 18, height: 18)
        glyph?.isTemplate = true
        glyph?.accessibilityDescription = "Interchange"
        status.button?.image = glyph
        if isDev {
            status.button?.title = " dev"
            status.button?.imagePosition = .imageLeft
        }
        let menu = NSMenu()
        add(menu, "Settings…", #selector(openSettings), ",", target: self)
        menu.addItem(.separator())
        add(menu, "Quit Interchange", #selector(NSApplication.terminate(_:)), "q")
        status.menu = menu
        statusItem = status
    }
}

let app = NSApplication.shared
let delegate = AppDelegate()
app.delegate = delegate
app.setActivationPolicy(.accessory)
app.run()
