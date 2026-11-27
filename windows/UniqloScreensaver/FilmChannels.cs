// UNIQLO CALENDAR and UNIQLO WAKE UP (a port of the calendar / wake-up parts of src/UniqloStage.swift).
using System;
using System.Collections.Generic;
using System.Globalization;
using System.IO;
using System.Linq;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using System.Windows.Media.Animation;
using System.Windows.Media.Effects;
using System.Windows.Threading;
using Uniqlock.Core;

namespace UniqloScreensaver;

static class Text
{
    public static FormattedText Ft(Visual v, string s, double size, Brush b, Typeface? tf = null) =>
        new(s, CultureInfo.InvariantCulture, FlowDirection.LeftToRight, tf ?? Fonts.Bold, Math.Max(1, size), b, VisualTreeHelper.GetDpi(v).PixelsPerDip);

    public static readonly Effect Shadow = new DropShadowEffect { ShadowDepth = 0, BlurRadius = 3, Opacity = 0.5, Color = Colors.Black };
    public static readonly CultureInfo En = CultureInfo.GetCultureInfo("en-US");
}

/// <summary>A full-bleed film with a black fade between films.</summary>
sealed class FilmPlayer : Grid
{
    public readonly MediaElement Media = new()
    {
        LoadedBehavior = MediaState.Manual, UnloadedBehavior = MediaState.Manual, IsMuted = true, Stretch = Stretch.UniformToFill,
    };
    readonly Border fade = new() { Background = Brushes.Black, Opacity = 1 };
    int token;
    public event Action? Ended;

    public FilmPlayer()
    {
        Background = Brushes.Black; ClipToBounds = true;
        Children.Add(Media); Children.Add(fade);
        Media.MediaEnded += (_, _) => Ended?.Invoke();
        Media.MediaFailed += (_, e) => Log.Write("film failed: " + e.ErrorException?.Message);
        Media.MediaOpened += (_, _) => Log.Write($"film opened {Media.NaturalVideoWidth}x{Media.NaturalVideoHeight}");
    }

    /// <summary>Fades to black (0.35 s), swaps the film, fades in (0.6 s).</summary>
    public void Show(string path)
    {
        int t = ++token;
        var down = new DoubleAnimation(1, TimeSpan.FromSeconds(0.35));
        down.Completed += (_, _) =>
        {
            if (t != token) return;
            Media.Source = new Uri(path);
            Media.Play();
            fade.BeginAnimation(OpacityProperty, new DoubleAnimation(0, TimeSpan.FromSeconds(0.6)));
        };
        fade.BeginAnimation(OpacityProperty, down);
    }

    public void Replay() { Media.Position = TimeSpan.Zero; Media.Play(); }
    public void Stop() { token++; Media.Stop(); Media.Close(); Media.Source = null; }
}

sealed class CalendarView : Grid
{
    readonly string media;
    readonly FilmPlayer film = new();
    readonly CaptionLayer captions = new();
    readonly CalendarPanel panel = new();
    readonly AudioTrack music = new();
    readonly DispatcherTimer clock = new() { Interval = TimeSpan.FromSeconds(1) };
    readonly Random rng = new();
    Queue<CalendarMovie> queue = new();
    Queue<int> musicQueue = new();
    int loopsLeft;

