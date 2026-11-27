// The UNIQLOCK clock, played the way the original Flash clock did (a port of UniqlockView in
// src/Uniqlock.swift). This class only decides WHAT happens each second; IUniqlockView does the drawing,
// video and sound, so the schedule can be tested without a screen.
//  - every 10 seconds: the clock (x1 -> x6), then a 5-second dance clip (x6 -> x1)
//  - the clock flips between the hour's colour and white every second with a wipe that turns
//    top -> right -> bottom -> left; in the night hours it stops ("locked") and the digits glow
//  - on the hour a film plays (hh:00:00-00:30; season 3: hh-1:59:55-00:10) with its own chime
//  - music is a 60-second loop per minute, in step with the clock
namespace Uniqlock.Core;

/// <summary>The edges a wipe runs to or from.</summary>
public enum Edge { Top, Right, Bottom, Left }

public enum Layer { Face2, Dance, Hour }

public interface IUniqlockView
{
    /// <summary>Six digits "HHmmss"; <paramref name="changed"/> = indices that changed (they glow if <paramref name="glow"/>).</summary>
    void SetDigits(string digits, IReadOnlyCollection<int> changed, bool glow);
    /// <summary>Face 1 (bottom) draws <paramref name="primary"/> digits on <paramref name="secondary"/>; face 2 the reverse.</summary>
    void SetColors(Rgb primary, Rgb secondary);
    /// <summary>The hour colour, painted into the season 3 germ clips.</summary>
    void SetHourColor(Rgb hour);
    /// <summary>Shows a layer at once (true) or hides it at once (false), cancelling any animation.</summary>
    void Place(Layer layer, bool shown);
    /// <summary>300 ms wipe; null = the whole view, an edge = a zero-size strip on that edge.</summary>
    void Wipe(Layer layer, Edge? from, Edge? to);
    /// <summary>Locked night hours: the picture cuts to black and the black fades into the clock over 2.8 s, then the layer is hidden.</summary>
    void FadeOut(Layer layer);
    /// <summary>Loads a dance clip, paused on its first frame. <paramref name="germ"/>: picture over matte (960x1080).</summary>
    void LoadDance(string file, bool germ);
    void PlayDance();
    /// <summary>The hour film has wiped over the dance clip: after 350 ms hide the dance at once and load <paramref name="nextFile"/>.</summary>
    void DropDanceUnderHour(string? nextFile, bool nextGerm);
    void LoadHour(string file);
    /// <summary>Rewinds and plays the hour film.</summary>
    void PlayHour();
    /// <summary>Season 4's small clock under the hour films (with its reflection at night).</summary>
    void SetMiniClock(bool visible, bool reflect, string digits);
    /// <summary>A minute track, joined <paramref name="offset"/> seconds in. Replaces whatever plays.</summary>
    void PlayMusic(string file, double offset);
    /// <summary>The hour chime; stops the minute music.</summary>
    void PlayHourTrack(string file);
    void StopHourTrack();
    /// <summary>Called after the hide animation of a layer: pause its video.</summary>
    void PauseWhenHidden(Layer layer);
}

public interface IClock { DateTime Now { get; } }
public sealed class SystemClock : IClock
{
    public TimeSpan Offset { get; set; }
    public DateTime Now => DateTime.Now + Offset;
}

public sealed class UniqlockEngine
{
    readonly IUniqlockView view;
    readonly IClock clock;
    readonly Random rng;
    readonly string media;

    public int Season { get; private set; } = 1;
    public SeasonRules Rules { get; private set; } = Seasons.Get(1);
    SeasonClips? clips;

    int lastStamp = -1;
    int count;                   // wipe direction: 0 top, 1 right, 2 bottom, 3 left
    Rgb color1 = Rgb.White;
    bool primaryIsColor = true;
    bool showVideo, showHour;
    bool face2Shown = true;
    readonly Dictionary<TimeOfDay, List<string>> deck = new();
    string? lastClip;
    int? loadedHour;
    string? lastTrack;
    bool hourTrackPlaying;
    int? resumeMusicAt;
    string digits = "000000";
    bool miniVisible;
    public bool Running { get; private set; }

    // Inspection for tests
    public bool DanceShowing => showVideo;
    public bool HourShowing => showHour;
    public bool PrimaryIsColor => primaryIsColor;
    public string? CurrentClip => lastClip;

    public UniqlockEngine(IUniqlockView view, IClock clock, string mediaDir, Random? rng = null)
    {
        this.view = view; this.clock = clock; media = mediaDir; this.rng = rng ?? new Random();
    }

