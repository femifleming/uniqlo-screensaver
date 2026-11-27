// Headless tests of the UNIQLOCK schedule: every season is run through a whole simulated day, one tick per
// second, against a recording view, and the recorded calls are checked against the rules of the original clock.
using Uniqlock.Core;

static class Program
{
    static int failures, checks;

    static void Check(bool ok, string what)
    {
        checks++;
        if (!ok) { failures++; if (failures <= 60) Console.WriteLine("  FAIL: " + what); }
    }

    static int Main()
    {
        var manifest = Manifest.Parse(File.ReadAllText(Path.Combine(AppContext.BaseDirectory, "fixtures", "uniqlock.json")));
        Run("arguments", ArgsTests);
        Run("season tables", SeasonTables);
        Run("manifest", () => ManifestTests(manifest));
        for (int s = 1; s <= 6; s++) { int season = s; Run($"season {s}: a whole day", () => DayTest(season, manifest)); }
        Run("start mid-minute", () => StartTest(manifest));
        Run("channel shuffle", ShuffleTests);
        Run("media locator", LocatorTests);
        Console.WriteLine(failures == 0 ? $"OK: {checks} checks passed" : $"{failures} of {checks} checks FAILED");
        return failures == 0 ? 0 : 1;
    }

    static void Run(string name, Action t)
    {
        int before = failures;
        try { t(); }
        catch (Exception e) { failures++; Console.WriteLine($"  EXCEPTION in {name}: {e}"); }
        Console.WriteLine($"{(failures == before ? "pass" : "FAIL")}  {name}");
    }

    // ---------------------------------------------------------------- arguments

    static void ArgsTests()
    {
        void A(string line, SaverMode mode, long hwnd = 0)
        {
            var a = SaverArgs.Parse(line.Length == 0 ? Array.Empty<string>() : line.Split(' '));
            Check(a.Mode == mode && a.Hwnd == new IntPtr(hwnd), $"'{line}' -> {a.Mode} {a.Hwnd}, expected {mode} {hwnd}");
        }
        A("", SaverMode.Settings);
        A("/s", SaverMode.Show); A("/S", SaverMode.Show); A("-s", SaverMode.Show);
        A("/p 1234", SaverMode.Preview, 1234); A("/P:5678", SaverMode.Preview, 5678); A("/p5678", SaverMode.Preview, 5678);
        A("/c", SaverMode.Settings); A("/c:4242", SaverMode.Settings, 4242); A("/C 99", SaverMode.Settings, 99);
        A("/selftest x y", SaverMode.SelfTest);
        A("/unknown", SaverMode.Settings);
    }

    // ---------------------------------------------------------------- tables

    static void SeasonTables()
    {
        Check(Seasons.Hours(21, 6).SetEquals(new[] { 21, 22, 23, 0, 1, 2, 3, 4, 5 }), "hours(21, 6) wraps past midnight");
        Check(Seasons.Hours(0, 3).SetEquals(new[] { 0, 1, 2 }), "hours(0, 3)");
        var s1 = Seasons.Get(1); var s2 = Seasons.Get(2);
        Check(s2.ColorFor(2) == s1.ColorFor(20) && s2.ColorFor(20) == s1.ColorFor(2), "season 2 swaps the 2:00 and 20:00 colours");
        Check(s1.ColorFor(15) == new Rgb(0, 160, 233), "season 1 15:00 colour");
        var s5 = Seasons.Get(5);
        Check(s5.TimeOfDay(1) == TimeOfDay.Midnight && s5.TimeOfDay(22) == TimeOfDay.Night && s5.TimeOfDay(12) == TimeOfDay.Day, "season 5 times of day");
        Check(Seasons.Get(3).HourStart == 55 && Seasons.Get(3).HourEnd == 10, "season 3 hour films run 59:55-00:10");
        for (int s = 1; s <= 6; s++) Check(Seasons.Get(s).Colors.Length == 24, $"season {s} has 24 hour colours");
        Check(Seasons.Get(6).Music[TimeOfDay.Day].Length == 14, "season 6 plays all 14 minute tracks");
    }

    static void ManifestTests(Manifest m)
    {
        for (int s = 1; s <= 6; s++) Check(m.Season(s) is { Day.Count: > 0 }, $"manifest has season {s} day clips");
        Check(m.Season(3)!.Germ is { Count: 17 }, "season 3 lists its 17 germ clips");
        Check(m.Season(5)!.Midnight is { Count: > 0 }, "season 5 has midnight clips");
        Check(m.Season(7) == null, "no season 7");
    }

    // ---------------------------------------------------------------- the day test

    sealed class FakeClock : IClock { public DateTime Now { get; set; } }

    sealed record Call(DateTime At, string Name, object?[] Args);

