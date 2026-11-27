// UNIQLOCK on WPF: the drawing, video and sound half of src/Uniqlock.swift (the schedule is UniqlockEngine).
using System;
using System.Collections.Generic;
using System.Globalization;
using System.IO;
using System.Linq;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using System.Windows.Media.Animation;
using System.Windows.Threading;
using Uniqlock.Core;

namespace UniqloScreensaver;

static class Fonts
{
    static Typeface? clock;
    static string? loadedFrom;

    /// <summary>UniqloBold from media/fonts if installed, else a heavy system face.</summary>
    public static Typeface Clock(string media)
    {
        if (clock != null && loadedFrom == media) return clock;
        loadedFrom = media;
        var dir = Path.Combine(media, "fonts");
        if (File.Exists(Path.Combine(dir, "UniqloBold.ttf")))
        {
            var ff = new FontFamily(new Uri(dir + Path.DirectorySeparatorChar), "./#UniqloBold");
            var tf = new Typeface(ff, FontStyles.Normal, FontWeights.Normal, FontStretches.Normal);
            if (tf.TryGetGlyphTypeface(out _)) { Log.Write("font UniqloBold"); return clock = tf; }
        }
        Log.Write("font fallback Arial Black");
        return clock = new Typeface(new FontFamily("Arial Black"), FontStyles.Normal, FontWeights.Black, FontStretches.Normal);
    }

    public static readonly Typeface Bold = new(new FontFamily("Arial"), FontStyles.Normal, FontWeights.Bold, FontStretches.Normal);
    public static readonly Typeface Black = new(new FontFamily("Arial Black"), FontStyles.Normal, FontWeights.Black, FontStretches.Normal);
}

/// <summary>The six clock digits "HH MM SS" in the UNIQLO face. Glow (animatable) lights up the changed digits.</summary>
sealed class ClockFace : FrameworkElement
{
    public string Text = "000000";
    public int[] Changed = Array.Empty<int>();
    public Color Fg = Colors.White, Bg = Colors.White;
    public bool Mini;      // season 4's small clock under the hour films (no background, no gaps)
    public bool Reflect;   // ... with its reflection on the floor at night
    public Typeface Face = Fonts.Black;

    public static readonly DependencyProperty GlowProperty = DependencyProperty.Register("Glow", typeof(double), typeof(ClockFace),
        new FrameworkPropertyMetadata(0.0, FrameworkPropertyMetadataOptions.AffectsRender));
    public double Glow { get => (double)GetValue(GlowProperty); set => SetValue(GlowProperty, value); }

    public ClockFace() { IsHitTestVisible = false; }

    public void Refresh() => InvalidateVisual();

    protected override void OnRender(DrawingContext dc)
    {
        double W = ActualWidth, H = ActualHeight;
        if (W <= 0 || H <= 0) return;
        if (!Mini) dc.DrawRectangle(new SolidColorBrush(Bg), null, new Rect(0, 0, W, H));
        double fs, baseline;   // baseline measured from the top
        double dpi = VisualTreeHelper.GetDpi(this).PixelsPerDip;
        double capH = Face.TryGetGlyphTypeface(out var gt) ? gt.CapsHeight : 0.72;
        if (Mini)
        {
            double vh = 720 * Math.Max(W / 1280, H / 720);    // the hour film fills the view
            fs = vh * 0.08;
            baseline = H - ((H - vh) / 2 + vh * 0.052);
        }
        else
        {
            fs = Math.Min(H, W * 9 / 16) * 0.14;             // digits 6.3em on a 720px-high stage
            baseline = (H + capH * fs) / 2;
        }
        FormattedText Ft(string s, Brush b) => new(s, CultureInfo.InvariantCulture, FlowDirection.LeftToRight, Face, fs, b, dpi);
        var fgBrush = new SolidColorBrush(Fg);
        var lines = Text.Select(c => Ft(c.ToString(), fgBrush)).ToArray();
        var widths = lines.Select(l => l.WidthIncludingTrailingWhitespace).ToArray();
        double space = Ft(" ", fgBrush).WidthIncludingTrailingWhitespace;
        double gap = Mini ? 0 : Math.Max(fs * 0.05, space - fs * 0.2);   // word-spacing: -.2em
        var xs = new double[lines.Length];
        double x = (W - widths.Sum() - 2 * gap) / 2;
        for (int i = 0; i < lines.Length; i++) { xs[i] = x; x += widths[i] + (i == 1 || i == 3 ? gap : 0); }
        double k = fs / 100.8;

        void Digits(double alpha)
        {
            for (int i = 0; i < lines.Length; i++)
            {
                var origin = new Point(xs[i], baseline - lines[i].Baseline);
                if (Glow > 0.01 && Changed.Contains(i))
                {   // text-shadow: 0 0 20px, 0 0 50px in the digit colour (soft strokes around the glyph)
                    var g = lines[i].BuildGeometry(origin);
                    foreach (var r in new[] { 50.0, 36, 24, 14, 7 })
                    {
                        var c = Fg; c.A = (byte)Math.Clamp(255 * Glow * alpha * 0.11, 0, 255);
                        dc.DrawGeometry(null, new Pen(new SolidColorBrush(c), 2 * r * k) { LineJoin = PenLineJoin.Round }, g);
                    }
                }
                dc.DrawText(lines[i], origin);
            }
        }
        Digits(1);
        if (Reflect)
        {
            double axis = baseline + fs * 0.05;
            dc.PushTransform(new MatrixTransform(1, 0, 0, -1, 0, 2 * axis));
            dc.PushOpacity(0.32);
            Digits(0.32);
            dc.Pop(); dc.Pop();
        }
    }
}