    string ClipPath(string name) => Path.Combine(media, "uniqlock", $"season{Season}", name + ".mp4");
    string SoundPath(string name) => Path.Combine(media, "uniqlock", "sound", name + ".mp3");

    public void Start(int season, Manifest? manifest)
    {
        Season = season;
        Rules = Seasons.Get(season);
        clips = manifest?.Season(season);
        Running = true;
        var now = clock.Now;
        int h = now.Hour, sec = now.Second;
        count = 0; lastStamp = -1; deck.Clear(); lastClip = null; loadedHour = null; lastTrack = null; resumeMusicAt = null;
        hourTrackPlaying = false; showVideo = false; showHour = false; primaryIsColor = true; miniVisible = false;
        digits = "000000";
        SetColors(h);
        face2Shown = true;
        view.Place(Layer.Face2, true);
        view.Place(Layer.Dance, false);
        view.Place(Layer.Hour, false);
        view.SetMiniClock(false, false, digits);
        UpdateDigits(now, false);
        PrepareDance(now.AddSeconds(6));
        // music joins in step with the clock: a minute track from the current second
        PlayMinuteTrack(Rules.TimeOfDay(h), sec + now.Millisecond / 1000.0);
    }

    public void Stop() { Running = false; }

    /// <summary>Call on (or just after) every whole second.</summary>
    public void Tick()
    {
        if (!Running) return;
        var now = clock.Now;
        int h = now.Hour, m = now.Minute, s = now.Second;
        int stamp = h * 3600 + m * 60 + s;
        if (stamp == lastStamp) return;
        lastStamp = stamp;
        var tod = Rules.TimeOfDay(h);
        bool locked = Rules.Locked.Contains(h);

        UpdateDigits(now, Rules.Glow.Contains(h));
        if (m == 0 && s == 0) { SetColors(h); ToggleColors(tod); }

        int dir = count;
        count = (count + 1) % 4;

        // the hour film
        int upcoming = Rules.HourStart == 0 ? (m == 0 && s == 0 ? h : (h + 1) % 24) : (h + 1) % 24;
        bool startsNow = Rules.HourStart == 0 ? (m == 0 && s == 0) : (m == 59 && s == Rules.HourStart);
        string? hourName = null;
        clips?.Hour.TryGetValue(upcoming.ToString(), out hourName);
        if (showHour && s == Rules.HourEnd)
        {
            showHour = false;
            Hide(Layer.Hour, dir, locked);
            miniVisible = false;
            view.SetMiniClock(false, false, digits);
        }
        else if (startsNow && hourName != null)
        {
            if (loadedHour != upcoming) LoadHour(upcoming, hourName);
            showHour = true;
            view.PlayHour();
            Show(Layer.Hour, dir, animated: true);
            if (Season == 4) { miniVisible = true; view.SetMiniClock(true, locked, digits); }
            if (showVideo)   // the dance clip goes once the film has wiped over it
            {
                showVideo = false;
                var next = PickDance(now.AddSeconds(5));
                view.DropDanceUnderHour(next == null ? null : ClipPath(next), next != null && IsGerm(next));
            }
            if (m == 0 && Rules.HourMusic.TryGetValue(Rules.TimeOfDay(upcoming), out var track))
            {   // the hour chime replaces the minute music
                view.PlayHourTrack(SoundPath(track));
                hourTrackPlaying = true;
                resumeMusicAt = 30;
            }
        }
        if (!showHour && loadedHour != upcoming && hourName != null) LoadHour(upcoming, hourName);
        if (miniVisible) view.SetMiniClock(true, locked, digits);

        // music: a new 60-second track every minute, in step with the clock
        if (resumeMusicAt is int r)
        {
            if (s == r)
            {
                resumeMusicAt = null;
                view.StopHourTrack(); hourTrackPlaying = false;
                PlayMinuteTrack(tod, s);
            }
        }
        else if (s == 0 && !hourTrackPlaying) PlayMinuteTrack(tod, 0);

        // the clock's colour wipe (stopped in the locked night hours)
        if (locked)
        {
            if (!face2Shown) { view.Place(Layer.Face2, true); face2Shown = true; }
        }
        else
        {
            switch (dir)
            {
                case 0: view.Wipe(Layer.Face2, null, Edge.Bottom); face2Shown = false; break;
                case 1: view.Wipe(Layer.Face2, Edge.Right, null); face2Shown = true; break;
                case 2: view.Wipe(Layer.Face2, null, Edge.Top); face2Shown = false; break;
                default: view.Wipe(Layer.Face2, Edge.Left, null); face2Shown = true; break;
            }
        }

        // the dance clips: x6 -> x1
        if (showHour) return;
        if (showVideo && s % 10 == 1)
        {
            showVideo = false;
            ToggleColors(tod);
            Hide(Layer.Dance, dir, locked);
            PrepareDance(now.AddSeconds(5));
        }
        else if (!showVideo && s % 10 == 6)
        {
            showVideo = true;
            view.PlayDance();
            Show(Layer.Dance, dir, animated: !locked);
        }
    }

