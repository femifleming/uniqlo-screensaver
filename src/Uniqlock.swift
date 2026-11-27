// UNIQLOCK, played the way the original Flash clock did. Timings, colours, night hours and playlists
// follow Uniqlock Rewind (github.com/MegaJerk/Uniqlock), a frame-accurate remake of the original:
//  - every 10 seconds: the clock (x1 → x6), then a 5-second dance clip (x6 → x1)
//  - the clock flips between the hour's colour and white every second with a wipe that turns
//    top → right → bottom → left; in the night hours it stops ("locked") and the digits glow
//  - on the hour a film plays (hh:00:00–00:30; season 3: hh-1:59:55–00:10) with its own chime
//  - music is a 60-second loop per minute, in step with the clock
import AppKit
import AVFoundation
import QuartzCore
import CoreText
import CoreImage

/// Hours from `start` up to (not including) `end`, wrapping past midnight.
private func hours(_ start: Int, _ end: Int) -> Set<Int> {
    start < end ? Set(start..<end) : Set(0..<24).subtracting(end..<start)
}

/// Test hook: shifts the UNIQLOCK clock (seconds). Always 0 in the screensaver.
var uqClockOffset: TimeInterval = 0
private func uqNow() -> Date { Date().addingTimeInterval(uqClockOffset) }

private enum TimeOfDay: String { case day, night, midnight }

private struct SeasonRules {
    var night: Set<Int> = [], midnight: Set<Int> = []
    var locked: Set<Int> = [], glow: Set<Int> = []
    var hourStart = 0, hourEnd = 30          // second the hour film starts (0, or 55 of minute 59) and ends
    var music: [TimeOfDay: [String]]
    var hourMusic: [TimeOfDay: String] = [:]
    var colors: [[Int]]

    func timeOfDay(_ h: Int) -> TimeOfDay { midnight.contains(h) ? .midnight : night.contains(h) ? .night : .day }
}

private let minuteTracks = (0...13).map { "sound\($0)" }   // "00 - Season 1" … "13 - Season 6"
private let nightS2 = "soundMidNight"                        // "Night - 01 - Season 2"
private let nightS4 = ["soundNight2", "soundNight3", "soundNight4"], nightS5 = "soundNight5"

private let colors12: [[Int]] = [[125,0,34],[23,23,156],[190,27,190],[19,206,164],[129,81,28],[42,126,0],[82,207,226],[255,153,0],
    [107,0,189],[255,90,0],[146,6,131],[153,216,19],[228,0,127],[255,187,0],[0,115,109],[0,160,233],[241,145,73],[138,128,0],
    [238,120,212],[127,229,107],[96,35,61],[29,69,162],[106,57,5],[231,63,178]]
private let colors3: [[Int]] = [[0,56,127],[66,33,6],[62,0,127],[127,87,0],[0,223,34],[191,54,0],[148,213,241],[135,191,0],
    [240,127,255],[67,127,0],[229,97,7],[251,176,59],[168,0,104],[0,157,136],[255,220,0],[223,0,136],[38,63,0],[255,182,220],
    [105,0,65],[0,149,255],[214,196,22],[0,211,223],[207,235,0],[119,32,199]]
private let colors456: [[Int]] = [[0,56,104],[26,42,51],[168,0,104],[237,50,88],[93,8,117],[35,98,146],[148,213,241],[111,235,197],
    [135,191,0],[67,127,0],[241,90,36],[234,60,239],[0,223,34],[0,157,136],[255,220,0],[223,0,136],[0,211,223],[255,182,220],
    [207,235,0],[0,149,255],[214,196,22],[105,0,65],[38,63,0],[83,38,68]]