sealed class UniqlockView : Grid, IUniqlockView
{
    readonly string media;
    readonly ClockFace face1 = new(), face2 = new(), mini = new() { Mini = true, Fg = Colors.White };
    readonly VideoBox dance = new(), hour = new();
    readonly Dictionary<Layer, (UIElement el, RectangleGeometry clip)> layers = new();
    readonly Dictionary<Layer, bool> shown = new() { [Layer.Face2] = true, [Layer.Dance] = false, [Layer.Hour] = false };
    readonly Dictionary<Layer, int> moves = new() { [Layer.Face2] = 0, [Layer.Dance] = 0, [Layer.Hour] = 0 };
    readonly AudioTrack music = new(), chime = new();
    readonly DispatcherTimer timer = new(DispatcherPriority.Render);
    readonly UniqlockEngine engine;
    readonly IClock clock;
    int gen;

    public UniqlockView(string media, IClock clock, bool sound)
    {
        this.media = media;
        this.clock = clock;
        music.Enabled = chime.Enabled = sound;
        engine = new UniqlockEngine(this, clock, media);
        Background = Brushes.White;
        ClipToBounds = true;
        var tf = Fonts.Clock(media);
        face1.Face = face2.Face = mini.Face = tf;
        mini.Visibility = Visibility.Hidden;
        foreach (var e in new UIElement[] { face1, face2, dance, hour, mini }) Children.Add(e);
        layers[Layer.Face2] = (face2, new RectangleGeometry());
        layers[Layer.Dance] = (dance, new RectangleGeometry());
        layers[Layer.Hour] = (hour, new RectangleGeometry());
        foreach (var (el, clip) in layers.Values) el.Clip = clip;
        SizeChanged += (_, _) => { foreach (var l in layers.Keys) PlaceNow(l, shown[l]); };
        timer.Tick += (_, _) => { engine.Tick(); Arm(); };
    }

    public int Season => engine.Season;

    public void Start(int season, Manifest? manifest)
    {
        Stop();
        gen++;
        engine.Start(season, manifest);
        Arm();
    }

    /// <summary>Ticks just after every whole second.</summary>
    void Arm()
    {
        var ms = 1000 - clock.Now.Millisecond + 10;   // the clock's own seconds (the self-test shifts it)
        timer.Interval = TimeSpan.FromMilliseconds(ms);
        timer.Start();
    }

    public void Stop()
    {
        gen++;
        engine.Stop();
        timer.Stop();
        dance.Close(); hour.Close();
        music.Stop(); chime.Stop();
    }

    // MARK: geometry

    Rect Full => new(0, 0, ActualWidth, ActualHeight);
    Rect EdgeRect(Edge e)
    {
        double W = ActualWidth, H = ActualHeight;
        return e switch
        {
            Edge.Top => new Rect(0, 0, W, 0),
            Edge.Bottom => new Rect(0, H, W, 0),
            Edge.Left => new Rect(0, 0, 0, H),
            _ => new Rect(W, 0, 0, H),
        };
    }

    void PlaceNow(Layer l, bool on)
    {
        var (el, clip) = layers[l];
        clip.BeginAnimation(RectangleGeometry.RectProperty, null);
        clip.Rect = on ? Full : Rect.Empty;
        if (on) CancelFade(l);
    }

    void CancelFade(Layer l)
    {
        if (l == Layer.Face2) return;
        var box = (VideoBox)layers[l].el;
        box.BeginAnimation(OpacityProperty, null);
        box.Opacity = 1;
        box.Media.Visibility = Visibility.Visible;
    }

    // MARK: IUniqlockView

