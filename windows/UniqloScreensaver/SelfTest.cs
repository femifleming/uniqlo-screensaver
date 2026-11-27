// /selftest <media> <outdir>: plays scripted scenes in a 1280x720 window (clock shifted to interesting times),
// saves screenshots and a log. Used by CI on windows-latest; exit code 0 = no exceptions.
using System;
using System.Collections.Generic;
using System.IO;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Interop;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using Uniqlock.Core;

namespace UniqloScreensaver;

static class SelfTest
{
    sealed record Scene(string Name, Channel Channel, TimeSpan? Time, (double At, string Label)[] Shots);

    public static int Run(Application app, string[] rest)
    {
        var media = rest.Length > 0 ? Path.GetFullPath(rest[0]) : Settings.FindMedia() ?? "";
        var outDir = Path.GetFullPath(rest.Length > 1 ? rest[1] : "selftest-out");
        Directory.CreateDirectory(outDir);
        var log = new List<string>();
        Log.Sink = s => { lock (log) log.Add(s); };
        int code = 0;
        app.DispatcherUnhandledException += (_, e) => { Log.Write("UNHANDLED " + e.Exception); code = 1; e.Handled = true; };

        var scenes = new[]
        {
            new Scene("s1", Channel.Uniqlock1, new TimeSpan(10, 59, 52), new[] { (1.4, "clock"), (4.6, "dance"), (8.6, "hourfilm") }),
            new Scene("s3", Channel.Uniqlock3, new TimeSpan(14, 0, 3), new[] { (1.4, "clock"), (3.8, "germ") }),
            new Scene("s4", Channel.Uniqlock4, new TimeSpan(1, 59, 57), new[] { (1.4, "night-clock"), (4.0, "hourfilm-mini") }),
            new Scene("calendar", Channel.Calendar, null, new[] { (3.0, "film") }),
            new Scene("wakeup", Channel.Wakeup, null, new[] { (3.0, "film") }),
        };

        var window = new Window
        {
            Title = "UNIQLO SCREENSAVER self-test", WindowStyle = WindowStyle.None, ResizeMode = ResizeMode.NoResize,
            Left = 0, Top = 0, Width = 1280, Height = 720, Topmost = true, Background = Brushes.Black,
            WindowStartupLocation = WindowStartupLocation.Manual,
        };
        Log.Write($"media {media}");
        window.Loaded += async (_, _) =>
        {
            try
            {
                foreach (var sc in scenes)
                {
                    var stage = new Stage(media, sound: true);
                    window.Content = stage;
                    if (!Lineup.Available(sc.Channel, media, Manifest.Load(media))) { Log.Write($"skip {sc.Name}: not installed"); continue; }
                    if (sc.Time is TimeSpan t) stage.Clock.Offset = DateTime.Today + t - DateTime.Now;
                    stage.Play(sc.Channel);
                    double elapsed = 0;
                    foreach (var (at, label) in sc.Shots)
                    {
                        await Task.Delay(TimeSpan.FromSeconds(at - elapsed)); elapsed = at;
                        Capture(window, Path.Combine(outDir, $"{sc.Name}-{label}"));
                        Log.Write($"shot {sc.Name}-{label} at {stage.Clock.Now:HH:mm:ss.fff}");
                    }
                    stage.Stop();
                }
            }
            catch (Exception e) { Log.Write("EXCEPTION " + e); code = 1; }
            Log.Write("done, exit " + code);
            File.WriteAllLines(Path.Combine(outDir, "selftest.log"), log);
            app.Shutdown(code);
        };
        window.Show();
        int rc = app.Run();
        return code != 0 ? code : rc;
    }

    static void Capture(Window w, string stem)
    {
        try
        {   // what is on screen (video frames included)
            var h = new WindowInteropHelper(w).Handle;
            Native.GetWindowRect(h, out var r);
            using var bmp = new System.Drawing.Bitmap(r.Right - r.Left, r.Bottom - r.Top);
            using (var g = System.Drawing.Graphics.FromImage(bmp)) g.CopyFromScreen(r.Left, r.Top, 0, 0, bmp.Size);
            bmp.Save(stem + "-screen.png", System.Drawing.Imaging.ImageFormat.Png);
        }
        catch (Exception e) { Log.Write("screen capture failed: " + e.Message); }
        try
        {   // WPF's own rendering of the visual tree
            if (w.Content is FrameworkElement fe && fe.ActualWidth > 0)
            {
                var rtb = new RenderTargetBitmap((int)fe.ActualWidth, (int)fe.ActualHeight, 96, 96, PixelFormats.Pbgra32);
                rtb.Render(fe);
                var enc = new PngBitmapEncoder(); enc.Frames.Add(BitmapFrame.Create(rtb));
                using var f = File.Create(stem + "-wpf.png"); enc.Save(f);
            }
        }
        catch (Exception e) { Log.Write("render capture failed: " + e.Message); }
    }
}
