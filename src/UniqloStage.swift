// Shared player for the UNIQLO SCREENSAVER rebuild (app + .saver).
// Channels mirror the original GIZMO screensaver's LINEUP:
//   UNIQLO CALENDAR, UNIQLO WAKE UP, UNIQLOCK SEASON 1-6, UNIQLO GRID (content not archived)
import AppKit
import AVFoundation
import QuartzCore
import CoreAudio

// MARK: - Channels

public enum UniqloChannel: String, CaseIterable {
    case calendar, wakeup, uniqlock6, uniqlock5, uniqlock4, uniqlock3, uniqlock2, uniqlock1, grid

    public var title: String {
        switch self {
        case .calendar: return "UNIQLO CALENDAR"
        case .wakeup: return "UNIQLO WAKE UP"
        case .grid: return "UNIQLO GRID"
        default: return "UNIQLOCK SEASON \(season!)"
        }
    }
    public var season: Int? { rawValue.hasPrefix("uniqlock") ? Int(rawValue.dropFirst(8)) : nil }
    var thumb: String {
        switch self {
        case .uniqlock5, .uniqlock6, .grid: return rawValue + ".jpg"
        default: return rawValue + ".png"
        }
    }
}

private struct Movie { let file: String; let location: String }

// From the original calendar/contents.xml
private let calendarMovies: [Movie] = [
    Movie(file: "001_sep2009_hikari_pro_kobe_tetsujin_project_kobe_hyogo", location: "(C)HIKARI PRO / KOBE TETSUJIN PROJECT / KOBE, HYOGO"),
    Movie(file: "002_mar2010_tsuetate_onsen_oguni_kumamoto", location: "TSUETATE ONSEN / OGUNI, KUMAMOTO"),
    Movie(file: "005_july2009_hirakata_park_hirakata_osaka", location: "HIRAKATA PARK / HIRAKATA, OSAKA"),
    Movie(file: "011_oct2010_hitotsubashi_university_kunitachi_tokyo", location: "HITOTSUBASHI UNIVERSITY / KUNITACHI, TOKYO"),
    Movie(file: "012_oct2010_giant_beetle_robot_show_in_39th_kusushi_festival_shimotsuke_tochigi", location: "GIANT BEETLE ROBOT SHOW IN 39TH KUSUSHI FESTIVAL / SHIMOTSUKE, TOCHIGI"),
    Movie(file: "015_april2009_shizuokamatsuri_shizuoka", location: "SHIZUOKA MATSURI / SHIZUOKA"),
    Movie(file: "016_april2009_kyotostation_kyoto", location: "KYOTO STATION / KYOTO"),
    Movie(file: "028_dec2010_tsuchiyu_onsen_sagamiyaryokan_fukushima", location: "TSUCHIYU ONSEN, SAGAMIYARYOKAN / FUKUSHIMA"),
    Movie(file: "042_apr2010_rakutenchi_amusement_park_beppu_oita", location: "RAKUTENCHI / BEPPU, OITA"),
    Movie(file: "063_sep2010_kawagoe_high_school_saitama", location: "KAWAGOE HIGH SCHOOL / KAWAGOE, SAITAMA"),
]

// From the original wakeup/contents.xml
private let wakeupMovies: [(file: String, weather: String, label: String)] = [
    ("yu-002", "sunny", "SUNNY"), ("yu-004", "partlycloudy", "PARTLY CLOUDY"), ("yu-007", "rainy", "RAINY"),
]

// Music menu names from the original calendar/main.swf
public let uniqloMusic: [(title: String, file: String)] = [
    ("SPRING (VOL.01)", "bgm_21"), ("SUMMER (VOL.02)", "bgm_vol2_all_64kbps"),
    ("FALL (VOL.03)", "bgm_vol3_all_64kbps"), ("WINTER (VOL.04)", "bgm_vol4_all_64kbps"),
    ("SPRING (VOL.05)", "bgm_vol5_all_64kbps"), ("SUMMER (VOL.06)", "bgm_vol6_all_64kbps"),
    ("FALL (VOL.07)", "bgm_vol7_all_64kbps"), ("WINTER (VOL.08)", "bgm_vol8_all_64kbps"),
]
public var uniqloLocations: [String] { calendarMovies.map(\.location) }

let uqRed = NSColor(srgbRed: 0.90, green: 0.13, blue: 0.12, alpha: 1)
let uqBar = NSColor(srgbRed: 0.20, green: 0.20, blue: 0.20, alpha: 1)
// Calendar side-panel colour per month (April's orange is from the original; the rest are picked to match)
let monthColors: [NSColor] = [
    (0.47, 0.62, 0.78), (0.80, 0.55, 0.62), (0.56, 0.72, 0.45), (0.91, 0.64, 0.36),
    (0.42, 0.70, 0.55), (0.40, 0.62, 0.75), (0.25, 0.60, 0.80), (0.95, 0.60, 0.20),
    (0.75, 0.55, 0.35), (0.80, 0.42, 0.28), (0.58, 0.45, 0.38), (0.75, 0.25, 0.25),
].map { NSColor(srgbRed: $0.0, green: $0.1, blue: $0.2, alpha: 1) }

func uqFont(_ size: CGFloat, black: Bool = false) -> NSFont {
    NSFont(name: black ? "HelveticaNeue-CondensedBlack" : "HelveticaNeue-Bold", size: size) ?? .boldSystemFont(ofSize: size)
}