    public CalendarView(string media, bool sound)
    {
        this.media = media;
        music.Enabled = sound;
        panel.Sound = sound;
        ColumnDefinitions.Add(new ColumnDefinition());
        ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(0) });
        var left = new Grid();
        left.Children.Add(film); left.Children.Add(captions);
        Children.Add(left);
        SetColumn(panel, 1); Children.Add(panel);
        SizeChanged += (_, _) => ColumnDefinitions[1].Width = new GridLength(Math.Max(150, Math.Min(ActualWidth * 0.24, ActualHeight * 0.32)));
        film.Ended += () =>
        {
            if (--loopsLeft > 0) film.Replay(); else NextMovie();
        };
        music.Ended += NextMusic;
        clock.Tick += (_, _) => { captions.InvalidateVisual(); panel.InvalidateVisual(); };
    }

    public void Start()
    {
        clock.Start();
        NextMovie();
        musicQueue = new();
        NextMusic();
    }

    public void Stop() { clock.Stop(); film.Stop(); music.Stop(); }

    void NextMovie()
    {
        if (queue.Count == 0) queue = new(Lineup.InstalledCalendar(media).OrderBy(_ => rng.Next()));
        if (queue.Count == 0) return;
        var m = queue.Dequeue();
        loopsLeft = Lineup.LoopsFor(m);
        captions.Caption = m.Location;
        film.Show(Lineup.CalendarPath(media, m));
        captions.InvalidateVisual();
    }

    void NextMusic()
    {
        if (musicQueue.Count == 0)
            musicQueue = new(Enumerable.Range(0, Lineup.Music.Length).Where(i => File.Exists(Lineup.MusicPath(media, Lineup.Music[i].File))).OrderBy(_ => rng.Next()));
        if (musicQueue.Count == 0) { captions.NowPlaying = ""; return; }
        var i = musicQueue.Dequeue();
        captions.NowPlaying = music.Enabled ? Lineup.Music[i].Title : "";
        music.Play(Lineup.MusicPath(media, Lineup.Music[i].File));
        captions.InvalidateVisual();
    }

    /// <summary>Location bottom left, MUSIC INFO bottom right.</summary>
    sealed class CaptionLayer : FrameworkElement
    {
        public string Caption = "", NowPlaying = "";
        public CaptionLayer() { IsHitTestVisible = false; Effect = Text.Shadow; }
        protected override void OnRender(DrawingContext dc)
        {
            double w = ActualWidth, h = ActualHeight, s = Math.Max(7, h * 0.0125) * 1.3;
            var cap = Text.Ft(this, Caption, s, Brushes.White);
            dc.DrawText(cap, new Point(s * 1.6, h - s * 1.6 - cap.Height));
            var mi = Text.Ft(this, "MUSIC INFO  " + NowPlaying, s, Brushes.White);
            dc.DrawText(mi, new Point(w - s * 1.6 - mi.Width, h - s * 1.6 - mi.Height));
        }
    }
}

/// <summary>The calendar side panel: month colour, date, place, live clock and the original's menu labels.</summary>
sealed class CalendarPanel : FrameworkElement
{
    public bool Sound = true;
    // April's orange is from the original; the rest are picked to match
    static readonly double[][] MonthColors =
    {
        new[]{0.47, 0.62, 0.78}, new[]{0.80, 0.55, 0.62}, new[]{0.56, 0.72, 0.45}, new[]{0.91, 0.64, 0.36},
        new[]{0.42, 0.70, 0.55}, new[]{0.40, 0.62, 0.75}, new[]{0.25, 0.60, 0.80}, new[]{0.95, 0.60, 0.20},
        new[]{0.75, 0.55, 0.35}, new[]{0.80, 0.42, 0.28}, new[]{0.58, 0.45, 0.38}, new[]{0.75, 0.25, 0.25},
    };

    static string Place
    {
        get
        {
            var id = TimeZoneInfo.Local.Id;   // Windows ids ("W. Europe Standard Time"); prefer the IANA city when known
            if (TimeZoneInfo.TryConvertWindowsIdToIanaId(id, out var iana)) id = iana;
            return (id.Split('/').LastOrDefault() ?? id).Replace('_', ' ').ToUpperInvariant();
        }
    }

    public CalendarPanel() { IsHitTestVisible = false; }