    sealed class RecordingView : IUniqlockView
    {
        readonly FakeClock clock;
        public readonly List<Call> Calls = new();
        public RecordingView(FakeClock c) { clock = c; }
        void R(string n, params object?[] a) => Calls.Add(new(clock.Now, n, a));
        public void SetDigits(string d, IReadOnlyCollection<int> changed, bool glow) => R(nameof(SetDigits), d, changed.ToArray(), glow);
        public void SetColors(Rgb p, Rgb s) => R(nameof(SetColors), p, s);
        public void SetHourColor(Rgb h) => R(nameof(SetHourColor), h);
        public void Place(Layer l, bool shown) => R(nameof(Place), l, shown);
        public void Wipe(Layer l, Edge? from, Edge? to) => R(nameof(Wipe), l, from, to);
        public void FadeOut(Layer l) => R(nameof(FadeOut), l);
        public void LoadDance(string f, bool germ) => R(nameof(LoadDance), f, germ);
        public void PlayDance() => R(nameof(PlayDance));
        public void DropDanceUnderHour(string? f, bool germ) => R(nameof(DropDanceUnderHour), f, germ);
        public void LoadHour(string f) => R(nameof(LoadHour), f);
        public void PlayHour() => R(nameof(PlayHour));
        public void SetMiniClock(bool v, bool reflect, string d) => R(nameof(SetMiniClock), v, reflect, d);
        public void PlayMusic(string f, double off) => R(nameof(PlayMusic), f, off);
        public void PlayHourTrack(string f) => R(nameof(PlayHourTrack), f);
        public void StopHourTrack() => R(nameof(StopHourTrack));
        public void PauseWhenHidden(Layer l) => R(nameof(PauseWhenHidden), l);
    }

    static string Stem(string path) => Path.GetFileNameWithoutExtension(path);