func drawText(_ s: String, _ size: CGFloat, _ color: NSColor, at p: NSPoint, kern: CGFloat = 0.06,
              black: Bool = false, align: NSTextAlignment = .left, width: CGFloat = 0) {
    let attrs: [NSAttributedString.Key: Any] = [.font: uqFont(size, black: black), .foregroundColor: color, .kern: size * kern]
    let str = NSAttributedString(string: s, attributes: attrs)
    var x = p.x
    if align == .center { x = p.x + (width - str.size().width) / 2 }
    if align == .right { x = p.x + width - str.size().width }
    str.draw(at: NSPoint(x: x, y: p.y))
}

// MARK: - Stage

public final class UniqloStage: NSView {
    public private(set) var channel: UniqloChannel = .calendar
    public private(set) var shuffle = false
    public var rotation: Set<UniqloChannel> = [.calendar, .wakeup] { didSet { onChange?() } }
    public var soundEnabled: Bool { didSet { applySound(); panel.needsDisplay = true; onChange?() } }
    public var volume: Float = 0.8 { didSet { applySound() } }
    public var musicSeries: Int? { didSet { panel.needsDisplay = true; if channel == .calendar && running { startMusic() } } }
    public var fixedMovie: Int? { didSet { if channel == .calendar && running { calendarQueue = []; nextCalendarMovie() } } }
    public var showClock = true { didSet { overlay.needsDisplay = true } }
    public private(set) var nowPlaying = ""
    /// Fires whenever channel / music / settings change (host updates menus and saves settings).
    public var onChange: (() -> Void)?
    public var lineupVisible: Bool { !lineup.isHidden }

    let media: URL
    private let player = AVPlayer()
    private let videoView = NSView()
    private let videoLayer = AVPlayerLayer()
    private let fadeLayer = CALayer()
    let overlay = OverlayView()
    let panel = CalendarPanel()
    let lineup = LineupView()
    let uniqlock: UniqlockView
    private let lineupTab = LineupTab()
    private var music: AVAudioPlayer?
    private var jingle: AVAudioPlayer?
    private var musicQueue: [URL] = []
    private var calendarQueue: [Movie] = []
    private var loopsLeft = 0
    private var gen = 0                 // invalidates stale async callbacks on channel change
    private var clockTimer: Timer?
    private var shuffleTimer: Timer?
    private var endObserver: NSObjectProtocol?
    private var outputObserver: NSObjectProtocol?
    private var tracking: NSTrackingArea?
    private(set) var running = false

    var caption = ""

    public init(frame: NSRect, media: URL, sound: Bool) {
        self.media = media
        self.soundEnabled = sound
        self.uniqlock = UniqlockView(media: media)
        super.init(frame: frame)
        wantsLayer = true
        layer!.backgroundColor = NSColor.black.cgColor
        player.isMuted = true
        player.preventsDisplaySleepDuringVideoPlayback = false
        videoView.wantsLayer = true
        videoView.layer = CALayer()
        videoView.layer!.backgroundColor = NSColor.black.cgColor
        videoLayer.player = player
        videoLayer.videoGravity = .resizeAspectFill
        videoView.layer!.addSublayer(videoLayer)
        fadeLayer.backgroundColor = NSColor.black.cgColor
        videoView.layer!.addSublayer(fadeLayer)
        for v in [videoView, uniqlock, overlay, panel, lineupTab, lineup] as [NSView] { addSubview(v) }
        overlay.stage = self; panel.stage = self; lineup.stage = self; lineupTab.stage = self
        lineup.isHidden = true
        lineupTab.isHidden = true
        uniqlock.isHidden = true
        outputObserver = NotificationCenter.default.addObserver(forName: .uqSystemOutputChanged, object: nil, queue: .main) { [weak self] _ in
            self?.applySound()
        }
    }
    required init?(coder: NSCoder) { fatalError() }
    deinit { stop(); if let o = outputObserver { NotificationCenter.default.removeObserver(o) } }

    public static func available(_ c: UniqloChannel, media: URL) -> Bool {
        let fm = FileManager.default
        switch c {
        case .grid: return false
        case .calendar: return calendarMovies.contains { fm.fileExists(atPath: media.appendingPathComponent("calendar/\($0.file).mp4").path) }
        case .wakeup: return wakeupMovies.contains { fm.fileExists(atPath: media.appendingPathComponent("wakeup/\($0.file).mp4").path) }
        default: return !(UQManifest.load(media)?.seasons["\(c.season!)"]?.day.isEmpty ?? true)
        }
    }
    func available(_ c: UniqloChannel) -> Bool { Self.available(c, media: media) }

    // MARK: lifecycle

    /// Set the starting channel / shuffle before start().
    public func configure(channel c: UniqloChannel, shuffle s: Bool) { channel = c; shuffle = s }

    public func start() {
        guard !running else { return }
        running = true
        endObserver = NotificationCenter.default.addObserver(
            forName: .AVPlayerItemDidPlayToEndTime, object: nil, queue: .main) { [weak self] n in
                guard let self, (n.object as? AVPlayerItem) === self.player.currentItem else { return }
                self.movieEnded()
            }
        clockTimer = Timer.scheduledTimer(withTimeInterval: 1, repeats: true) { [weak self] _ in
            self?.overlay.needsDisplay = true
            self?.panel.needsDisplay = true
        }
        if shuffle { startShuffle() } else { switchTo(channel, force: true) }
    }

    public func stop() {
        running = false
        gen += 1
        clockTimer?.invalidate(); clockTimer = nil
        shuffleTimer?.invalidate(); shuffleTimer = nil
        if let o = endObserver { NotificationCenter.default.removeObserver(o); endObserver = nil }
        player.pause()
        player.replaceCurrentItem(with: nil)
        music?.stop(); music = nil
        jingle?.stop(); jingle = nil
        uniqlock.stop()
    }

    /// Play one channel (stops shuffle).
    public func play(_ c: UniqloChannel) {
        shuffle = false
        shuffleTimer?.invalidate(); shuffleTimer = nil
        switchTo(c, force: true)
    }

