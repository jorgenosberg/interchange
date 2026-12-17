import AppKit

private final class RowView: NSView {
    let label: NSTextField
    let badge: NSTextField
    var onClick: ((Bool) -> Void)?   // true when ⇧ was held

    init(target: Target, index: Int) {
        label = NSTextField(labelWithString: target.title)
        label.font = .systemFont(ofSize: 14)
        badge = NSTextField(labelWithString: index < 9 ? "\(index + 1)" : "")
        badge.font = .monospacedDigitSystemFont(ofSize: 12, weight: .regular)
        badge.textColor = .secondaryLabelColor
        let iv = NSImageView(image: target.icon)
        iv.widthAnchor.constraint(equalToConstant: 24).isActive = true
        iv.heightAnchor.constraint(equalToConstant: 24).isActive = true
        super.init(frame: .zero)
        wantsLayer = true
        layer?.cornerRadius = 6
        let stack = NSStackView(views: [iv, label, NSView(), badge])
        stack.spacing = 10
        stack.translatesAutoresizingMaskIntoConstraints = false
        addSubview(stack)
        NSLayoutConstraint.activate([
            stack.leadingAnchor.constraint(equalTo: leadingAnchor, constant: 8),
            stack.trailingAnchor.constraint(equalTo: trailingAnchor, constant: -10),
            stack.topAnchor.constraint(equalTo: topAnchor, constant: 4),
            stack.bottomAnchor.constraint(equalTo: bottomAnchor, constant: -4),
        ])
    }
    required init?(coder: NSCoder) { fatalError() }

    var isSelected = false {
        didSet {
            layer?.backgroundColor = isSelected ? NSColor.controlAccentColor.cgColor : nil
            label.textColor = isSelected ? .white : .labelColor
            badge.textColor = isSelected ? .white : .secondaryLabelColor
        }
    }
    override func mouseDown(with event: NSEvent) { onClick?(event.modifierFlags.contains(.shift)) }
}

private final class PickerPanel: NSPanel {
    var onKey: ((NSEvent) -> Bool)?
    var onResign: (() -> Void)?
    override var canBecomeKey: Bool { true }
    override func keyDown(with event: NSEvent) {
        if onKey?(event) != true { super.keyDown(with: event) }
    }
    override func resignKey() {
        super.resignKey()
        onResign?()
    }
}

final class LinkChooser {
    private var panel: PickerPanel?
    private var rows: [RowView] = []
    private var targets: [Target] = []
    private var selected = 0
    private var url: URL?

    func show(_ ctx: LinkContext, forcePicker: Bool = false) {
        close()
        let url = ctx.url
        self.url = url
        let all = loadTargets()
        guard !all.isEmpty else { return }
        // Rules can still route to hidden targets; hiding only trims the chooser.
        let prefs = PrefStore.load()
        if !forcePicker, case let .open(t, priv, _) = decide(RuleStore.load(), ctx, all, fallback: (prefs.fallbackTarget, prefs.fallbackPrivate)) {
            return t.open(url, priv)
        }
        targets = visibleTargets(all, hidden: Set(prefs.hiddenTargets))

        let header = NSTextField(labelWithString: url.host ?? url.absoluteString)
        header.font = .systemFont(ofSize: 11)
        header.textColor = .secondaryLabelColor
        header.lineBreakMode = .byTruncatingMiddle
        header.toolTip = url.absoluteString

        rows = targets.enumerated().map { i, t in
            let r = RowView(target: t, index: i)
            r.onClick = { [weak self] priv in self?.pick(i, private: priv) }
            return r
        }
        let hint = NSTextField(labelWithString: "Hold ⇧ for a private window")
        hint.font = .systemFont(ofSize: 11)
        hint.textColor = .tertiaryLabelColor
        let stack = NSStackView(views: [header] + rows + [hint])
        stack.orientation = .vertical
        stack.alignment = .leading
        stack.spacing = 2
        stack.edgeInsets = NSEdgeInsets(top: 10, left: 10, bottom: 10, right: 10)
        stack.setCustomSpacing(8, after: header)
        for r in rows { r.widthAnchor.constraint(equalTo: stack.widthAnchor, constant: -20).isActive = true }
        header.widthAnchor.constraint(equalTo: stack.widthAnchor, constant: -20).isActive = true
        stack.setCustomSpacing(8, after: rows.last!)
        stack.widthAnchor.constraint(equalToConstant: 320).isActive = true

        let fx: NSView
        if #available(macOS 26.0, *) {
            let glass = NSGlassEffectView()
            glass.cornerRadius = 18
            glass.contentView = stack
            fx = glass
        } else {
            let blur = NSVisualEffectView()
            blur.material = .hudWindow
            blur.state = .active
            blur.wantsLayer = true
            blur.layer?.cornerRadius = 12
            blur.layer?.masksToBounds = true
            stack.translatesAutoresizingMaskIntoConstraints = false
            blur.addSubview(stack)
            NSLayoutConstraint.activate([
                stack.leadingAnchor.constraint(equalTo: blur.leadingAnchor),
                stack.trailingAnchor.constraint(equalTo: blur.trailingAnchor),
                stack.topAnchor.constraint(equalTo: blur.topAnchor),
                stack.bottomAnchor.constraint(equalTo: blur.bottomAnchor),
            ])
            fx = blur
        }

        let size = stack.fittingSize
        let mouse = NSEvent.mouseLocation
        let screen = NSScreen.screens.first { $0.frame.contains(mouse) } ?? NSScreen.main!
        var origin = NSPoint(x: mouse.x - size.width / 2, y: mouse.y - size.height / 2)
        origin.x = min(max(origin.x, screen.visibleFrame.minX + 8), screen.visibleFrame.maxX - size.width - 8)
        origin.y = min(max(origin.y, screen.visibleFrame.minY + 8), screen.visibleFrame.maxY - size.height - 8)

        let p = PickerPanel(contentRect: NSRect(origin: origin, size: size),
                            styleMask: [.borderless, .nonactivatingPanel], backing: .buffered, defer: false)
        p.contentView = fx
        p.isOpaque = false
        p.backgroundColor = .clear
        p.hasShadow = true
        p.level = .floating
        p.onKey = { [weak self] in self?.handle($0) ?? false }
        p.onResign = { [weak self] in self?.close() }
        panel = p

        select(0)
        NSApp.activate(ignoringOtherApps: true)
        p.makeKeyAndOrderFront(nil)
    }

    private func select(_ i: Int) {
        selected = (i + rows.count) % rows.count
        for (j, r) in rows.enumerated() { r.isSelected = j == selected }
    }

    private func handle(_ e: NSEvent) -> Bool {
        switch e.keyCode {
        case 53: close()                      // esc
        case 36, 76: pick(selected, private: e.modifierFlags.contains(.shift))   // return, enter
        case 125: select(selected + 1)        // down
        case 126: select(selected - 1)        // up
        default:
            if let c = e.charactersIgnoringModifiers, let n = Int(c), n >= 1, n <= min(9, rows.count) {
                pick(n - 1, private: e.modifierFlags.contains(.shift))
            } else { return false }
        }
        return true
    }

    private func pick(_ i: Int, private priv: Bool = false) {
        guard let url, i < targets.count else { return }
        let t = targets[i]
        close()
        t.open(url, priv && t.canPrivate)
    }

    func close() {
        let p = panel
        panel = nil
        p?.onResign = nil
        p?.orderOut(nil)
    }
}
