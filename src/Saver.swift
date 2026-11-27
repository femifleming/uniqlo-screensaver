// ScreenSaverView wrapper -> "UNIQLO SCREENSAVER.saver"
import AppKit
import ScreenSaver

private let moduleID = "com.uniqlo-rebuild.screensaver"

@objc(UniqloSaverView)
final class UniqloSaverView: ScreenSaverView {
    private var stage: UniqloStage?
    private var sheet: NSWindow?
    private var stopObserver: NSObjectProtocol?

    private var defaults: ScreenSaverDefaults {
        let d = ScreenSaverDefaults(forModuleWithName: moduleID)!
        d.register(defaults: ["sound": true])
        return d
    }

    override init?(frame: NSRect, isPreview: Bool) {
        super.init(frame: frame, isPreview: isPreview)
        animationTimeInterval = 1
        let media = UQMedia.locate(bundle: Bundle(for: UniqloSaverView.self))
        let d = defaults
        let s = UniqloStage(frame: bounds, media: media, sound: !isPreview && d.bool(forKey: "sound"))
        // always SHUFFLE PLAY through every channel
        s.rotation = Set(UniqloChannel.allCases.filter { UniqloStage.available($0, media: media) })
        s.configure(channel: .grid, shuffle: true)   // .grid is never in the pool, so the first channel is any of them
        s.autoresizingMask = [.width, .height]
        addSubview(s)
        stage = s
        if s.rotation.isEmpty {   // a build without media and no media folder: say where it should go
            let l = NSTextField(wrappingLabelWithString: "UNIQLO SCREENSAVER: no media found.\nUse the release download that includes the media, or run tools/fetch_media.py\n(it fills ~/Library/Application Support/UNIQLO SCREENSAVER/media).")
            l.textColor = .white; l.alignment = .center
            l.font = .systemFont(ofSize: isPreview ? 9 : 18)
            l.frame = bounds.insetBy(dx: bounds.width * 0.1, dy: bounds.height * 0.35)
            l.autoresizingMask = [.width, .height]
            addSubview(l)
        }
        // legacyScreenSaver keeps instances alive after dismissal (audio would keep playing).
        stopObserver = DistributedNotificationCenter.default().addObserver(
            forName: .init("com.apple.screensaver.willstop"), object: nil, queue: .main) { [weak self] _ in
                self?.stage?.stop()
                if !isPreview { DispatchQueue.main.asyncAfter(deadline: .now() + 1) { exit(0) } }
            }
    }

    required init?(coder: NSCoder) { super.init(coder: coder) }

    override func startAnimation() { super.startAnimation(); stage?.start() }
    override func stopAnimation() { super.stopAnimation(); stage?.stop() }
    override func animateOneFrame() {}

    override var hasConfigureSheet: Bool { true }

    override var configureSheet: NSWindow? {
        let w = NSWindow(contentRect: NSRect(x: 0, y: 0, width: 300, height: 100), styleMask: [.titled], backing: .buffered, defer: false)
        let v = w.contentView!
        let snd = NSButton(checkboxWithTitle: "Play music and sounds", target: nil, action: nil)
        snd.frame = NSRect(x: 18, y: 58, width: 270, height: 22)
        snd.state = defaults.bool(forKey: "sound") ? .on : .off
        let ok = NSButton(title: "OK", target: self, action: #selector(closeSheet(_:)))
        ok.frame = NSRect(x: 200, y: 14, width: 84, height: 30)
        ok.keyEquivalent = "\r"
        [snd, ok].forEach(v.addSubview)
        snd.tag = 2
        sheet = w
        return w
    }

    @objc private func closeSheet(_ sender: Any?) {
        guard let w = sheet, let v = w.contentView else { return }
        let d = defaults
        if let snd = v.viewWithTag(2) as? NSButton { d.set(snd.state == .on, forKey: "sound") }
        d.synchronize()
        w.sheetParent?.endSheet(w)
        sheet = nil
    }
}