    /// SHUFFLE PLAY: rotate through the channels marked "−" (added) in the lineup.
    public func startShuffle() {
        shuffle = true
        let pool = Array(rotation.filter(available))
        let choices = pool.count > 1 ? pool.filter { $0 != channel } : pool
        guard let next = choices.randomElement() else { return }   // no media installed
        switchTo(next, force: true)
        shuffleTimer?.invalidate()
        if next != .wakeup {   // wake up advances when its film ends
            shuffleTimer = Timer.scheduledTimer(withTimeInterval: 180, repeats: false) { [weak self] _ in
                guard let self, self.shuffle, self.running else { return }
                self.startShuffle()
            }
        }
    }

    private func switchTo(_ requested: UniqloChannel, force: Bool) {
        let c = available(requested) ? requested : (UniqloChannel.allCases.first(where: available) ?? .calendar)
        channel = c
        gen += 1
        jingle?.stop(); jingle = nil
        calendarQueue = []
        needsLayout = true
        lineup.needsDisplay = true
        guard running else { onChange?(); return }
        if let s = c.season {   // UNIQLOCK runs its own clock, clips and music
            player.pause(); player.replaceCurrentItem(with: nil)
            music?.stop(); music = nil
            uniqlock.isHidden = false
            uniqlock.soundEnabled = soundEnabled; uniqlock.volume = volume
            uniqlock.start(season: s)
            nowPlaying = c.title
        } else {
            uniqlock.stop(); uniqlock.isHidden = true
        }
        switch c {
        case .calendar: nextCalendarMovie(); startMusic()
        case .wakeup: playWakeup()
        default: break
        }
        onChange?()
    }

    // MARK: calendar

    private func nextCalendarMovie() {
        if let i = fixedMovie, calendarMovies.indices.contains(i) { calendarQueue = [calendarMovies[i]] }
        else if calendarQueue.isEmpty {
            calendarQueue = calendarMovies.filter { FileManager.default.fileExists(atPath: media.appendingPathComponent("calendar/\($0.file).mp4").path) }.shuffled()
            if calendarQueue.isEmpty { return }
        }
        let m = calendarQueue.removeFirst()
        loopsLeft = ["002", "005", "012", "063"].contains(String(m.file.prefix(3))) ? 2 : 3
        caption = m.location
        show(media.appendingPathComponent("calendar/\(m.file).mp4"))
    }

    // MARK: wake up

    private func playWakeup() {
        let fm = FileManager.default
        guard let w = wakeupMovies.filter({ fm.fileExists(atPath: media.appendingPathComponent("wakeup/\($0.file).mp4").path) }).randomElement() else { return }
        loopsLeft = 1
        caption = "TODAY'S WEATHER: \(w.label)"
        show(media.appendingPathComponent("wakeup/\(w.file).mp4"))
        music?.stop(); music = nil
        jingle = uqAudioPlayer(media.appendingPathComponent("weather/\(w.weather).mp3"))
        jingle?.volume = soundEnabled ? volume * SystemOutput.shared.gain : 0
        jingle?.play()
        nowPlaying = "UNIQLO WAKE UP"
    }

    // MARK: playback

    private func show(_ url: URL, fade: Bool = true) {
        let g = gen
        let swap = { [weak self] in
            guard let self, self.running, self.gen == g else { return }
            self.player.replaceCurrentItem(with: AVPlayerItem(url: url))
            self.player.play()
            self.overlay.needsDisplay = true
            CATransaction.begin(); CATransaction.setAnimationDuration(fade ? 0.6 : 0.1)
            self.fadeLayer.opacity = 0
            CATransaction.commit()
        }
        if !fade { swap(); return }
        CATransaction.begin()
        CATransaction.setAnimationDuration(0.35)
        fadeLayer.opacity = 1
        CATransaction.setCompletionBlock(swap)
        CATransaction.commit()
    }

    private func movieEnded() {
        loopsLeft -= 1
        if loopsLeft > 0 { player.seek(to: .zero); player.play(); return }
        switch channel {
        case .calendar: nextCalendarMovie()
        case .wakeup: if shuffle { startShuffle() } else { playWakeup() }
        default: break
        }
    }

    // MARK: audio

    private func startMusic() {
        music?.stop(); music = nil; musicQueue = []
        nextMusic()
    }

    private func nextMusic() {
        if musicQueue.isEmpty {
            if channel == .calendar {
                let idx = musicSeries.map { [$0] } ?? Array(uniqloMusic.indices).shuffled()
                musicQueue = idx.map { media.appendingPathComponent("bgm/\(uniqloMusic[$0].file).mp3") }
            }
        }
        guard !musicQueue.isEmpty else { nowPlaying = ""; return }
        let url = musicQueue.removeFirst()
        music = uqAudioPlayer(url)
        music?.delegate = musicDelegate
        music?.volume = soundEnabled ? volume * SystemOutput.shared.gain : 0
        music?.play()
        nowPlaying = channel == .calendar
            ? (uniqloMusic.first { url.lastPathComponent.hasPrefix($0.file + ".") }?.title ?? "")
            : channel.title
        overlay.needsDisplay = true
        onChange?()
    }

    private lazy var musicDelegate = MusicDelegate { [weak self] in
        guard let self, self.running, self.channel == .calendar else { return }
        self.music = nil
        self.nextMusic()
    }

    public func nextTrack() { if channel == .calendar { music?.stop(); music = nil; nextMusic() } }

    private func applySound() {
        music?.volume = soundEnabled ? volume * SystemOutput.shared.gain : 0
        jingle?.volume = soundEnabled ? volume * SystemOutput.shared.gain : 0
        uniqlock.soundEnabled = soundEnabled; uniqlock.volume = volume
    }