private let seasonRules: [Int: SeasonRules] = {
    var c2 = colors12; c2.swapAt(2, 20)   // season 2 swaps the 2:00 and 20:00 colours
    return [
        1: SeasonRules(music: [.day: Array(minuteTracks[0..<3])], colors: colors12),
        2: SeasonRules(night: hours(0, 3), locked: hours(0, 3), glow: hours(0, 3),
                       music: [.day: Array(minuteTracks[0..<5]), .night: [nightS2]],
                       hourMusic: [.day: "soundHourDay3"], colors: c2),
        3: SeasonRules(night: hours(0, 1), locked: hours(0, 1), glow: hours(0, 3), hourStart: 55, hourEnd: 10,
                       music: [.day: Array(minuteTracks[0..<8]), .night: [nightS2]], colors: colors3),
        4: SeasonRules(night: hours(0, 6), locked: hours(0, 6), glow: hours(0, 6),
                       music: [.day: Array(minuteTracks[0..<8]), .night: [nightS2] + nightS4],
                       hourMusic: [.day: "soundHourDay3", .night: "soundHourNight"], colors: colors456),
        5: SeasonRules(night: hours(21, 6), midnight: hours(0, 3), locked: hours(21, 6), glow: hours(21, 6),
                       music: [.day: Array(minuteTracks[0..<11]), .night: nightS4 + [nightS5], .midnight: [nightS2]],
                       hourMusic: [.day: "soundHourDay", .night: "soundHourDay", .midnight: "soundHourMidNight"], colors: colors456),
        6: SeasonRules(music: [.day: minuteTracks], hourMusic: [.day: "soundHourDay2"], colors: colors456),
    ]
}()

private func rgb(_ c: [Int]) -> CGColor { CGColor(srgbRed: CGFloat(c[0]) / 255, green: CGFloat(c[1]) / 255, blue: CGFloat(c[2]) / 255, alpha: 1) }
private let white = CGColor(srgbRed: 1, green: 1, blue: 1, alpha: 1)

private var fontsRegistered = false
private func registerUniqloFont(_ media: URL) {
    guard !fontsRegistered else { return }
    fontsRegistered = true
    CTFontManagerRegisterFontsForURL(media.appendingPathComponent("fonts/UniqloBold.ttf") as CFURL, .process, nil)
}

// MARK: - Clock digits

/// The six clock digits "HH MM SS" in the UNIQLO face. `glow` (animatable) lights up the digits in `changed`.
final class ClockFace: CALayer {
    var text = "000000"
    var changed: Set<Int> = []
    var fg = white, bg = white
    var mini = false        // season 4's small clock under the hour films (no background, no gaps)
    var reflect = false     // ... with its reflection on the floor at night
    @NSManaged var glow: CGFloat

    override init() { super.init(); needsDisplayOnBoundsChange = true }
    override init(layer: Any) {
        super.init(layer: layer)
        if let l = layer as? ClockFace { text = l.text; changed = l.changed; fg = l.fg; bg = l.bg; mini = l.mini; reflect = l.reflect }
    }
    required init?(coder: NSCoder) { fatalError() }
    override class func needsDisplay(forKey key: String) -> Bool { key == "glow" || super.needsDisplay(forKey: key) }
    override func action(forKey event: String) -> CAAction? { NSNull() }

