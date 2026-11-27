// "UNIQLO SCREENSAVER.app" — a floating player window with music. Controlled from the
// in-window LINEUP / calendar panel (like the original), the menu bar, and a right-click menu.
import AppKit
import ServiceManagement

final class AppDelegate: NSObject, NSApplicationDelegate, NSMenuDelegate, NSWindowDelegate, NSMenuItemValidation {
    let d = UserDefaults.standard
    var window: NSWindow!
    var stage: UniqloStage!
    let media = UQMedia.locate(bundle: .main)
    var builders: [ObjectIdentifier: (NSMenu) -> Void] = [:]

    func applicationDidFinishLaunching(_ n: Notification) {
        d.register(defaults: ["channel": "calendar", "shuffle": false, "sound": true, "volume": 0.8, "music": -1,
                              "location": -1, "floatOnTop": true, "showClock": true,
                              "rotation": ["calendar", "wakeup", "uniqlock1", "uniqlock2"], "firstRun2": true])
        if d.bool(forKey: "firstRun2") {
            d.set(false, forKey: "firstRun2")
            if SMAppService.mainApp.status != .enabled { try? SMAppService.mainApp.register() }
        }

        stage = UniqloStage(frame: NSRect(x: 0, y: 0, width: 1024, height: 640), media: media, sound: d.bool(forKey: "sound"))
        stage.volume = d.float(forKey: "volume")
        stage.musicSeries = d.integer(forKey: "music") >= 0 ? d.integer(forKey: "music") : nil
        stage.fixedMovie = d.integer(forKey: "location") >= 0 ? d.integer(forKey: "location") : nil
        stage.showClock = d.bool(forKey: "showClock")
        stage.rotation = Set((d.stringArray(forKey: "rotation") ?? []).compactMap(UniqloChannel.init(rawValue:)))
        stage.configure(channel: UniqloChannel(rawValue: d.string(forKey: "channel") ?? "") ?? .calendar,
                        shuffle: d.bool(forKey: "shuffle"))
        stage.onChange = { [weak self] in self?.save() }

        window = NSWindow(contentRect: NSRect(x: 0, y: 0, width: 1024, height: 640),
                          styleMask: [.titled, .closable, .miniaturizable, .resizable, .fullSizeContentView],
                          backing: .buffered, defer: false)
        window.titlebarAppearsTransparent = true
        window.titleVisibility = .hidden
        window.isMovableByWindowBackground = true
        window.backgroundColor = .black
        window.minSize = NSSize(width: 360, height: 240)
        window.contentView = stage
        window.delegate = self
        window.center()
        window.setFrameAutosaveName("UniqloPlayer2")
        applyFloat()

        let ctx = NSMenu(); ctx.delegate = self
        stage.menu = ctx

        NSApp.mainMenu = buildMainMenu()
        window.makeKeyAndOrderFront(nil)
        stage.start()
        NSApp.activate(ignoringOtherApps: true)
    }

    func save() {
        d.set(stage.channel.rawValue, forKey: "channel")
        d.set(stage.shuffle, forKey: "shuffle")
        d.set(stage.soundEnabled, forKey: "sound")
        d.set(stage.musicSeries ?? -1, forKey: "music")
        d.set(stage.fixedMovie ?? -1, forKey: "location")
        d.set(stage.rotation.map(\.rawValue), forKey: "rotation")
        window?.title = "UNIQLO SCREENSAVER — \(stage.nowPlaying)"
    }

    func applicationShouldTerminateAfterLastWindowClosed(_ s: NSApplication) -> Bool { true }
    func applicationWillTerminate(_ n: Notification) { save(); stage.stop() }

    func applyFloat() {
        window.level = d.bool(forKey: "floatOnTop") ? .floating : .normal
        guard !window.styleMask.contains(.fullScreen) else { return }
        // Floating: show on every Space, including over other apps' full-screen Spaces.
        window.collectionBehavior = d.bool(forKey: "floatOnTop")
            ? [.canJoinAllSpaces, .fullScreenAuxiliary] : [.fullScreenPrimary]
    }

    @objc func toggleFullScreen() {
        if !window.styleMask.contains(.fullScreen) { window.collectionBehavior = [.fullScreenPrimary] }
        window.toggleFullScreen(nil)
    }
    func windowDidExitFullScreen(_ n: Notification) { applyFloat() }

    // MARK: menus

