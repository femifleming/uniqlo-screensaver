// The channels of the original UNIQLO SCREENSAVER line-up and the screen saver's SHUFFLE PLAY
// (a port of UniqloStage in src/UniqloStage.swift).
namespace Uniqlock.Core;

public enum Channel { Calendar, Wakeup, Uniqlock6, Uniqlock5, Uniqlock4, Uniqlock3, Uniqlock2, Uniqlock1 }

public sealed record CalendarMovie(string File, string Location);
public sealed record WakeupMovie(string File, string Weather, string Label);

public static class Lineup
{
    public static int? SeasonOf(Channel c) => c switch
    {
        Channel.Uniqlock1 => 1, Channel.Uniqlock2 => 2, Channel.Uniqlock3 => 3,
        Channel.Uniqlock4 => 4, Channel.Uniqlock5 => 5, Channel.Uniqlock6 => 6, _ => null,
    };

    public static string Title(Channel c) => c switch
    {
        Channel.Calendar => "UNIQLO CALENDAR",
        Channel.Wakeup => "UNIQLO WAKE UP",
        _ => $"UNIQLOCK SEASON {SeasonOf(c)}",
    };

    /// <summary>From the original calendar/contents.xml.</summary>
    public static readonly CalendarMovie[] CalendarMovies =
    {
        new("001_sep2009_hikari_pro_kobe_tetsujin_project_kobe_hyogo", "(C)HIKARI PRO / KOBE TETSUJIN PROJECT / KOBE, HYOGO"),
        new("002_mar2010_tsuetate_onsen_oguni_kumamoto", "TSUETATE ONSEN / OGUNI, KUMAMOTO"),
        new("005_july2009_hirakata_park_hirakata_osaka", "HIRAKATA PARK / HIRAKATA, OSAKA"),
        new("011_oct2010_hitotsubashi_university_kunitachi_tokyo", "HITOTSUBASHI UNIVERSITY / KUNITACHI, TOKYO"),
        new("012_oct2010_giant_beetle_robot_show_in_39th_kusushi_festival_shimotsuke_tochigi", "GIANT BEETLE ROBOT SHOW IN 39TH KUSUSHI FESTIVAL / SHIMOTSUKE, TOCHIGI"),
        new("015_april2009_shizuokamatsuri_shizuoka", "SHIZUOKA MATSURI / SHIZUOKA"),
        new("016_april2009_kyotostation_kyoto", "KYOTO STATION / KYOTO"),
        new("028_dec2010_tsuchiyu_onsen_sagamiyaryokan_fukushima", "TSUCHIYU ONSEN, SAGAMIYARYOKAN / FUKUSHIMA"),
        new("042_apr2010_rakutenchi_amusement_park_beppu_oita", "RAKUTENCHI / BEPPU, OITA"),
        new("063_sep2010_kawagoe_high_school_saitama", "KAWAGOE HIGH SCHOOL / KAWAGOE, SAITAMA"),
    };

    /// <summary>Calendar films that loop twice instead of three times.</summary>
    public static int LoopsFor(CalendarMovie m) => new[] { "002", "005", "012", "063" }.Contains(m.File[..3]) ? 2 : 3;

    /// <summary>From the original wakeup/contents.xml.</summary>
    public static readonly WakeupMovie[] WakeupMovies =
    {
        new("yu-002", "sunny", "SUNNY"), new("yu-004", "partlycloudy", "PARTLY CLOUDY"), new("yu-007", "rainy", "RAINY"),
    };

    /// <summary>Music menu names from the original calendar/main.swf.</summary>
    public static readonly (string Title, string File)[] Music =
    {
        ("SPRING (VOL.01)", "bgm_21"), ("SUMMER (VOL.02)", "bgm_vol2_all_64kbps"),
        ("FALL (VOL.03)", "bgm_vol3_all_64kbps"), ("WINTER (VOL.04)", "bgm_vol4_all_64kbps"),
        ("SPRING (VOL.05)", "bgm_vol5_all_64kbps"), ("SUMMER (VOL.06)", "bgm_vol6_all_64kbps"),
        ("FALL (VOL.07)", "bgm_vol7_all_64kbps"), ("WINTER (VOL.08)", "bgm_vol8_all_64kbps"),
    };

    public static string CalendarPath(string media, CalendarMovie m) => Path.Combine(media, "calendar", m.File + ".mp4");
    public static string WakeupPath(string media, WakeupMovie m) => Path.Combine(media, "wakeup", m.File + ".mp4");
    public static string WeatherPath(string media, WakeupMovie m) => Path.Combine(media, "weather", m.Weather + ".mp3");
    public static string MusicPath(string media, string file) => Path.Combine(media, "bgm", file + ".mp3");