    protected override void OnRender(DrawingContext dc)
    {
        double w = ActualWidth, h = ActualHeight;
        if (w <= 0 || h <= 0) return;
        var now = DateTime.Now;
        var mc = MonthColors[now.Month - 1];
        dc.DrawRectangle(new SolidColorBrush(Color.FromRgb((byte)(mc[0] * 255), (byte)(mc[1] * 255), (byte)(mc[2] * 255))), null, new Rect(0, 0, w, h));
        var line = new SolidColorBrush(Color.FromArgb(191, 255, 255, 255));
        double topH = h * 0.29, weatherH = h * 0.205, bottomH = Math.Max(18, h * 0.047);
        double rowH = (h - topH - weatherH - bottomH) / 3;
        double k = Math.Min(w / 246, h / 808);
        void Centered(string s, double size, double y, Typeface? tf = null)
        {
            var ft = Text.Ft(this, s, size, Brushes.White, tf);
            dc.DrawText(ft, new Point((w - ft.Width) / 2, y));
        }
        Centered(now.ToString("MMMM", Text.En).ToUpperInvariant(), 22 * k, topH * 0.08);
        Centered(now.Day.ToString(), 96 * k, topH * 0.17);
        Centered(now.ToString("dddd", Text.En).ToUpperInvariant(), 24 * k, topH * 0.64);
        Centered(Place, 9 * k, topH * 0.86);
        dc.DrawRectangle(line, null, new Rect(0, 0, 1, h));
        dc.DrawRectangle(line, null, new Rect(0, topH, w, 1));
        Centered(now.ToString("HH:mm"), 40 * k, topH + weatherH * 0.3);
        double y0 = topH + weatherH;
        dc.DrawRectangle(line, null, new Rect(0, y0, w, 1));
        var labels = new[] { "LINEUP", "SHUFFLE PLAY", "LOCATIONS", "ALL SEASONS", "WAKE UP", Sound ? "SOUND ON" : "SOUND OFF" };
        double fs = 11.5 * k;
        for (int i = 0; i < labels.Length; i++)
        {
            int col = i % 2, row = i / 2;
            var r = new Rect(col * w / 2, y0 + row * rowH, w / 2, rowH);
            var parts = labels[i].Length > 10 ? labels[i].Split(' ', 2) : new[] { labels[i] };
            for (int j = 0; j < parts.Length; j++)
                dc.DrawText(Text.Ft(this, parts[j], fs, Brushes.White), new Point(r.X + 12 * k, r.Y + 14 * k + j * fs * 1.25));
            if (row > 0 && col == 0) dc.DrawRectangle(line, null, new Rect(0, r.Y, w, 1));
        }
        dc.DrawRectangle(line, null, new Rect(w / 2, y0, 1, rowH * 3));
        dc.DrawRectangle(line, null, new Rect(0, h - bottomH, w, 1));
        dc.DrawText(Text.Ft(this, "UNIQLO.COM", 9 * k, Brushes.White), new Point(12 * k, h - bottomH + (bottomH - 11 * k) / 2));
    }
}

sealed class WakeupView : Grid
{
    readonly string media;
    readonly FilmPlayer film = new();
    readonly Overlay overlay = new();
    readonly AudioTrack jingle = new();
    readonly DispatcherTimer clock = new() { Interval = TimeSpan.FromSeconds(1) };
    public event Action? Finished;

    public WakeupView(string media, bool sound)
    {
        this.media = media;
        jingle.Enabled = sound;
        Children.Add(film); Children.Add(overlay);
        film.Ended += () => Finished?.Invoke();
        clock.Tick += (_, _) => overlay.InvalidateVisual();
    }

    public void Start()
    {
        var all = Lineup.InstalledWakeup(media);
        if (all.Length == 0) return;
        var w = all[new Random().Next(all.Length)];
        overlay.Caption = $"TODAY'S WEATHER: {w.Label}";
        film.Show(Lineup.WakeupPath(media, w));
        jingle.Play(Lineup.WeatherPath(media, w));
        clock.Start();
    }

    public void Stop() { clock.Stop(); film.Stop(); jingle.Stop(); }

    sealed class Overlay : FrameworkElement
    {
        public string Caption = "";
        public Overlay() { IsHitTestVisible = false; Effect = Text.Shadow; }
        protected override void OnRender(DrawingContext dc)
        {
            double w = ActualWidth, h = ActualHeight, m = h * 0.045;
            var now = DateTime.Now;
            var title = Text.Ft(this, "UNIQLO WAKE UP", h * 0.022, Brushes.White);
            dc.DrawText(title, new Point(w - m - title.Width, m + h * 0.03 - title.Height * 0.2));
            var date = Text.Ft(this, now.ToString("dddd, MMMM d, yyyy", Text.En).ToUpperInvariant(), h * 0.026, Brushes.White);
            dc.DrawText(date, new Point(m, h - m - date.Height));
            var time = Text.Ft(this, now.ToString("HH:mm"), h * 0.16, Brushes.White, Fonts.Black);
            dc.DrawText(time, new Point(m, h - m - date.Height - time.Height * 0.92));
            var cap = Text.Ft(this, Caption, h * 0.018, Brushes.White);
            dc.DrawText(cap, new Point(w - m - cap.Width, h - m - cap.Height));
        }
    }
}
