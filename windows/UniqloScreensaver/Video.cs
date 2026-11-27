using System;
using System.IO;
using System.Reflection;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using System.Windows.Media.Effects;
using System.Windows.Media.Media3D;

namespace UniqloScreensaver;

static class Log
{
    /// <summary>Set by the self-test; otherwise logging is off.</summary>
    public static Action<string>? Sink;
    public static void Write(string s) => Sink?.Invoke($"{DateTime.Now:HH:mm:ss.fff} {s}");
}

/// <summary>Paints the season 3 germs in the hour colour (GermEffect.fx).</summary>
sealed class GermEffect : ShaderEffect
{
    static PixelShader? shader;
    static bool tried;

    /// <summary>The compiled shader, or null when the build has none (the germs then stay black).</summary>
    public static PixelShader? Shader
    {
        get
        {
            if (tried) return shader;
            tried = true;
            try
            {
                var s = Assembly.GetExecutingAssembly().GetManifestResourceStream("GermEffect.ps");
                if (s != null) { shader = new PixelShader(); shader.SetStreamSource(s); }
            }
            catch (Exception e) { Log.Write("germ shader: " + e.Message); shader = null; }
            Log.Write("germ shader " + (shader != null ? "loaded" : "missing"));
            return shader;
        }
    }

    public static readonly DependencyProperty InputProperty = RegisterPixelShaderSamplerProperty("Input", typeof(GermEffect), 0);
    public static readonly DependencyProperty HourColorProperty = DependencyProperty.Register("HourColor", typeof(Point4D), typeof(GermEffect),
        new UIPropertyMetadata(new Point4D(1, 1, 1, 1), PixelShaderConstantCallback(0)));

    public GermEffect(PixelShader ps)
    {
        PixelShader = ps;
        UpdateShaderValue(InputProperty);
        UpdateShaderValue(HourColorProperty);
    }

    public Brush Input { get => (Brush)GetValue(InputProperty); set => SetValue(InputProperty, value); }
    public Color HourColor { set => SetValue(HourColorProperty, new Point4D(value.R / 255.0, value.G / 255.0, value.B / 255.0, 1)); }
}

/// <summary>A black box holding one UNIQLOCK video (960x540, or 960x1080 picture+matte for germ clips),
/// scaled to fill the box like CSS object-fit: cover.</summary>
sealed class VideoBox : Grid
{
    public readonly MediaElement Media = new()
    {
        LoadedBehavior = MediaState.Manual, UnloadedBehavior = MediaState.Manual, ScrubbingEnabled = true,
        IsMuted = true, Stretch = Stretch.Fill, Width = 960, Height = 540, VerticalAlignment = VerticalAlignment.Top,
    };
    readonly Grid frame = new() { Width = 960, Height = 540, ClipToBounds = true };
    GermEffect? germ;
    public string? Source { get; private set; }

    public VideoBox()
    {
        Background = Brushes.Black;
        ClipToBounds = true;
        frame.Children.Add(Media);
        Children.Add(new Viewbox { Stretch = Stretch.UniformToFill, Child = frame, HorizontalAlignment = HorizontalAlignment.Center, VerticalAlignment = VerticalAlignment.Center });
        Media.MediaFailed += (_, e) => Log.Write($"video failed {Path.GetFileName(Source)}: {e.ErrorException?.Message}");
        Media.MediaOpened += (_, _) => Log.Write($"video opened {Path.GetFileName(Source)} {Media.NaturalVideoWidth}x{Media.NaturalVideoHeight}");
    }

    public Color HourColor { set { if (germ != null) germ.HourColor = value; hourColor = value; } }
    Color hourColor = Colors.White;

    /// <summary>Loads a clip, paused on its first frame.</summary>
    public void Load(string path, bool isGerm)
    {
        Source = path;
        Media.Height = isGerm ? 1080 : 540;
        if (isGerm && GermEffect.Shader is PixelShader ps)
        {
            germ ??= new GermEffect(ps);
            germ.HourColor = hourColor;
            Media.Effect = germ;
        }
        else Media.Effect = null;
        Media.Source = File.Exists(path) ? new Uri(path) : null;
        if (Media.Source == null) { Log.Write("missing video " + path); return; }
        Media.Pause();
        Media.Position = TimeSpan.Zero;
    }

    public void Play() { if (Media.Source != null) Media.Play(); }
    public void Restart() { if (Media.Source != null) { Media.Position = TimeSpan.Zero; Media.Play(); } }
    public void Pause() { if (Media.Source != null) Media.Pause(); }
    public void Close() { Media.Stop(); Media.Close(); Media.Source = null; Source = null; }
}

/// <summary>Music and chimes (MP3) through WPF's MediaPlayer. It plays on the default audio endpoint in shared mode
/// (never exclusive), so the system volume, mute and the per-app volume mixer all apply; 0.8 keeps it below them.</summary>
sealed class AudioTrack
{
    readonly MediaPlayer player = new() { Volume = 0.8 };
    int token;
    public bool Enabled { get; set; } = true;
    public event Action? Ended;

    public AudioTrack()
    {
        player.MediaEnded += (_, _) => Ended?.Invoke();
        player.MediaFailed += (_, e) => Log.Write("audio failed: " + e.ErrorException?.Message);
    }

    /// <summary>Plays <paramref name="path"/> from <paramref name="offset"/> seconds (kept in step with the clock while it opens).</summary>
    public void Play(string path, double offset = 0)
    {
        Stop();
        if (!Enabled || !File.Exists(path)) return;
        int t = ++token;
        var asked = DateTime.UtcNow;
        void Opened(object? s, EventArgs e)
        {
            player.MediaOpened -= Opened;
            if (t != token) return;
            var at = offset > 0 ? offset + (DateTime.UtcNow - asked).TotalSeconds : 0;
            if (player.NaturalDuration.HasTimeSpan) at = Math.Min(at, Math.Max(0, player.NaturalDuration.TimeSpan.TotalSeconds - 0.5));
            if (at > 0) player.Position = TimeSpan.FromSeconds(at);
            player.Play();
        }
        player.MediaOpened += Opened;
        player.Open(new Uri(path));
    }

    public void Stop() { token++; player.Stop(); player.Close(); }
}
