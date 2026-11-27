// media/uniqlock/uniqlock.json (written by tools/convert_ia.py + tools/fill_from_rewind.py)
using System.Text.Json;
using System.Text.Json.Serialization;

namespace Uniqlock.Core;

public sealed class SeasonClips
{
    [JsonPropertyName("day")] public List<string> Day { get; set; } = new();
    [JsonPropertyName("night")] public List<string> Night { get; set; } = new();
    [JsonPropertyName("midnight")] public List<string>? Midnight { get; set; }
    [JsonPropertyName("hour")] public Dictionary<string, string> Hour { get; set; } = new();
    [JsonPropertyName("germ")] public List<string>? Germ { get; set; }
}

public sealed class Manifest
{
    [JsonPropertyName("seasons")] public Dictionary<string, SeasonClips> Seasons { get; set; } = new();
    [JsonPropertyName("sounds")] public Dictionary<string, List<string>> Sounds { get; set; } = new();

    public SeasonClips? Season(int s) => Seasons.TryGetValue(s.ToString(), out var c) ? c : null;

    public static Manifest Parse(string json) =>
        JsonSerializer.Deserialize<Manifest>(json) ?? throw new InvalidDataException("empty manifest");

    /// <summary>Loads media/uniqlock/uniqlock.json, or null when it is missing or broken.</summary>
    public static Manifest? Load(string mediaDir)
    {
        try
        {
            var p = Path.Combine(mediaDir, "uniqlock", "uniqlock.json");
            return File.Exists(p) ? Parse(File.ReadAllText(p)) : null;
        }
        catch (Exception) { return null; }
    }
}