    static void DayTest(int season, Manifest m)
    {
        var rules = Seasons.Get(season);
        var clips = m.Season(season)!;
        var clock = new FakeClock { Now = new DateTime(2026, 3, 1, 23, 59, 30) };
        var view = new RecordingView(clock);
        var e = new UniqlockEngine(view, clock, "MEDIA", new Random(season));
        e.Start(season, m);
        var startCalls = view.Calls.Count;
        Check(view.Calls.Any(c => c.Name == "PlayMusic" && Math.Abs((double)c.Args[1]! - 30) < 0.01), "music joins at the current second on start");

        string? prevDance = view.Calls.LastOrDefault(c => c.Name == "LoadDance")?.Args[0] as string;
        int danceRepeats = 0, wipesInLocked = 0, missedWipes = 0;
        var end = clock.Now.AddDays(1).AddMinutes(1);
        while (clock.Now < end)
        {
            clock.Now = clock.Now.AddSeconds(1);
            int from = view.Calls.Count;
            e.Tick();
            var t = clock.Now; int h = t.Hour, mi = t.Minute, s = t.Second;
            var tick = view.Calls.Skip(from).ToList();
            bool Has(string n, Func<Call, bool>? p = null) => tick.Any(c => c.Name == n && (p == null || p(c)));
            bool locked = rules.Locked.Contains(h);
            string when = $"S{season} {t:HH:mm:ss}";

            // digits every second
            Check(Has("SetDigits", c => (string)c.Args[0]! == t.ToString("HHmmss")), $"{when}: digits");

            // the colour wipe
            bool wiped = Has("Wipe", c => (Layer)c.Args[0]! == Layer.Face2);
            if (locked && wiped) wipesInLocked++;
            if (!locked && !wiped) missedWipes++;

            // hour colour on the hour
            if (mi == 0 && s == 0) Check(Has("SetHourColor", c => (Rgb)c.Args[0]! == rules.ColorFor(h)), $"{when}: hour colour");

            // hour film
            int upcoming = (h + 1) % 24;
            bool filmStart = rules.HourStart == 0 ? (mi == 0 && s == 0) : (mi == 59 && s == rules.HourStart);
            int filmHour = rules.HourStart == 0 ? h : upcoming;
            bool hasFilm = clips.Hour.ContainsKey(filmHour.ToString());
            if (filmStart) Check(Has("PlayHour") == hasFilm, $"{when}: hour film {(hasFilm ? "starts" : "absent")}");
            else Check(!Has("PlayHour"), $"{when}: no hour film off the hour");
            if (filmStart && hasFilm)
            {
                Check(Has("Wipe", c => (Layer)c.Args[0]! == Layer.Hour && c.Args[1] != null && c.Args[2] == null), $"{when}: hour film wipes in");
                if (season == 4) Check(Has("SetMiniClock", c => (bool)c.Args[0]! && (bool)c.Args[1]! == locked), $"{when}: season 4 mini clock");
            }
            int endHour = rules.HourStart == 0 ? h : h;   // the film ends in the new hour
            if (mi == 0 && s == rules.HourEnd && clips.Hour.ContainsKey(endHour.ToString()))
            {
                bool hidden = Has(locked ? "FadeOut" : "Wipe", c => (Layer)c.Args[0]! == Layer.Hour);
                Check(hidden, $"{when}: hour film ends");
                Check(!e.HourShowing, $"{when}: hour film flag cleared");
            }

            // the chime replaces the minute music on the hour, the minute music returns at :30
            var tod = rules.TimeOfDay(h);
            bool chime = mi == 0 && s == 0 && clips.Hour.ContainsKey(h.ToString()) && rules.HourMusic.ContainsKey(tod)
                         && (rules.HourStart == 0);   // season 3 has no chimes
            if (chime)
            {
                Check(Has("PlayHourTrack", c => Stem((string)c.Args[0]!) == rules.HourMusic[tod]), $"{when}: hour chime");
                Check(!Has("PlayMusic"), $"{when}: the chime replaces the minute music");
            }
            if (mi == 0 && s == 30 && clips.Hour.ContainsKey(h.ToString()) && rules.HourMusic.ContainsKey(tod) && rules.HourStart == 0)
            {
                Check(Has("StopHourTrack") && Has("PlayMusic", c => Math.Abs((double)c.Args[1]! - 30) < 0.01), $"{when}: minute music resumes at :30");
            }
            if (s == 0 && !chime)
            {
                var pool = rules.Music.TryGetValue(tod, out var p) && p.Length > 0 ? p : rules.Music[TimeOfDay.Day];
                Check(Has("PlayMusic", c => pool.Contains(Stem((string)c.Args[0]!)) && (double)c.Args[1]! == 0), $"{when}: minute track from the {tod} pool");
            }
            if (s != 0 && s != 30) Check(!Has("PlayMusic"), $"{when}: music only changes on the minute");

            // dance clips: in at x6, out at x1, never during the hour film
            bool filmUp = e.HourShowing || Has("PlayHour");
            if (!filmUp && s % 10 == 6)
            {
                Check(Has("PlayDance"), $"{when}: dance clip starts at x6");
                Check(locked ? Has("Place", c => (Layer)c.Args[0]! == Layer.Dance && (bool)c.Args[1]!)
                             : Has("Wipe", c => (Layer)c.Args[0]! == Layer.Dance && c.Args[2] == null), $"{when}: dance clip {(locked ? "cuts" : "wipes")} in");
            }
            if (s % 10 != 6) Check(!Has("PlayDance"), $"{when}: dance only at x6");
            if (Has("PlayDance") && filmUp) Check(false, $"{when}: dance during hour film");
            if (Has("LoadDance") || Has("DropDanceUnderHour"))
            {
                var c = tick.Last(c => c.Name is "LoadDance" or "DropDanceUnderHour");
                var f = (string?)c.Args[0];
                if (f != null)
                {
                    var name = Stem(f);
                    if (f == prevDance) danceRepeats++;
                    prevDance = f;
                    Check(f.Contains($"season{season}"), $"{when}: clip from the right season");
                    var tod5 = rules.TimeOfDay(t.AddSeconds(5).Hour);
                    var list = tod5 switch
                    {
                        TimeOfDay.Midnight => clips.Midnight is { Count: > 0 } mn ? mn : clips.Night.Count > 0 ? clips.Night : clips.Day,
                        TimeOfDay.Night => clips.Night.Count > 0 ? clips.Night : clips.Day,
                        _ => clips.Day,
                    };
                    Check(list.Contains(name), $"{when}: clip {name} belongs to the {tod5} list");
                    Check((bool)c.Args[1]! == (clips.Germ?.Contains(name) ?? false), $"{when}: germ flag of {name}");
                }
            }
            if (s % 10 == 1 && tick.Any(c => c.Name == "PauseWhenHidden" && (Layer)c.Args[0]! == Layer.Dance))
                Check(Has(locked ? "FadeOut" : "Wipe", c => (Layer)c.Args[0]! == Layer.Dance), $"{when}: dance leaves by {(locked ? "fade" : "wipe")}");
        }
        Check(wipesInLocked == 0, $"S{season}: no colour wipes in the locked hours ({wipesInLocked})");
        Check(missedWipes == 0, $"S{season}: a colour wipe every second outside the locked hours ({missedWipes} missed)");
        Check(danceRepeats == 0, $"S{season}: never the same clip twice running ({danceRepeats})");
        int films = view.Calls.Count(c => c.Name == "PlayHour");
        Check(films == clips.Hour.Count + (season == 3 ? 0 : 0) || films == clips.Hour.Count + 1, $"S{season}: {films} hour films for {clips.Hour.Count} listed");
        Console.WriteLine($"      S{season}: {view.Calls.Count - startCalls} calls, {films} hour films, " +
                          $"{view.Calls.Count(c => c.Name == "PlayDance")} dance clips, {view.Calls.Count(c => c.Name == "PlayMusic")} music starts");
    }