    override func draw(in ctx: CGContext) {
        let W = bounds.width, H = bounds.height
        guard W > 0, H > 0 else { return }
        if !mini { ctx.setFillColor(bg); ctx.fill(bounds) }
        // sizes from the original 16:9 stage: digits 6.3em on a 720px-high view (≈ 0.14 of its height)
        let fs: CGFloat, baseline: CGFloat
        let font: CTFont
        if mini {
            let vh = 720 * max(W / 1280, H / 720)          // the hour film fills the view (aspect fill)
            fs = vh * 0.08
            font = CTFontCreateWithName("UniqloBold" as CFString, fs, nil)
            baseline = (H - vh) / 2 + vh * 0.052
        } else {
            fs = min(H, W * 9 / 16) * 0.14
            font = CTFontCreateWithName("UniqloBold" as CFString, fs, nil)
            baseline = (H - CTFontGetCapHeight(font)) / 2
        }
        let attrs: [NSAttributedString.Key: Any] = [.font: font, NSAttributedString.Key(kCTForegroundColorFromContextAttributeName as String): true]
        let lines = text.map { CTLineCreateWithAttributedString(NSAttributedString(string: String($0), attributes: attrs)) }
        let widths = lines.map { CGFloat(CTLineGetTypographicBounds($0, nil, nil, nil)) }
        let space = CGFloat(CTLineGetTypographicBounds(CTLineCreateWithAttributedString(NSAttributedString(string: " ", attributes: attrs)), nil, nil, nil))
        let gap = mini ? 0 : max(fs * 0.05, space - fs * 0.2)     // word-spacing: -.2em
        var xs: [CGFloat] = [], x = (W - widths.reduce(0, +) - 2 * gap) / 2
        for (i, w) in widths.enumerated() { xs.append(x); x += w + ((i == 1 || i == 3) ? gap : 0) }
        ctx.textMatrix = .identity
        let k = fs / 100.8, scale = contentsScale

        func digits(alpha: CGFloat) {
            for (i, l) in lines.enumerated() {
                if glow > 0.01, changed.contains(i) {   // text-shadow: 0 0 20px, 0 0 50px in the digit colour
                    for blur in [50.0, 20.0] {
                        ctx.saveGState()
                        ctx.setShadow(offset: .zero, blur: blur * k * scale, color: fg.copy(alpha: glow * alpha))
                        ctx.setFillColor(fg.copy(alpha: alpha)!)
                        ctx.textPosition = CGPoint(x: xs[i], y: baseline); CTLineDraw(l, ctx)
                        ctx.restoreGState()
                    }
                }
                ctx.setFillColor(fg.copy(alpha: alpha)!)
                ctx.textPosition = CGPoint(x: xs[i], y: baseline)
                CTLineDraw(l, ctx)
            }
        }
        digits(alpha: 1)
        if reflect {
            ctx.saveGState()
            let axis = baseline - fs * 0.05
            ctx.translateBy(x: 0, y: 2 * axis); ctx.scaleBy(x: 1, y: -1)
            digits(alpha: 0.32)
            ctx.restoreGState()
        }
    }
}

// MARK: - UNIQLOCK view

final class UniqlockView: NSView {
    private let media: URL
    private var season = 1
    private var rules = seasonRules[1]!
    private var clips: UQManifest.Season?

    var soundEnabled = true { didSet { applyVolume() } }
    var volume: Float = 0.8 { didSet { applyVolume() } }

    private let root = CALayer()
    private let face1 = ClockFace(), face2 = ClockFace(), face2Mask = CALayer()
    private let danceBox = CALayer(), danceMask = CALayer(), danceLayer = AVPlayerLayer(), dancePlayer = AVPlayer()
    private let hourBox = CALayer(), hourMask = CALayer(), hourLayer = AVPlayerLayer(), hourPlayer = AVPlayer()
    private let mini = ClockFace()

    private var timer: Timer?
    private var gen = 0
    private var lastStamp = -1
    private var count = 0                     // wipe direction: 0 top, 1 right, 2 bottom, 3 left
    private var color1 = white
    private var primaryIsColor = true
    private var showVideo = false, showHour = false
    private var face2Shown = true, danceShown = false, hourShown = false
    private var deck: [TimeOfDay: [String]] = [:]
    private var lastClip: String?
    private var loadedHour: Int?               // hour whose film sits in hourPlayer
    private var music: AVAudioPlayer?, hourTrack: AVAudioPlayer?
    private var lastTrack: String?
    private var resumeMusicAt: Int?            // second at which the minute music returns after an hour chime
    private(set) var running = false

    init(media: URL) {
        self.media = media
        super.init(frame: .zero)
        registerUniqloFont(media)
        layer = root
        wantsLayer = true
        root.backgroundColor = white
        for p in [dancePlayer, hourPlayer] { p.isMuted = true; p.automaticallyWaitsToMinimizeStalling = false; p.preventsDisplaySleepDuringVideoPlayback = false }
        danceLayer.player = dancePlayer; hourLayer.player = hourPlayer
        for (box, mask, pl) in [(danceBox, danceMask, danceLayer), (hourBox, hourMask, hourLayer)] {
            box.backgroundColor = CGColor(gray: 0, alpha: 1)
            pl.videoGravity = .resizeAspectFill
            box.addSublayer(pl)
            mask.backgroundColor = CGColor(gray: 0, alpha: 1); mask.anchorPoint = .zero
            box.mask = mask
        }
        face2Mask.backgroundColor = CGColor(gray: 0, alpha: 1); face2Mask.anchorPoint = .zero
        face2.mask = face2Mask
        mini.mini = true; mini.isHidden = true
        for l in [face1, face2, danceBox, hourBox, mini] { root.addSublayer(l) }
    }
    required init?(coder: NSCoder) { fatalError() }
    deinit { stop() }