    public void SetDigits(string digits, IReadOnlyCollection<int> changed, bool glow)
    {
        foreach (var f in new[] { face1, face2 })
        {
            f.Text = digits;
            f.Changed = changed.ToArray();
            f.BeginAnimation(ClockFace.GlowProperty, null);
            f.Glow = 0;
            if (glow) f.BeginAnimation(ClockFace.GlowProperty, new DoubleAnimation(1, 0, TimeSpan.FromSeconds(0.9)));
            f.Refresh();
        }
    }

    static Color C(Rgb c) => Color.FromRgb(c.R, c.G, c.B);

    public void SetColors(Rgb primary, Rgb secondary)
    {
        face1.Fg = C(primary); face1.Bg = C(secondary);
        face2.Fg = C(secondary); face2.Bg = C(primary);
        Background = new SolidColorBrush(C(secondary));
        face1.Refresh(); face2.Refresh();
    }

    public void SetHourColor(Rgb h) { dance.HourColor = C(h); }

    public void Place(Layer l, bool on)
    {
        moves[l]++;
        shown[l] = on;
        PlaceNow(l, on);
    }

    /// <summary>300 ms, cubic-bezier(.1, 1, .2, 1): the original's quick-out wipe.</summary>
    public void Wipe(Layer l, Edge? from, Edge? to)
    {
        moves[l]++;
        var (_, clip) = layers[l];
        var a = from is Edge f ? EdgeRect(f) : Full;
        var b = to is Edge t ? EdgeRect(t) : Full;
        shown[l] = to == null;
        if (to == null) CancelFade(l);
        clip.BeginAnimation(RectangleGeometry.RectProperty, null);
        clip.Rect = b;
        var anim = new RectAnimationUsingKeyFrames { FillBehavior = FillBehavior.Stop, Duration = TimeSpan.FromMilliseconds(300) };
        anim.KeyFrames.Add(new DiscreteRectKeyFrame(a, KeyTime.FromTimeSpan(TimeSpan.Zero)));
        anim.KeyFrames.Add(new SplineRectKeyFrame(b, KeyTime.FromTimeSpan(TimeSpan.FromMilliseconds(300)), new KeySpline(0.1, 1, 0.2, 1)));
        clip.BeginAnimation(RectangleGeometry.RectProperty, anim);
    }

    public void FadeOut(Layer l)
    {
        if (l == Layer.Face2) { Place(l, false); return; }
        int m = ++moves[l];
        shown[l] = false;
        var box = (VideoBox)layers[l].el;
        box.Media.Visibility = Visibility.Hidden;    // the picture cuts to black...
        var a = new DoubleAnimationUsingKeyFrames { Duration = TimeSpan.FromSeconds(2.8), FillBehavior = FillBehavior.HoldEnd };
        a.KeyFrames.Add(new SplineDoubleKeyFrame(0, KeyTime.FromTimeSpan(TimeSpan.FromSeconds(2.8)), new KeySpline(0.42, 0, 1, 1)));
        a.Completed += (_, _) =>
        {   // ...which fades into the clock
            if (moves[l] != m) return;
            PlaceNow(l, false);
            CancelFade(l);
        };
        box.BeginAnimation(OpacityProperty, a);
    }

    public void PauseWhenHidden(Layer l)
    {
        if (l == Layer.Face2) return;
        int m = moves[l], g = gen;
        After(2.9, () =>   // after the wipe (0.3 s) or the fade (2.8 s)
        {
            if (g == gen && moves[l] == m && !shown[l]) ((VideoBox)layers[l].el).Pause();
        });
    }

    void After(double seconds, Action a)
    {
        var t = new DispatcherTimer { Interval = TimeSpan.FromSeconds(seconds) };
        t.Tick += (_, _) => { t.Stop(); a(); };
        t.Start();
    }

    public void LoadDance(string file, bool germ) => dance.Load(file, germ);
    public void PlayDance() => dance.Play();

    public void DropDanceUnderHour(string? nextFile, bool nextGerm)
    {
        int g = gen;
        After(0.35, () =>
        {
            if (g != gen) return;
            Place(Layer.Dance, false);
            dance.Pause();
            if (nextFile != null) dance.Load(nextFile, nextGerm);
        });
    }

    public void LoadHour(string file) => hour.Load(file, false);
    public void PlayHour() => hour.Restart();

    public void SetMiniClock(bool visible, bool reflect, string digits)
    {
        mini.Visibility = visible ? Visibility.Visible : Visibility.Hidden;
        mini.Reflect = reflect;
        mini.Text = digits;
        mini.Refresh();
    }

    public void PlayMusic(string file, double offset) { chime.Stop(); music.Play(file, offset); }
    public void PlayHourTrack(string file) { music.Stop(); chime.Play(file); }
    public void StopHourTrack() => chime.Stop();
}