    public static CalendarMovie[] InstalledCalendar(string media) => CalendarMovies.Where(m => File.Exists(CalendarPath(media, m))).ToArray();
    public static WakeupMovie[] InstalledWakeup(string media) => WakeupMovies.Where(m => File.Exists(WakeupPath(media, m))).ToArray();

    public static bool Available(Channel c, string media, Manifest? manifest) => c switch
    {
        Channel.Calendar => InstalledCalendar(media).Length > 0,
        Channel.Wakeup => InstalledWakeup(media).Length > 0,
        _ => manifest?.Season(SeasonOf(c)!.Value) is { Day.Count: > 0 },
    };

    public static Channel[] AvailableChannels(string media, Manifest? manifest) =>
        Enum.GetValues<Channel>().Where(c => Available(c, media, manifest)).ToArray();
}

/// <summary>SHUFFLE PLAY: a random channel other than the current one, every 3 minutes
/// (WAKE UP moves on when its film ends instead).</summary>
public sealed class ChannelShuffler
{
    public static readonly TimeSpan Period = TimeSpan.FromSeconds(180);
    readonly Channel[] pool;
    readonly Random rng;
    public Channel? Current { get; private set; }

    public ChannelShuffler(IEnumerable<Channel> available, Random? rng = null)
    {
        pool = available.ToArray(); this.rng = rng ?? new Random();
    }

    public bool IsEmpty => pool.Length == 0;

    public Channel? Next()
    {
        if (pool.Length == 0) return null;
        var choices = pool.Length > 1 ? pool.Where(c => c != Current).ToArray() : pool;
        Current = choices[rng.Next(choices.Length)];
        return Current;
    }

    /// <summary>Whether the channel advances on a timer (false: it advances when its film ends).</summary>
    public static bool Timed(Channel c) => c != Channel.Wakeup;
}

/// <summary>Where the media lives on Windows: %LOCALAPPDATA%\UNIQLO SCREENSAVER\media (the installer puts it
/// there), or a "media" folder next to the .scr.</summary>
public static class MediaLocator
{
    public const string FolderName = "UNIQLO SCREENSAVER";

    public static bool HasMedia(string dir) =>
        File.Exists(Path.Combine(dir, "uniqlock", "uniqlock.json")) ||
        Directory.Exists(Path.Combine(dir, "calendar")) || Directory.Exists(Path.Combine(dir, "wakeup"));

    public static IEnumerable<string> Candidates(string localAppData, string exeDir)
    {
        yield return Path.Combine(localAppData, FolderName, "media");
        yield return Path.Combine(exeDir, "media");
    }

    public static string? Find(string localAppData, string exeDir) => Candidates(localAppData, exeDir).FirstOrDefault(HasMedia);
}

public enum SaverMode { Settings, Show, Preview, SelfTest }

/// <summary>The screen saver command line: /s (show), /p &lt;hwnd&gt; (preview), /c[:hwnd] (settings).</summary>
public sealed record SaverArgs(SaverMode Mode, IntPtr Hwnd, string[] Rest)
{
    public static SaverArgs Parse(string[] args)
    {
        if (args.Length == 0) return new(SaverMode.Settings, IntPtr.Zero, Array.Empty<string>());
        var a = args[0].Trim();
        string flag = a.Length >= 2 && (a[0] == '/' || a[0] == '-') ? a.Substring(1) : a;
        string? arg = null;
        int colon = flag.IndexOf(':');
        if (colon >= 0) { arg = flag[(colon + 1)..]; flag = flag[..colon]; }
        else if (flag.Length > 1 && char.IsDigit(flag[1])) { arg = flag[1..]; flag = flag[..1]; }
        var rest = args.Skip(1).ToArray();
        if (arg == null && rest.Length > 0 && long.TryParse(rest[0], out _)) { arg = rest[0]; rest = rest.Skip(1).ToArray(); }
        IntPtr hwnd = arg != null && long.TryParse(arg, out var v) ? new IntPtr(v) : IntPtr.Zero;
        return flag.ToLowerInvariant() switch
        {
            "s" => new(SaverMode.Show, IntPtr.Zero, rest),
            "p" or "l" => new(SaverMode.Preview, hwnd, rest),
            "c" => new(SaverMode.Settings, hwnd, rest),
            "selftest" => new(SaverMode.SelfTest, IntPtr.Zero, args.Skip(1).ToArray()),
            _ => new(SaverMode.Settings, IntPtr.Zero, rest),
        };
    }
}