    override func hitTest(_ p: NSPoint) -> NSView? { nil }

    override func viewDidChangeBackingProperties() {
        super.viewDidChangeBackingProperties()
        let s = window?.backingScaleFactor ?? 2
        for l in [face1, face2, mini] { l.contentsScale = s; l.setNeedsDisplay() }
    }

    override func layout() {
        super.layout()
        CATransaction.begin(); CATransaction.setDisableActions(true)
        for l in [face1, face2, danceBox, hourBox, mini] as [CALayer] { l.frame = bounds }
        danceLayer.frame = bounds; hourLayer.frame = bounds
        place(face2Mask, face2Shown ? bounds : .zero)
        place(danceMask, danceShown ? bounds : .zero)
        place(hourMask, hourShown ? bounds : .zero)
        CATransaction.commit()
    }

    // MARK: start / stop

    func start(season s: Int) {
        stop()
        season = s
        rules = seasonRules[s] ?? seasonRules[1]!
        clips = UQManifest.load(media)?.seasons["\(s)"]
        running = true
        gen += 1
        let now = uqNow(), cal = Calendar.current
        let h = cal.component(.hour, from: now), sec = cal.component(.second, from: now)
        count = 0; lastStamp = -1; deck = [:]; lastClip = nil; loadedHour = nil; lastTrack = nil; resumeMusicAt = nil
        showVideo = false; showHour = false
        primaryIsColor = true
        setColors(h)
        face2Shown = true; danceShown = false; hourShown = false
        needsLayout = true
        mini.isHidden = true
        updateDigits(now, glow: false)
        prepareDance(for: now.addingTimeInterval(6))
        // music joins in step with the clock: a minute track from the current second
        let frac = now.timeIntervalSince1970.truncatingRemainder(dividingBy: 1)
        playMinuteTrack(rules.timeOfDay(h), offset: Double(sec) + frac)
        // tick on every whole second
        let next = Date(timeIntervalSince1970: (now.timeIntervalSince1970).rounded(.down) + 1.01)
        let t = Timer(fire: next, interval: 1, repeats: true) { [weak self] _ in self?.tick() }
        t.tolerance = 0.01
        RunLoop.main.add(t, forMode: .common)
        timer = t
    }

    func stop() {
        running = false
        gen += 1
        timer?.invalidate(); timer = nil
        dancePlayer.pause(); dancePlayer.replaceCurrentItem(with: nil)
        hourPlayer.pause(); hourPlayer.replaceCurrentItem(with: nil)
        music?.stop(); music = nil
        hourTrack?.stop(); hourTrack = nil
    }

    // MARK: the clock tick