    static void StartTest(Manifest m)
    {
        var clock = new FakeClock { Now = new DateTime(2026, 6, 1, 14, 22, 37, 500) };
        var view = new RecordingView(clock);
        var e = new UniqlockEngine(view, clock, "MEDIA", new Random(1));
        e.Start(1, m);
        var music = view.Calls.Single(c => c.Name == "PlayMusic");
        Check(Math.Abs((double)music.Args[1]! - 37.5) < 0.01, "music offset = second + fraction");
        Check(view.Calls.Any(c => c.Name == "SetColors" && (Rgb)c.Args[0]! == Seasons.Get(1).ColorFor(14) && (Rgb)c.Args[1]! == Rgb.White), "starts with colour digits on white");
        Check(view.Calls.Count(c => c.Name == "LoadDance") == 1, "one clip preloaded");
        Check(view.Calls.Any(c => c.Name == "Place" && (Layer)c.Args[0]! == Layer.Dance && !(bool)c.Args[1]!), "dance hidden at start");
        // stopped engine does nothing
        e.Stop(); int n = view.Calls.Count; clock.Now = clock.Now.AddSeconds(1); e.Tick();
        Check(view.Calls.Count == n, "no ticks after Stop");
        // a missing manifest: clock and music still run, no clips
        var v2 = new RecordingView(clock); var e2 = new UniqlockEngine(v2, clock, "MEDIA", new Random(2));
        e2.Start(2, null);
        for (int i = 0; i < 30; i++) { clock.Now = clock.Now.AddSeconds(1); e2.Tick(); }
        Check(!v2.Calls.Any(c => c.Name is "LoadDance" or "LoadHour"), "no clips without a manifest");
        Check(v2.Calls.Count(c => c.Name == "SetDigits") == 31, "clock runs without a manifest");
    }

    static void ShuffleTests()
    {
        var all = Enum.GetValues<Channel>();
        var sh = new ChannelShuffler(all, new Random(3));
        Channel? prev = null;
        var seen = new HashSet<Channel>();
        for (int i = 0; i < 500; i++)
        {
            var c = sh.Next()!.Value;
            Check(c != prev, "shuffle never repeats a channel");
            prev = c; seen.Add(c);
        }
        Check(seen.Count == all.Length, "shuffle reaches every channel");
        var one = new ChannelShuffler(new[] { Channel.Uniqlock2 });
        Check(one.Next() == Channel.Uniqlock2 && one.Next() == Channel.Uniqlock2, "a single channel repeats");
        Check(new ChannelShuffler(Array.Empty<Channel>()).Next() == null, "no channels -> null");
        Check(!ChannelShuffler.Timed(Channel.Wakeup) && ChannelShuffler.Timed(Channel.Calendar), "wake up advances on film end");
        Check(Lineup.LoopsFor(Lineup.CalendarMovies[1]) == 2 && Lineup.LoopsFor(Lineup.CalendarMovies[0]) == 3, "calendar loop counts");
        Check(Lineup.Title(Channel.Uniqlock3) == "UNIQLOCK SEASON 3", "titles");
    }

    static void LocatorTests()
    {
        var root = Path.Combine(Path.GetTempPath(), "uq-test-" + Guid.NewGuid().ToString("N"));
        var local = Path.Combine(root, "local"); var exe = Path.Combine(root, "exe");
        Directory.CreateDirectory(local); Directory.CreateDirectory(exe);
        try
        {
            Check(MediaLocator.Find(local, exe) == null, "no media -> null");
            Directory.CreateDirectory(Path.Combine(exe, "media", "uniqlock"));
            File.WriteAllText(Path.Combine(exe, "media", "uniqlock", "uniqlock.json"), "{\"seasons\":{},\"sounds\":{}}");
            Check(MediaLocator.Find(local, exe) == Path.Combine(exe, "media"), "media next to the .scr");
            Directory.CreateDirectory(Path.Combine(local, "UNIQLO SCREENSAVER", "media", "calendar"));
            Check(MediaLocator.Find(local, exe) == Path.Combine(local, "UNIQLO SCREENSAVER", "media"), "the installed folder wins");
            var media = Path.Combine(local, "UNIQLO SCREENSAVER", "media");
            Check(!Lineup.Available(Channel.Calendar, media, null), "calendar needs its films");
            File.WriteAllText(Lineup.CalendarPath(media, Lineup.CalendarMovies[3]), "x");
            Check(Lineup.Available(Channel.Calendar, media, null) && Lineup.InstalledCalendar(media).Length == 1, "one film is enough");
            Check(!Lineup.Available(Channel.Uniqlock1, media, null), "UNIQLOCK needs a manifest");
        }
        finally { Directory.Delete(root, true); }
    }
}