    // MARK: lineup

    public func showLineup() {
        lineup.isHidden = false; lineupTab.isHidden = true
        lineup.needsDisplay = true
        window?.makeFirstResponder(lineup)
    }
    public func hideLineup() { lineup.isHidden = true; lineup.howTo = false }
    public func toggleLineup() { lineupVisible ? hideLineup() : showLineup() }

    // MARK: layout

    var panelWidth: CGFloat { channel == .calendar ? max(150, min(bounds.width * 0.24, bounds.height * 0.32)) : 0 }

    public override func layout() {
        super.layout()
        CATransaction.begin(); CATransaction.setDisableActions(true)
        let pw = panelWidth
        videoView.frame = NSRect(x: 0, y: 0, width: bounds.width - pw, height: bounds.height)
        videoLayer.frame = videoView.bounds
        fadeLayer.frame = videoView.bounds
        overlay.frame = videoView.frame
        uniqlock.frame = videoView.frame
        panel.frame = NSRect(x: bounds.width - pw, y: 0, width: pw, height: bounds.height)
        panel.isHidden = pw == 0
        lineup.frame = bounds
        let tw: CGFloat = 74, th: CGFloat = 22
        lineupTab.frame = NSRect(x: bounds.width - pw - tw - 10, y: bounds.height - th - 10, width: tw, height: th)
        CATransaction.commit()
        [overlay, panel, lineup, lineupTab].forEach { $0.needsDisplay = true }
    }

    public override func updateTrackingAreas() {
        super.updateTrackingAreas()
        if let t = tracking { removeTrackingArea(t) }
        tracking = NSTrackingArea(rect: bounds, options: [.mouseEnteredAndExited, .mouseMoved, .activeAlways, .inVisibleRect], owner: self)
        addTrackingArea(tracking!)
    }
    private var hideTabWork: DispatchWorkItem?
    public override func mouseMoved(with e: NSEvent) {
        guard channel != .calendar, !lineupVisible else { lineupTab.isHidden = true; return }
        lineupTab.isHidden = false
        hideTabWork?.cancel()
        let w = DispatchWorkItem { [weak self] in self?.lineupTab.isHidden = true }
        hideTabWork = w
        DispatchQueue.main.asyncAfter(deadline: .now() + 2.5, execute: w)
    }
    public override func mouseExited(with e: NSEvent) { lineupTab.isHidden = true }

    public override func keyDown(with e: NSEvent) {
        if e.keyCode == 53, lineupVisible { hideLineup() } else { super.keyDown(with: e) }
    }
}

private final class MusicDelegate: NSObject, AVAudioPlayerDelegate {
    let done: () -> Void
    init(_ done: @escaping () -> Void) { self.done = done }
    func audioPlayerDidFinishPlaying(_ p: AVAudioPlayer, successfully: Bool) { done() }
}

// MARK: - Overlay (captions, wake-up clock)

final class OverlayView: NSView {
    weak var stage: UniqloStage?
    override func hitTest(_ p: NSPoint) -> NSView? { nil }

    override func draw(_ r: NSRect) {
        guard let st = stage else { return }
        let w = bounds.width, h = bounds.height, now = Date()
        let shadow = NSShadow(); shadow.shadowColor = NSColor.black.withAlphaComponent(0.5); shadow.shadowBlurRadius = 3
        switch st.channel {
        case .calendar:
            let s = max(7, h * 0.0125)
            shadow.set()
            drawText(st.caption, s, .white, at: NSPoint(x: s * 1.6, y: s * 1.6), kern: 0.08)
            drawText("MUSIC INFO  \(st.nowPlaying)", s, .white, at: NSPoint(x: w * 0.4, y: s * 1.6), kern: 0.08, align: .right, width: w * 0.6 - s * 1.6)
        case .wakeup:
            shadow.set()
            let m = h * 0.045
            drawText("UNIQLO WAKE UP", h * 0.022, .white, at: NSPoint(x: w - m - 300, y: h - m - h * 0.03), kern: 0.15, align: .right, width: 300)
            if st.showClock {
                let tf = DateFormatter(); tf.dateFormat = "HH:mm"
                let df = DateFormatter(); df.locale = Locale(identifier: "en_US_POSIX"); df.dateFormat = "EEEE, MMMM d, yyyy"
                drawText(tf.string(from: now), h * 0.16, .white, at: NSPoint(x: m, y: m + h * 0.03), kern: 0.02, black: true)
                drawText(df.string(from: now).uppercased(), h * 0.026, .white, at: NSPoint(x: m, y: m), kern: 0.1)
            }
            drawText(st.caption, h * 0.018, .white, at: NSPoint(x: w * 0.4, y: m), kern: 0.08, align: .right, width: w * 0.6 - m)
        default: break   // UNIQLOCK draws its own clock (Uniqlock.swift)
        }
    }
}

// MARK: - Calendar side panel

final class CalendarPanel: NSView {
    weak var stage: UniqloStage?
    override var isFlipped: Bool { true }
    override var mouseDownCanMoveWindow: Bool { false }
    private var cells: [NSRect] = []

    static var place: String {
        let id = TimeZone.current.identifier
        let city = id.split(separator: "/").last.map { $0.replacingOccurrences(of: "_", with: " ") } ?? id
        return city.uppercased()
    }