    private func tick() {
        guard running else { return }
        let now = uqNow(), cal = Calendar.current
        let c = cal.dateComponents([.hour, .minute, .second], from: now)
        let h = c.hour!, m = c.minute!, s = c.second!
        let stamp = h * 3600 + m * 60 + s
        guard stamp != lastStamp else { return }
        lastStamp = stamp
        let tod = rules.timeOfDay(h)
        let locked = rules.locked.contains(h)

        updateDigits(now, glow: rules.glow.contains(h))
        if m == 0 && s == 0 { setColors(h); toggleColors(tod) }

        let dir = count
        count = (count + 1) % 4

        // the hour film
        let upcoming = rules.hourStart == 0 ? (m == 0 && s == 0 ? h : (h + 1) % 24) : (h + 1) % 24
        let startsNow = rules.hourStart == 0 ? (m == 0 && s == 0) : (m == 59 && s == rules.hourStart)
        if showHour, s == rules.hourEnd {
            showHour = false
            hide(hourBox, hourMask, layerOf: hourLayer, dir: dir, locked: locked) { [weak self] in self?.hourPlayer.pause() }
            hourShown = false
            mini.isHidden = true
        } else if startsNow, let name = clips?.hour["\(upcoming)"] {
            if loadedHour != upcoming { loadHour(upcoming, name) }
            showHour = true
            hourPlayer.seek(to: .zero); hourPlayer.play()
            show(hourBox, hourMask, dir: dir, animated: true)
            hourShown = true
            if season == 4 { mini.reflect = locked; mini.isHidden = false }
            if showVideo {   // the dance clip goes once the film has wiped over it
                showVideo = false
                let g = gen
                DispatchQueue.main.asyncAfter(deadline: .now() + 0.35) { [weak self] in
                    guard let self, self.gen == g else { return }
                    self.place(self.danceMask, .zero); self.danceShown = false; self.dancePlayer.pause()
                    self.prepareDance(for: uqNow().addingTimeInterval(5))
                }
            }
            if m == 0, let track = rules.hourMusic[rules.timeOfDay(upcoming)] {   // the hour chime replaces the minute music
                playHourTrack(track)
                resumeMusicAt = 30
            }
        }
        if !showHour, loadedHour != upcoming, let name = clips?.hour["\(upcoming)"] { loadHour(upcoming, name) }
        if !mini.isHidden { mini.text = face1.text; mini.setNeedsDisplay() }

        // music: a new 60-second track every minute, in step with the clock
        if let r = resumeMusicAt {
            if s == r { resumeMusicAt = nil; hourTrack?.stop(); hourTrack = nil; playMinuteTrack(tod, offset: Double(s)) }
        } else if s == 0 && hourTrack == nil {
            playMinuteTrack(tod, offset: 0)
        }

        // the clock's colour wipe (stopped in the locked night hours)
        if locked {
            if !face2Shown { place(face2Mask, bounds); face2Shown = true }
        } else {
            let F = bounds
            switch dir {
            case 0: wipe(face2Mask, from: F, to: edge(.bottom)); face2Shown = false
            case 1: wipe(face2Mask, from: edge(.right), to: F); face2Shown = true
            case 2: wipe(face2Mask, from: F, to: edge(.top)); face2Shown = false
            default: wipe(face2Mask, from: edge(.left), to: F); face2Shown = true
            }
        }

        // the dance clips: x6 → x1
        guard !showHour else { return }
        if showVideo, s % 10 == 1 {
            showVideo = false
            toggleColors(tod)
            hide(danceBox, danceMask, layerOf: danceLayer, dir: dir, locked: locked) { [weak self] in self?.dancePlayer.pause() }
            danceShown = false
            prepareDance(for: now.addingTimeInterval(5))
        } else if !showVideo, s % 10 == 6 {
            showVideo = true
            dancePlayer.play()
            show(danceBox, danceMask, dir: dir, animated: !locked)
            danceShown = true
        }
    }

    // MARK: clock face

    private func updateDigits(_ now: Date, glow: Bool) {
        let f = DateFormatter(); f.dateFormat = "HHmmss"
        let t = f.string(from: now)
        let changed = Set(zip(face1.text, t).enumerated().filter { $0.element.0 != $0.element.1 }.map(\.offset))
        for l in [face1, face2] {
            l.text = t
            l.changed = changed
            l.removeAnimation(forKey: "glow")
            if glow, !changed.isEmpty {
                let a = CABasicAnimation(keyPath: "glow")
                a.fromValue = 1; a.toValue = 0; a.duration = 0.9
                l.add(a, forKey: "glow")
            }
            l.setNeedsDisplay()
        }
    }

    private func setColors(_ h: Int) {
        color1 = rgb(rules.colors[h % rules.colors.count])
        germColor.set(color1)
        applyColors()
    }

    // MARK: season 3 germs