    // MARK: clock face

    void UpdateDigits(DateTime now, bool glow)
    {
        var t = now.ToString("HHmmss", System.Globalization.CultureInfo.InvariantCulture);
        var changed = Enumerable.Range(0, 6).Where(i => digits[i] != t[i]).ToArray();
        digits = t;
        view.SetDigits(t, changed, glow && changed.Length > 0);
    }

    void SetColors(int h)
    {
        color1 = Rules.ColorFor(h);
        view.SetHourColor(color1);
        ApplyColors();
    }

    /// <summary>Day: the clock's colours swap after every clip. Night: colour background, white digits.</summary>
    void ToggleColors(TimeOfDay tod)
    {
        if (tod == TimeOfDay.Day) primaryIsColor = !primaryIsColor; else primaryIsColor = true;
        ApplyColors();
    }

    void ApplyColors()
    {
        var primary = primaryIsColor ? color1 : Rgb.White;
        var secondary = primaryIsColor ? Rgb.White : color1;
        view.SetColors(primary, secondary);
    }

    // MARK: wipes

    static readonly Edge[] ShowFrom = { Edge.Top, Edge.Right, Edge.Bottom, Edge.Left };
    static readonly Edge[] HideTo = { Edge.Bottom, Edge.Left, Edge.Top, Edge.Right };

    void Show(Layer l, int dir, bool animated)
    {
        if (!animated) view.Place(l, true);
        else view.Wipe(l, ShowFrom[dir], null);
    }

    /// <summary>Day: wipe away. Locked night hours: cut to black, fade into the clock.</summary>
    void Hide(Layer l, int dir, bool locked)
    {
        if (locked) view.FadeOut(l);
        else view.Wipe(l, null, HideTo[dir]);
        view.PauseWhenHidden(l);
    }

    // MARK: clips

    List<string> List(TimeOfDay tod)
    {
        if (clips == null) return new();
        return tod switch
        {
            TimeOfDay.Midnight => clips.Midnight is { Count: > 0 } mn ? mn : clips.Night.Count > 0 ? clips.Night : clips.Day,
            TimeOfDay.Night => clips.Night.Count == 0 ? clips.Day : clips.Night,
            _ => clips.Day,
        };
    }

    bool IsGerm(string name) => clips?.Germ?.Contains(name) == true;

    List<string> Shuffled(IEnumerable<string> src)
    {
        var a = src.ToList();
        for (int i = a.Count - 1; i > 0; i--) { int j = rng.Next(i + 1); (a[i], a[j]) = (a[j], a[i]); }
        return a;
    }

    /// <summary>A random clip for the time of day at <paramref name="date"/>, never the same twice running.</summary>
    string? PickDance(DateTime date)
    {
        var tod = Rules.TimeOfDay(date.Hour);
        var all = List(tod);
        if (all.Count == 0) return null;
        if (!deck.TryGetValue(tod, out var d) || d.Count == 0) deck[tod] = d = Shuffled(all);
        var name = d[0]; d.RemoveAt(0);
        if (name == lastClip && all.Count > 1)
        {
            if (d.Count == 0) deck[tod] = d = Shuffled(all.Where(n => n != name));
            name = d[0]; d.RemoveAt(0);
        }
        lastClip = name;
        return name;
    }

    void PrepareDance(DateTime date)
    {
        var name = PickDance(date);
        if (name != null) view.LoadDance(ClipPath(name), IsGerm(name));
    }

    void LoadHour(int hour, string name)
    {
        loadedHour = hour;
        view.LoadHour(ClipPath(name));
    }

    // MARK: music

    void PlayMinuteTrack(TimeOfDay tod, double offset)
    {
        var names = Rules.Music.TryGetValue(tod, out var n) && n.Length > 0 ? n
                  : Rules.Music.TryGetValue(TimeOfDay.Day, out var d) ? d : Array.Empty<string>();
        if (names.Length == 0) return;
        var pool = names.Length > 1 ? names.Where(x => x != lastTrack).ToArray() : names;
        var name = pool[rng.Next(pool.Length)];
        lastTrack = name;
        view.PlayMusic(SoundPath(name), offset);
    }
}