    func buildMainMenu() -> NSMenu {
        let main = NSMenu()
        let appItem = NSMenuItem(); main.addItem(appItem)
        let app = NSMenu()
        app.addItem(withTitle: "About UNIQLO SCREENSAVER", action: #selector(NSApplication.orderFrontStandardAboutPanel(_:)), keyEquivalent: "")
        app.addItem(.separator())
        app.addItem(item("Open at Login", #selector(toggleLogin)))
        app.addItem(.separator())
        app.addItem(withTitle: "Hide UNIQLO SCREENSAVER", action: #selector(NSApplication.hide(_:)), keyEquivalent: "h")
        app.addItem(withTitle: "Quit UNIQLO SCREENSAVER", action: #selector(NSApplication.terminate(_:)), keyEquivalent: "q")
        appItem.submenu = app

        for (title, builder) in sections {
            let it = NSMenuItem(title: title, action: nil, keyEquivalent: "")
            let m = NSMenu(title: title); m.delegate = self
            builders[ObjectIdentifier(m)] = builder
            builder(m)   // populate now so key equivalents work before first open
            it.submenu = m
            main.addItem(it)
        }
        let winItem = NSMenuItem(title: "Window", action: nil, keyEquivalent: "")
        let win = NSMenu(title: "Window")
        win.addItem(withTitle: "Minimize", action: #selector(NSWindow.performMiniaturize(_:)), keyEquivalent: "m")
        win.addItem(withTitle: "Close", action: #selector(NSWindow.performClose(_:)), keyEquivalent: "w")
        winItem.submenu = win
        main.addItem(winItem)
        NSApp.windowsMenu = win
        return main
    }

    var sections: [(String, (NSMenu) -> Void)] {
        [("Lineup", fillLineup), ("Calendar", fillCalendar), ("Music", fillMusic), ("View", fillView)]
    }

    func menuNeedsUpdate(_ menu: NSMenu) {
        menu.removeAllItems()
        if let b = builders[ObjectIdentifier(menu)] { b(menu); return }
        // right-click menu: everything in one place
        for (title, b) in sections {
            let it = NSMenuItem(title: title, action: nil, keyEquivalent: "")
            let sub = NSMenu(); b(sub); it.submenu = sub
            menu.addItem(it)
        }
        menu.addItem(.separator())
        menu.addItem(withTitle: "Quit", action: #selector(NSApplication.terminate(_:)), keyEquivalent: "")
    }

    func item(_ title: String, _ sel: Selector, tag: Int = 0, on: Bool = false, key: String = "") -> NSMenuItem {
        let i = NSMenuItem(title: title, action: sel, keyEquivalent: key)
        i.target = self; i.tag = tag; i.state = on ? .on : .off
        return i
    }

    func fillLineup(_ m: NSMenu) {
        m.addItem(item(stage.lineupVisible ? "Close Lineup" : "Show Lineup", #selector(toggleLineup), key: "l"))
        m.addItem(item("Shuffle Play", #selector(shufflePlay), on: stage.shuffle, key: "s"))
        m.items.last!.keyEquivalentModifierMask = [.command, .shift]
        m.addItem(.separator())
        for (n, c) in UniqloChannel.allCases.enumerated() {
            let ok = UniqloStage.available(c, media: media)
            let i = item(ok ? c.title : "\(c.title)  (not archived)", #selector(setChannel(_:)), tag: n,
                         on: !stage.shuffle && stage.channel == c, key: n < 9 ? "\(n + 1)" : "")
            i.isEnabled = ok
            m.addItem(i)
        }
    }

    func fillCalendar(_ m: NSMenu) {
        m.addItem(item("Shuffle All Locations", #selector(setLocation(_:)), tag: -1, on: stage.fixedMovie == nil))
        m.addItem(.separator())
        for (i, loc) in uniqloLocations.enumerated() {
            m.addItem(item(loc, #selector(setLocation(_:)), tag: i, on: stage.fixedMovie == i))
        }
    }

    func fillMusic(_ m: NSMenu) {
        let np = NSMenuItem(title: "Now Playing: \(stage.nowPlaying.isEmpty ? "—" : stage.nowPlaying)", action: nil, keyEquivalent: "")
        np.isEnabled = false
        m.addItem(np)
        m.addItem(.separator())
        m.addItem(item("Music On", #selector(toggleSound), on: stage.soundEnabled, key: "m"))
        m.items.last!.keyEquivalentModifierMask = [.command, .shift]
        m.addItem(item("Next Track", #selector(nextTrack), key: "n"))
        m.addItem(.separator())
        let hdr = NSMenuItem(title: "UNIQLO CALENDAR Music", action: nil, keyEquivalent: ""); hdr.isEnabled = false
        m.addItem(hdr)
        m.addItem(item("ALL SEASONS (Shuffle)", #selector(setMusic(_:)), tag: -1, on: stage.musicSeries == nil))
        for (i, a) in uniqloMusic.enumerated() {
            m.addItem(item(a.title, #selector(setMusic(_:)), tag: i, on: stage.musicSeries == i))
        }
        m.addItem(.separator())
        let volItem = NSMenuItem()
        let v = NSView(frame: NSRect(x: 0, y: 0, width: 220, height: 28))
        let lbl = NSTextField(labelWithString: "Volume"); lbl.frame = NSRect(x: 20, y: 5, width: 55, height: 18)
        let slider = NSSlider(value: Double(stage.volume), minValue: 0, maxValue: 1, target: self, action: #selector(setVolume(_:)))
        slider.frame = NSRect(x: 78, y: 4, width: 130, height: 20)
        v.addSubview(lbl); v.addSubview(slider)
        volItem.view = v
        m.addItem(volItem)
    }

    func fillView(_ m: NSMenu) {
        m.addItem(item("Float on Top", #selector(toggleFloat), on: d.bool(forKey: "floatOnTop"), key: "t"))
        m.addItem(item("Show Clock on Wake Up", #selector(toggleClock), on: stage.showClock, key: "k"))
        m.addItem(.separator())
        for (title, size) in [("Small", NSSize(width: 640, height: 400)), ("Medium", NSSize(width: 1024, height: 640)), ("Large", NSSize(width: 1400, height: 875))] {
            let i = item("\(title) Window", #selector(setSize(_:)))
            i.representedObject = NSValue(size: size)
            m.addItem(i)
        }
        m.addItem(.separator())
        let fs = item(window.styleMask.contains(.fullScreen) ? "Exit Full Screen" : "Enter Full Screen", #selector(toggleFullScreen), key: "f")
        fs.keyEquivalentModifierMask = [.command, .control]
        m.addItem(fs)
    }

    // MARK: actions

    @objc func toggleLineup() { stage.toggleLineup() }
    @objc func shufflePlay() { stage.startShuffle(); stage.hideLineup() }
    @objc func setChannel(_ s: NSMenuItem) { stage.play(UniqloChannel.allCases[s.tag]); stage.hideLineup() }
    @objc func setLocation(_ s: NSMenuItem) {
        if stage.channel != .calendar { stage.play(.calendar) }
        stage.fixedMovie = s.tag >= 0 ? s.tag : nil
        save()
    }
    @objc func setMusic(_ s: NSMenuItem) {
        if !stage.soundEnabled { stage.soundEnabled = true }
        stage.musicSeries = s.tag >= 0 ? s.tag : nil
        save()
    }
    @objc func toggleSound() { stage.soundEnabled.toggle() }
    @objc func nextTrack() { stage.nextTrack() }
    @objc func setVolume(_ s: NSSlider) { stage.volume = s.floatValue; d.set(s.floatValue, forKey: "volume") }
    @objc func toggleFloat() { d.set(!d.bool(forKey: "floatOnTop"), forKey: "floatOnTop"); applyFloat() }
    @objc func toggleClock() { stage.showClock.toggle(); d.set(stage.showClock, forKey: "showClock") }
    @objc func setSize(_ s: NSMenuItem) {
        guard let size = (s.representedObject as? NSValue)?.sizeValue else { return }
        var f = window.frame
        f.origin.y += f.height - size.height
        f.size = size
        window.setFrame(f, display: true, animate: true)
    }
    @objc func toggleLogin() {
        let svc = SMAppService.mainApp
        do { svc.status == .enabled ? try svc.unregister() : try svc.register() }
        catch { NSAlert(error: error).runModal() }
    }

    func validateMenuItem(_ i: NSMenuItem) -> Bool {
        if i.action == #selector(toggleLogin) { i.state = SMAppService.mainApp.status == .enabled ? .on : .off }
        if i.action == #selector(setChannel(_:)) { return UniqloStage.available(UniqloChannel.allCases[i.tag], media: media) }
        return true
    }
}

@main
enum Main {
    static func main() {
        let app = NSApplication.shared
        let delegate = AppDelegate()
        app.delegate = delegate
        app.setActivationPolicy(.regular)
        app.run()
    }
}