    /// The germ clips carry a matte under the picture (tools/germ_matte.py); the hour colour is painted through it,
    /// so the little creatures take the clock's colour for the hour, as the Flash original painted them.
    let germColor = GermColor()
    func germComposition(_ asset: AVAsset) -> AVVideoComposition {
        let colour = germColor
        let comp = AVMutableVideoComposition(asset: asset) { req in
            let src = req.sourceImage, e = src.extent
            let half = e.height / 2
            let picture = src.cropped(to: CGRect(x: e.minX, y: e.minY + half, width: e.width, height: half))
                .transformed(by: CGAffineTransform(translationX: 0, y: -half))
            let matte = src.cropped(to: CGRect(x: e.minX, y: e.minY, width: e.width, height: half))
            let paint = CIImage(color: CIColor(cgColor: colour.get())).cropped(to: matte.extent)
            // (CIAdditionCompositing brightens the paint in the video pipeline; a mask blend keeps the clock's exact colour)
            let out = paint.applyingFilter("CIBlendWithMask", parameters: [kCIInputBackgroundImageKey: picture, kCIInputMaskImageKey: matte])
            req.finish(with: out.cropped(to: matte.extent), context: nil)
        }
        comp.renderSize = CGSize(width: comp.renderSize.width, height: comp.renderSize.height / 2)
        return comp
    }

    /// Day: the clock's colours swap after every clip. Night: colour background, white digits.
    private func toggleColors(_ tod: TimeOfDay) {
        if tod == .day { primaryIsColor.toggle() } else { primaryIsColor = true }
        applyColors()
    }

    private func applyColors() {
        let primary = primaryIsColor ? color1 : white, secondary = primaryIsColor ? white : color1
        face1.fg = primary; face1.bg = secondary
        face2.fg = secondary; face2.bg = primary
        CATransaction.begin(); CATransaction.setDisableActions(true)
        root.backgroundColor = secondary
        CATransaction.commit()
        face1.setNeedsDisplay(); face2.setNeedsDisplay()
    }

    // MARK: wipes

    private enum Edge { case top, bottom, left, right }
    /// A zero-size rect on one edge of the view (the start or end of a wipe).
    private func edge(_ e: Edge) -> CGRect {
        let W = bounds.width, H = bounds.height
        switch e {
        case .top: return CGRect(x: 0, y: H, width: W, height: 0)
        case .bottom: return CGRect(x: 0, y: 0, width: W, height: 0)
        case .left: return CGRect(x: 0, y: 0, width: 0, height: H)
        case .right: return CGRect(x: W, y: 0, width: 0, height: H)
        }
    }

    private func place(_ l: CALayer, _ r: CGRect) {
        CATransaction.begin(); CATransaction.setDisableActions(true)
        l.removeAllAnimations()
        l.position = r.origin; l.bounds = CGRect(origin: .zero, size: r.size)
        CATransaction.commit()
    }

    /// 300 ms, cubic-bezier(.1, 1, .2, 1): the original's quick-out wipe.
    private func wipe(_ l: CALayer, from: CGRect, to: CGRect, done: (() -> Void)? = nil) {
        place(l, to)
        let p = CABasicAnimation(keyPath: "position"); p.fromValue = NSValue(point: from.origin); p.toValue = NSValue(point: to.origin)
        let b = CABasicAnimation(keyPath: "bounds")
        b.fromValue = NSValue(rect: CGRect(origin: .zero, size: from.size)); b.toValue = NSValue(rect: CGRect(origin: .zero, size: to.size))
        let g = CAAnimationGroup(); g.animations = [p, b]; g.duration = 0.3
        g.timingFunction = CAMediaTimingFunction(controlPoints: 0.1, 1, 0.2, 1)
        CATransaction.begin()
        CATransaction.setCompletionBlock(done)
        l.add(g, forKey: "wipe")
        CATransaction.commit()
    }

    private func show(_ box: CALayer, _ mask: CALayer, dir: Int, animated: Bool) {
        box.removeAnimation(forKey: "fade"); box.opacity = 1
        guard animated else { place(mask, bounds); return }
        let from: CGRect = [edge(.top), edge(.right), edge(.bottom), edge(.left)][dir]
        wipe(mask, from: from, to: bounds)
    }

