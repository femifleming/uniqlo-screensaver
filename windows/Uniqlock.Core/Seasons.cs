// Per-season rules of the original Flash UNIQLOCK, as reconstructed by Uniqlock Rewind
// (github.com/MegaJerk/Uniqlock). A port of the tables in src/Uniqlock.swift.
namespace Uniqlock.Core;

public enum TimeOfDay { Day, Night, Midnight }

public readonly record struct Rgb(byte R, byte G, byte B)
{
    public static readonly Rgb White = new(255, 255, 255);
    public override string ToString() => $"#{R:X2}{G:X2}{B:X2}";
}

public sealed class SeasonRules
{
    public HashSet<int> Night { get; init; } = new();
    public HashSet<int> Midnight { get; init; } = new();
    public HashSet<int> Locked { get; init; } = new();
    public HashSet<int> Glow { get; init; } = new();
    /// <summary>Second the hour film starts (0 = on the hour; 55 = at hh:59:55 of the hour before).</summary>
    public int HourStart { get; init; }
    /// <summary>Second of the new hour at which the hour film ends.</summary>
    public int HourEnd { get; init; } = 30;
    public required Dictionary<TimeOfDay, string[]> Music { get; init; }
    public Dictionary<TimeOfDay, string> HourMusic { get; init; } = new();
    public required Rgb[] Colors { get; init; }

    public TimeOfDay TimeOfDay(int hour) =>
        Midnight.Contains(hour) ? Core.TimeOfDay.Midnight : Night.Contains(hour) ? Core.TimeOfDay.Night : Core.TimeOfDay.Day;

    public Rgb ColorFor(int hour) => Colors[hour % Colors.Length];
}

public static class Seasons
{
    /// <summary>Hours from start up to (not including) end, wrapping past midnight.</summary>
    public static HashSet<int> Hours(int start, int end) =>
        start < end ? Enumerable.Range(start, end - start).ToHashSet()
                    : Enumerable.Range(0, 24).Where(h => h >= start || h < end).ToHashSet();

    static readonly string[] MinuteTracks = Enumerable.Range(0, 14).Select(i => $"sound{i}").ToArray();
    const string NightS2 = "soundMidNight";
    static readonly string[] NightS4 = { "soundNight2", "soundNight3", "soundNight4" };
    const string NightS5 = "soundNight5";

    static Rgb[] C(int[][] a) => a.Select(c => new Rgb((byte)c[0], (byte)c[1], (byte)c[2])).ToArray();

    static readonly Rgb[] Colors12 = C(new[] {
        new[]{125,0,34}, new[]{23,23,156}, new[]{190,27,190}, new[]{19,206,164}, new[]{129,81,28}, new[]{42,126,0}, new[]{82,207,226}, new[]{255,153,0},
        new[]{107,0,189}, new[]{255,90,0}, new[]{146,6,131}, new[]{153,216,19}, new[]{228,0,127}, new[]{255,187,0}, new[]{0,115,109}, new[]{0,160,233},
        new[]{241,145,73}, new[]{138,128,0}, new[]{238,120,212}, new[]{127,229,107}, new[]{96,35,61}, new[]{29,69,162}, new[]{106,57,5}, new[]{231,63,178} });
    static readonly Rgb[] Colors3 = C(new[] {
        new[]{0,56,127}, new[]{66,33,6}, new[]{62,0,127}, new[]{127,87,0}, new[]{0,223,34}, new[]{191,54,0}, new[]{148,213,241}, new[]{135,191,0},
        new[]{240,127,255}, new[]{67,127,0}, new[]{229,97,7}, new[]{251,176,59}, new[]{168,0,104}, new[]{0,157,136}, new[]{255,220,0}, new[]{223,0,136},
        new[]{38,63,0}, new[]{255,182,220}, new[]{105,0,65}, new[]{0,149,255}, new[]{214,196,22}, new[]{0,211,223}, new[]{207,235,0}, new[]{119,32,199} });
    static readonly Rgb[] Colors456 = C(new[] {
        new[]{0,56,104}, new[]{26,42,51}, new[]{168,0,104}, new[]{237,50,88}, new[]{93,8,117}, new[]{35,98,146}, new[]{148,213,241}, new[]{111,235,197},
        new[]{135,191,0}, new[]{67,127,0}, new[]{241,90,36}, new[]{234,60,239}, new[]{0,223,34}, new[]{0,157,136}, new[]{255,220,0}, new[]{223,0,136},
        new[]{0,211,223}, new[]{255,182,220}, new[]{207,235,0}, new[]{0,149,255}, new[]{214,196,22}, new[]{105,0,65}, new[]{38,63,0}, new[]{83,38,68} });

    static readonly Dictionary<int, SeasonRules> All = Build();

    static Dictionary<int, SeasonRules> Build()
    {
        var c2 = (Rgb[])Colors12.Clone();
        (c2[2], c2[20]) = (c2[20], c2[2]);   // season 2 swaps the 2:00 and 20:00 colours
        string[] M(int n) => MinuteTracks.Take(n).ToArray();
        return new()
        {
            [1] = new SeasonRules { Music = new() { [TimeOfDay.Day] = M(3) }, Colors = Colors12 },
            [2] = new SeasonRules
            {
                Night = Hours(0, 3), Locked = Hours(0, 3), Glow = Hours(0, 3),
                Music = new() { [TimeOfDay.Day] = M(5), [TimeOfDay.Night] = new[] { NightS2 } },
                HourMusic = new() { [TimeOfDay.Day] = "soundHourDay3" }, Colors = c2,
            },
            [3] = new SeasonRules
            {
                Night = Hours(0, 1), Locked = Hours(0, 1), Glow = Hours(0, 3), HourStart = 55, HourEnd = 10,
                Music = new() { [TimeOfDay.Day] = M(8), [TimeOfDay.Night] = new[] { NightS2 } }, Colors = Colors3,
            },
            [4] = new SeasonRules
            {
                Night = Hours(0, 6), Locked = Hours(0, 6), Glow = Hours(0, 6),
                Music = new() { [TimeOfDay.Day] = M(8), [TimeOfDay.Night] = new[] { NightS2 }.Concat(NightS4).ToArray() },
                HourMusic = new() { [TimeOfDay.Day] = "soundHourDay3", [TimeOfDay.Night] = "soundHourNight" }, Colors = Colors456,
            },
            [5] = new SeasonRules
            {
                Night = Hours(21, 6), Midnight = Hours(0, 3), Locked = Hours(21, 6), Glow = Hours(21, 6),
                Music = new() { [TimeOfDay.Day] = M(11), [TimeOfDay.Night] = NightS4.Append(NightS5).ToArray(), [TimeOfDay.Midnight] = new[] { NightS2 } },
                HourMusic = new() { [TimeOfDay.Day] = "soundHourDay", [TimeOfDay.Night] = "soundHourDay", [TimeOfDay.Midnight] = "soundHourMidNight" },
                Colors = Colors456,
            },
            [6] = new SeasonRules
            {
                Music = new() { [TimeOfDay.Day] = MinuteTracks }, HourMusic = new() { [TimeOfDay.Day] = "soundHourDay2" }, Colors = Colors456,
            },
        };
    }

    public static SeasonRules Get(int season) => All.TryGetValue(season, out var r) ? r : All[1];
}