    override func draw(_ r: NSRect) {
        guard let st = stage else { return }
        let w = bounds.width, h = bounds.height, now = Date(), cal = Calendar.current
        monthColors[cal.component(.month, from: now) - 1].setFill(); bounds.fill()
        let line = NSColor.white.withAlphaComponent(0.75)
        let topH = h * 0.29, weatherH = h * 0.205, bottomH = max(18, h * 0.047)
        let rowH = (h - topH - weatherH - bottomH) / 3
        let df = DateFormatter(); df.locale = Locale(identifier: "en_US_POSIX")
        df.dateFormat = "MMMM"; let month = df.string(from: now).uppercased()
        df.dateFormat = "EEEE"; let weekday = df.string(from: now).uppercased()
        df.dateFormat = "d"; let day = df.string(from: now)
        df.dateFormat = "HH:mm"; let time = df.string(from: now)

        // date block, sized from the original 1024x768 layout (panel ≈ 246 x 808 there)
        let k = min(w / 246, h / 808)
        func centered(_ s: String, _ size: CGFloat, _ y: CGFloat, kern: CGFloat = 0.04) {
            let a = NSAttributedString(string: s, attributes: [.font: uqFont(size), .foregroundColor: NSColor.white, .kern: size * kern])
            a.draw(at: NSPoint(x: (w - a.size().width) / 2, y: y))
        }
        centered(month, 22 * k, topH * 0.08)
        centered(day, 96 * k, topH * 0.17, kern: -0.02)
        centered(weekday, 24 * k, topH * 0.64)
        centered(CalendarPanel.place, 9 * k, topH * 0.86, kern: 0.1)

        line.setFill()
        NSRect(x: 0, y: 0, width: 1, height: h).fill()
        NSRect(x: 0, y: topH, width: w, height: 1).fill()
        centered(time, 40 * k, topH + weatherH * 0.3, kern: 0.02)      // weather block -> live clock
        let y0 = topH + weatherH
        NSRect(x: 0, y: y0, width: w, height: 1).fill()

        let labels = ["LINEUP", "SHUFFLE PLAY", "LOCATIONS",
                      st.musicSeries.map { uniqloMusic[$0].title } ?? "ALL SEASONS",
                      "WAKE UP", st.soundEnabled ? "SOUND ON" : "SOUND OFF"]
        cells = []
        let fs = 11.5 * k
        for (i, label) in labels.enumerated() {
            let col = i % 2, row = i / 2
            let rect = NSRect(x: CGFloat(col) * w / 2, y: y0 + CGFloat(row) * rowH, width: w / 2, height: rowH)
            cells.append(rect)
            // long labels wrap onto two lines like "GREETING / CARD" in the original
            let lines = label.count > 10 ? label.split(separator: " ", maxSplits: 1).map(String.init) : [label]
            for (j, l) in lines.enumerated() {
                drawText(l, fs, .white, at: NSPoint(x: rect.minX + 12 * k, y: rect.minY + 14 * k + CGFloat(j) * fs * 1.25), kern: 0.04)
            }
            if row > 0 && col == 0 { NSRect(x: 0, y: rect.minY, width: w, height: 1).fill() }
        }
        NSRect(x: w / 2, y: y0, width: 1, height: rowH * 3).fill()
        NSRect(x: 0, y: h - bottomH, width: w, height: 1).fill()
        drawText("UNIQLO.COM", 9 * k, .white, at: NSPoint(x: 12 * k, y: h - bottomH + (bottomH - 11 * k) / 2), kern: 0.08)
    }