    /// Day: wipe away. Locked night hours: the picture cuts to black, which fades into the clock over 2.8 s.
    private func hide(_ box: CALayer, _ mask: CALayer, layerOf pl: AVPlayerLayer, dir: Int, locked: Bool, done: @escaping () -> Void) {
        if !locked {
            let to: CGRect = [edge(.bottom), edge(.left), edge(.top), edge(.right)][dir]
            wipe(mask, from: bounds, to: to, done: done)
            return
        }
        CATransaction.begin(); CATransaction.setDisableActions(true); pl.isHidden = true; CATransaction.commit()
        let g = gen
        CATransaction.begin()
        CATransaction.setCompletionBlock { [weak self] in
            guard let self, self.gen == g else { return }
            CATransaction.begin(); CATransaction.setDisableActions(true)
            if mask === self.danceMask ? !self.danceShown : !self.hourShown { self.place(mask, .zero) }
            box.opacity = 1; pl.isHidden = false
            CATransaction.commit()
            done()
        }
        let a = CABasicAnimation(keyPath: "opacity")
        a.fromValue = 1; a.toValue = 0; a.duration = 2.8
        a.timingFunction = CAMediaTimingFunction(name: .easeIn)
        a.fillMode = .forwards; a.isRemovedOnCompletion = false
        box.add(a, forKey: "fade")
        CATransaction.commit()
    }

    // MARK: clips

    private func list(_ tod: TimeOfDay) -> [String] {
        guard let c = clips else { return [] }
        switch tod {
        case .midnight: return !(c.midnight ?? []).isEmpty ? c.midnight! : !c.night.isEmpty ? c.night : c.day
        case .night: return c.night.isEmpty ? c.day : c.night
        case .day: return c.day
        }
    }

    /// Loads (paused, at the start) a random clip for the time of day at `date`, never the same twice running.
    private func prepareDance(for date: Date) {
        let tod = rules.timeOfDay(Calendar.current.component(.hour, from: date))
        let all = list(tod)
        guard !all.isEmpty else { return }
        if deck[tod, default: []].isEmpty { deck[tod] = all.shuffled() }
        var name = deck[tod]!.removeFirst()
        if name == lastClip, all.count > 1 {
            if deck[tod]!.isEmpty { deck[tod] = all.shuffled().filter { $0 != name } }
            name = deck[tod]!.removeFirst()
        }
        lastClip = name
        let item = AVPlayerItem(url: media.appendingPathComponent("uniqlock/season\(season)/\(name).mp4"))
        if clips?.germ?.contains(name) == true { item.videoComposition = germComposition(item.asset) }
        dancePlayer.replaceCurrentItem(with: item)
        dancePlayer.pause()
    }

    private func loadHour(_ hour: Int, _ name: String) {
        loadedHour = hour
        hourPlayer.replaceCurrentItem(with: AVPlayerItem(url: media.appendingPathComponent("uniqlock/season\(season)/\(name).mp4")))
        hourPlayer.pause()
    }

    // MARK: music

    private func playMinuteTrack(_ tod: TimeOfDay, offset: Double) {
        let names = rules.music[tod].flatMap { $0.isEmpty ? nil : $0 } ?? rules.music[.day] ?? []
        guard !names.isEmpty else { return }
        let pool = names.count > 1 ? names.filter { $0 != lastTrack } : names
        let name = pool.randomElement()!
        lastTrack = name
        music?.stop()
        music = uqAudioPlayer(media.appendingPathComponent("uniqlock/sound/\(name).mp3"))
        music?.volume = soundEnabled ? volume * SystemOutput.shared.gain : 0
        if let p = music { p.currentTime = min(offset, max(0, p.duration - 0.5)); p.play() }
    }

    private func playHourTrack(_ name: String) {
        music?.stop(); music = nil
        hourTrack?.stop()
        hourTrack = uqAudioPlayer(media.appendingPathComponent("uniqlock/sound/\(name).mp3"))
        hourTrack?.volume = soundEnabled ? volume * SystemOutput.shared.gain : 0
        hourTrack?.play()
    }

    private func applyVolume() {
        music?.volume = soundEnabled ? volume * SystemOutput.shared.gain : 0
        hourTrack?.volume = soundEnabled ? volume * SystemOutput.shared.gain : 0
    }
}

/// The hour colour, read by the germ compositor on AVFoundation's thread.
final class GermColor: @unchecked Sendable {
    private let lock = NSLock()
    private var colour = CGColor(srgbRed: 1, green: 1, blue: 1, alpha: 1)
    func set(_ c: CGColor) { lock.lock(); colour = c; lock.unlock() }
    func get() -> CGColor { lock.lock(); defer { lock.unlock() }; return colour }
}