    override func mouseDown(with e: NSEvent) {
        guard let st = stage else { return }
        let p = convert(e.locationInWindow, from: nil)
        guard let idx = cells.firstIndex(where: { $0.contains(p) }) else { return }
        let rect = cells[idx]
        switch idx {
        case 0: st.showLineup()
        case 1: st.startShuffle()
        case 2:
            popup(at: rect, all: "SHUFFLE ALL LOCATIONS", allOn: st.fixedMovie == nil,
                  items: uniqloLocations, selected: st.fixedMovie, action: #selector(pickLocation(_:)))
        case 3:
            popup(at: rect, all: "ALL SEASONS", allOn: st.musicSeries == nil,
                  items: uniqloMusic.map(\.title), selected: st.musicSeries, action: #selector(pickMusic(_:)))
        case 4: st.play(.wakeup)
        case 5: st.soundEnabled.toggle()
        default: break
        }
        needsDisplay = true
    }

    private func popup(at rect: NSRect, all: String, allOn: Bool, items: [String], selected: Int?, action: Selector) {
        let m = NSMenu()
        let a = m.addItem(withTitle: all, action: action, keyEquivalent: "")
        a.tag = -1; a.target = self; a.state = allOn ? .on : .off
        m.addItem(.separator())
        for (i, t) in items.enumerated() {
            let it = m.addItem(withTitle: t, action: action, keyEquivalent: "")
            it.tag = i; it.target = self; it.state = selected == i ? .on : .off
        }
        m.popUp(positioning: nil, at: NSPoint(x: rect.minX, y: rect.maxY), in: self)
    }
    @objc func pickLocation(_ s: NSMenuItem) { stage?.fixedMovie = s.tag >= 0 ? s.tag : nil; stage?.onChange?() }
    @objc func pickMusic(_ s: NSMenuItem) {
        if stage?.soundEnabled == false { stage?.soundEnabled = true }
        stage?.musicSeries = s.tag >= 0 ? s.tag : nil
        stage?.onChange?()
    }
}

// MARK: - LINEUP screen

final class LineupView: NSView {
    weak var stage: UniqloStage?
    var howTo = false { didSet { needsDisplay = true } }
    override var isFlipped: Bool { true }
    override var acceptsFirstResponder: Bool { true }
    override var mouseDownCanMoveWindow: Bool { false }
    private var thumbs: [UniqloChannel: NSImage] = [:]
    private var hits: [(NSRect, () -> Void)] = []

    private func thumb(_ c: UniqloChannel) -> NSImage? {
        if let t = thumbs[c] { return t }
        guard let st = stage else { return nil }
        let t = NSImage(contentsOf: st.media.appendingPathComponent("thumbs/\(c.thumb)"))
        thumbs[c] = t
        return t
    }

    override func draw(_ r: NSRect) {
        guard let st = stage else { return }
        hits = []
        NSColor.white.withAlphaComponent(0.82).setFill(); bounds.fill()
        let w = bounds.width
        let rows = CGFloat((UniqloChannel.allCases.count + 3) / 4)
        // scale from the original 1300px-wide lineup, shrinking if the window is short
        let k = min(w / 1300, bounds.height / (130 + rows * 225))
        let m = 15 * k, gap = 13 * k

        drawText("LINEUP", 50 * k, uqRed, at: NSPoint(x: m, y: 40 * k), kern: 0.02, black: true)
        let how = NSRect(x: 206 * k, y: 52 * k, width: 122 * k, height: 38 * k)
        NSColor.white.setFill(); how.fill()
        uqRed.setStroke(); let hp = NSBezierPath(rect: how.insetBy(dx: 0.5, dy: 0.5)); hp.lineWidth = max(1, 1.5 * k); hp.stroke()
        drawText("HOW TO USE", 11 * k, uqRed, at: NSPoint(x: how.minX, y: how.midY - 7 * k), kern: 0.1, align: .center, width: how.width)
        hits.append((how, { [weak self] in self?.howTo.toggle() }))

        let shuf = NSRect(x: 341 * k, y: 52 * k, width: 220 * k, height: 38 * k)
        (st.shuffle ? uqRed.blended(withFraction: 0.25, of: .black)! : uqRed).setFill(); shuf.fill()
        drawText("SHUFFLE PLAY", 11 * k, .white, at: NSPoint(x: shuf.minX, y: shuf.midY - 7 * k), kern: 0.1, align: .center, width: shuf.width * 0.66)
        NSColor.white.withAlphaComponent(0.6).setFill()
        NSRect(x: shuf.minX + shuf.width * 0.62, y: shuf.minY + 8 * k, width: max(1, k), height: shuf.height - 16 * k).fill()
        drawShuffleIcon(in: NSRect(x: shuf.minX + shuf.width * 0.7, y: shuf.minY + 10 * k, width: shuf.width * 0.2, height: shuf.height - 20 * k))
        hits.append((shuf, { [weak st] in st?.startShuffle(); st?.hideLineup() }))

        let close = NSRect(x: w - m - 120 * k, y: 52 * k, width: 120 * k, height: 38 * k)
        drawText("CLOSE  ✕", 11 * k, uqBar, at: NSPoint(x: close.minX, y: close.midY - 7 * k), kern: 0.1, align: .right, width: close.width)
        hits.append((close, { [weak st] in st?.hideLineup() }))

        let cols = 4
        let tw = (w - 2 * m - CGFloat(cols - 1) * gap) / CGFloat(cols)
        let thH = tw * 160 / 310, barH = tw * 46 / 310
        let top = 115 * k
        for (i, c) in UniqloChannel.allCases.enumerated() {
            let x = m + CGFloat(i % cols) * (tw + gap)
            let y = top + CGFloat(i / cols) * (thH + barH + gap * 1.4)
            drawTile(c, NSRect(x: x, y: y, width: tw, height: thH + barH), thH: thH, barH: barH, k: tw / 310)
        }
        if howTo { drawHowTo(k: w / 1300) }
    }

    private func drawTile(_ c: UniqloChannel, _ tile: NSRect, thH: CGFloat, barH: CGFloat, k: CGFloat) {
        guard let st = stage else { return }
        let avail = st.available(c)
        let playing = st.channel == c
        let thRect = NSRect(x: tile.minX, y: tile.minY, width: tile.width, height: thH)
        if let img = thumb(c) {
            img.draw(in: thRect, from: .zero, operation: .sourceOver, fraction: avail ? 1 : 0.35, respectFlipped: true, hints: nil)
        }
        if playing {
            drawText("NOW PLAYING", 14 * k, uqRed, at: NSPoint(x: thRect.minX, y: thRect.midY - 8 * k), kern: 0.08, align: .center, width: thRect.width)
        }
        let bar = NSRect(x: tile.minX, y: tile.minY + thH, width: tile.width, height: barH)
        (playing ? uqRed : uqBar).setFill(); bar.fill()
        var tx = bar.minX + 8 * k
        if c == .calendar {
            let badge = NSRect(x: tx, y: bar.midY - 8 * k, width: 38 * k, height: 16 * k)
            NSColor.white.setFill(); badge.fill()
            drawText("NEW!", 10 * k, uqRed, at: NSPoint(x: badge.minX, y: badge.minY + 2 * k), kern: 0.05, align: .center, width: badge.width)
            tx = badge.maxX + 6 * k
        }
        drawText(c.title, 13.5 * k, .white, at: NSPoint(x: tx, y: bar.midY - 8.5 * k), kern: 0.1)
        if !avail {
            drawText("NOT ARCHIVED", 9 * k, NSColor.white.withAlphaComponent(0.6), at: NSPoint(x: bar.minX, y: bar.midY - 5 * k), kern: 0.1, align: .right, width: bar.width - 10 * k)
        } else {
            // + / − : add to / remove from SHUFFLE PLAY
            let inRot = st.rotation.contains(c)
            let pm = NSRect(x: bar.maxX - barH, y: bar.minY, width: barH, height: barH)
            NSColor.white.withAlphaComponent(0.7).setFill()
            NSRect(x: pm.minX, y: pm.minY + 9 * k, width: max(1, k), height: barH - 18 * k).fill()
            NSColor.white.setFill()
            let s = barH * 0.32, cx = pm.midX, cy = pm.midY, t = max(1.5, 2.6 * k)
            NSRect(x: cx - s / 2, y: cy - t / 2, width: s, height: t).fill()
            if !inRot { NSRect(x: cx - t / 2, y: cy - s / 2, width: t, height: s).fill() }
            hits.append((pm, { [weak st] in
                guard let st else { return }
                if inRot { st.rotation.remove(c) } else { st.rotation.insert(c) }
            }))
            hits.append((tile, { [weak st] in st?.play(c); st?.hideLineup() }))
        }
        if playing {
            uqRed.setStroke(); let p = NSBezierPath(rect: tile.insetBy(dx: 1, dy: 1)); p.lineWidth = max(2, 2 * k); p.stroke()
        }
    }

    private func drawShuffleIcon(in r: NSRect) {
        NSColor.white.setStroke()
        let p = NSBezierPath(); p.lineWidth = max(1.5, r.height * 0.12)
        let lo = r.minY + r.height * 0.2, hi = r.maxY - r.height * 0.2
        p.move(to: NSPoint(x: r.minX, y: lo)); p.line(to: NSPoint(x: r.minX + r.width * 0.3, y: lo))
        p.line(to: NSPoint(x: r.minX + r.width * 0.65, y: hi)); p.line(to: NSPoint(x: r.maxX, y: hi))
        p.move(to: NSPoint(x: r.minX, y: hi)); p.line(to: NSPoint(x: r.minX + r.width * 0.3, y: hi))
        p.line(to: NSPoint(x: r.minX + r.width * 0.65, y: lo)); p.line(to: NSPoint(x: r.maxX, y: lo))
        p.stroke()
        NSColor.white.setFill()
        let a = r.height * 0.32
        for y in [lo, hi] {   // arrowheads
            let t = NSBezierPath()
            t.move(to: NSPoint(x: r.maxX + a * 0.6, y: y))
            t.line(to: NSPoint(x: r.maxX - a * 0.3, y: y - a * 0.6))
            t.line(to: NSPoint(x: r.maxX - a * 0.3, y: y + a * 0.6))
            t.close(); t.fill()
        }
    }

    private func drawHowTo(k: CGFloat) {
        let box = bounds.insetBy(dx: bounds.width * 0.2, dy: bounds.height * 0.18)
        NSColor.white.setFill(); box.fill()
        uqRed.setStroke(); let bp = NSBezierPath(rect: box); bp.lineWidth = 2; bp.stroke()
        let lines = [
            "HOW TO USE", "",
            "CLICK A CHANNEL TO PLAY IT.",
            "+ / −  ADDS OR REMOVES A CHANNEL FROM SHUFFLE PLAY.",
            "SHUFFLE PLAY CHANGES CHANNEL EVERY FEW MINUTES.",
            "IN UNIQLO CALENDAR, THE SIDE PANEL PICKS",
            "LOCATIONS AND MUSIC (ALL SEASONS / VOL.01-08).",
            "RIGHT-CLICK OR USE THE MENU BAR FOR MORE.",
            "", "CLICK TO CLOSE",
        ]
        let size0 = min(22 * k, box.height / 16)
        var y = box.minY + size0 * 1.5
        for (i, l) in lines.enumerated() {
            let size = i == 0 ? size0 : size0 * 0.55
            drawText(l, size, i == 0 || i == lines.count - 1 ? uqRed : uqBar, at: NSPoint(x: box.minX, y: y), kern: 0.08, black: i == 0, align: .center, width: box.width)
            y += size * 1.8
        }
        hits = [(bounds, { [weak self] in self?.howTo = false })]
    }

    override func mouseDown(with e: NSEvent) {
        let p = convert(e.locationInWindow, from: nil)
        if let hit = hits.first(where: { $0.0.contains(p) }) { hit.1(); needsDisplay = true }
    }
    override func keyDown(with e: NSEvent) { if e.keyCode == 53 { stage?.hideLineup() } else { super.keyDown(with: e) } }
}

/// Small red LINEUP tab that appears on hover when the calendar panel isn't showing.
final class LineupTab: NSView {
    weak var stage: UniqloStage?
    override var mouseDownCanMoveWindow: Bool { false }
    override func draw(_ r: NSRect) {
        uqRed.setFill(); bounds.fill()
        drawText("LINEUP", bounds.height * 0.45, .white, at: NSPoint(x: 0, y: bounds.height * 0.22), kern: 0.12, align: .center, width: bounds.width)
    }
    override func mouseDown(with e: NSEvent) { stage?.showLineup() }
}

// MARK: - System output (follow the computer's volume and mute)

extension Notification.Name { static let uqSystemOutputChanged = Notification.Name("uqSystemOutputChanged") }

/// Watches the system's default output device. The players always play to the system default device
/// (AVAudioPlayer.currentDevice = nil), so the device's own volume applies; on top of that, `gain` is 0 when
/// the device is muted or turned all the way down, so the screen saver is silent whenever the computer is.
/// It never raises the level: the players stay at or below the user's volume.
final class SystemOutput {
    static let shared = SystemOutput()
    private(set) var gain: Float = 1
    private(set) var device = AudioObjectID(kAudioObjectUnknown)
    private var deviceListeners: [(AudioObjectPropertyAddress, AudioObjectPropertyListenerBlock)] = []
    private var ready = false   // no notifications while `shared` is still being created

    private init() {
        var a = AudioObjectPropertyAddress(mSelector: kAudioHardwarePropertyDefaultOutputDevice,
                                           mScope: kAudioObjectPropertyScopeGlobal, mElement: kAudioObjectPropertyElementMain)
        AudioObjectAddPropertyListenerBlock(AudioObjectID(kAudioObjectSystemObject), &a, .main) { [weak self] _, _ in self?.attach() }
        attach()
        ready = true
    }

    private static func get<T>(_ id: AudioObjectID, _ sel: AudioObjectPropertySelector, _ scope: AudioObjectPropertyScope,
                               _ el: UInt32, _ v: inout T) -> Bool {
        var a = AudioObjectPropertyAddress(mSelector: sel, mScope: scope, mElement: el)
        guard AudioObjectHasProperty(id, &a) else { return false }
        var size = UInt32(MemoryLayout<T>.size)
        return AudioObjectGetPropertyData(id, &a, 0, nil, &size, &v) == noErr
    }

    /// Listens to the current default device's volume and mute (main element and channels 1-2).
    private func attach() {
        for (var a, b) in deviceListeners { AudioObjectRemovePropertyListenerBlock(device, &a, .main, b) }
        deviceListeners = []
        var dev = AudioObjectID(kAudioObjectUnknown)
        _ = Self.get(AudioObjectID(kAudioObjectSystemObject), kAudioHardwarePropertyDefaultOutputDevice, kAudioObjectPropertyScopeGlobal,
                     kAudioObjectPropertyElementMain, &dev)
        device = dev
        for sel in [kAudioDevicePropertyVolumeScalar, kAudioDevicePropertyMute] {
            for el: UInt32 in [kAudioObjectPropertyElementMain, 1, 2] {
                var a = AudioObjectPropertyAddress(mSelector: sel, mScope: kAudioDevicePropertyScopeOutput, mElement: el)
                guard AudioObjectHasProperty(dev, &a) else { continue }
                let b: AudioObjectPropertyListenerBlock = { [weak self] _, _ in self?.update() }
                if AudioObjectAddPropertyListenerBlock(dev, &a, .main, b) == noErr { deviceListeners.append((a, b)) }
            }
        }
        update()
    }

    private func update() {
        let dev = device
        var muted = false, loudest: Float32? = nil
        for el: UInt32 in [kAudioObjectPropertyElementMain, 1, 2] {
            var m: UInt32 = 0
            if Self.get(dev, kAudioDevicePropertyMute, kAudioDevicePropertyScopeOutput, el, &m), m != 0, el == kAudioObjectPropertyElementMain { muted = true }
            var v: Float32 = 0
            if Self.get(dev, kAudioDevicePropertyVolumeScalar, kAudioDevicePropertyScopeOutput, el, &v) { loudest = max(loudest ?? 0, v) }
        }
        // a device without its own volume control (some HDMI / USB outputs) reports none: leave the level to it
        let g: Float = muted || (loudest.map { $0 <= 0.0001 } ?? false) ? 0 : 1
        if g != gain {
            gain = g
            if ready { NotificationCenter.default.post(name: .uqSystemOutputChanged, object: nil) }
        }
    }

    /// Debug description (device, volume, mute) for tests.
    var state: String {
        var v: Float32 = -1, m: UInt32 = 0
        _ = Self.get(device, kAudioDevicePropertyVolumeScalar, kAudioDevicePropertyScopeOutput, kAudioObjectPropertyElementMain, &v)
        _ = Self.get(device, kAudioDevicePropertyMute, kAudioDevicePropertyScopeOutput, kAudioObjectPropertyElementMain, &m)
        return "device \(device) volume \(v) mute \(m) gain \(gain)"
    }
}

/// An audio player on the system default output device (follows the user's volume, mute and device choice).
func uqAudioPlayer(_ url: URL) -> AVAudioPlayer? {
    guard let p = try? AVAudioPlayer(contentsOf: url) else { return nil }
    p.currentDevice = nil   // nil = the system default output, never a specific device
    return p
}

// MARK: - Where the media lives

/// The media folder: ~/Library/Application Support/UNIQLO SCREENSAVER/media when the user has one
/// (tools/fetch_media.py builds it from the public sources), otherwise the copy inside the bundle.
public enum UQMedia {
    public static let folderName = "UNIQLO SCREENSAVER"
    /// The real home folder: inside the screen saver sandbox NSHomeDirectory() points into a container.
    static var realHome: URL {
        if let pw = getpwuid(getuid()), let dir = pw.pointee.pw_dir { return URL(fileURLWithPath: String(cString: dir)) }
        return FileManager.default.homeDirectoryForCurrentUser
    }
    public static var userFolder: URL {
        realHome.appendingPathComponent("Library/Application Support/\(folderName)/media", isDirectory: true)
    }
    static func hasMedia(_ u: URL) -> Bool {
        let fm = FileManager.default
        return ["uniqlock/uniqlock.json", "calendar", "wakeup"].contains { fm.fileExists(atPath: u.appendingPathComponent($0).path) }
    }
    public static func locate(bundle: Bundle) -> URL {
        let user = userFolder
        if hasMedia(user) { return user }
        return bundle.resourceURL!.appendingPathComponent("media", isDirectory: true)
    }
}

// MARK: - UNIQLOCK manifest (built from the original swf/contents.xml by tools/convert_ia.py)

struct UQManifest: Decodable {
    struct Season: Decodable { let day: [String]; let night: [String]; let midnight: [String]?; let hour: [String: String]; let germ: [String]? }
    let seasons: [String: Season]
    let sounds: [String: [String]]
    private static var cache: [URL: UQManifest] = [:]
    static func load(_ media: URL) -> UQManifest? {
        if let m = cache[media] { return m }
        guard let d = try? Data(contentsOf: media.appendingPathComponent("uniqlock/uniqlock.json")),
              let m = try? JSONDecoder().decode(UQManifest.self, from: d) else { return nil }
        cache[media] = m
        return m
    }
}
