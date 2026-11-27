// UNIQLO SCREENSAVER for Windows. Screen saver arguments:
//   /s            full screen on every monitor (music on the primary one)
//   /p <hwnd>     the little preview in the Screen Saver Settings dialog
//   /c[:<hwnd>]   settings (also when started with no arguments)
//   /selftest <media> <outdir>   scripted run with screenshots (CI)
using System;
using System.Diagnostics;
using System.IO;
using System.Linq;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Interop;
using System.Windows.Media;
using System.Windows.Threading;
using Uniqlock.Core;

namespace UniqloScreensaver;

static class Program
{
    [STAThread]
    static int Main(string[] argv)
    {
        var args = SaverArgs.Parse(argv);
        var app = new Application { ShutdownMode = ShutdownMode.OnExplicitShutdown };
        switch (args.Mode)
        {
            case SaverMode.Show:
                app.DispatcherUnhandledException += (_, e) => { e.Handled = true; app.Shutdown(); };
                ShowSaver(app);
                return app.Run();
            case SaverMode.Preview:
                app.DispatcherUnhandledException += (_, e) => { e.Handled = true; app.Shutdown(); };
                if (!ShowPreview(app, args.Hwnd)) return 0;
                return app.Run();
            case SaverMode.SelfTest:
                return SelfTest.Run(app, args.Rest);
            default:
                var w = new SettingsWindow();
                if (args.Hwnd != IntPtr.Zero) new WindowInteropHelper(w).Owner = args.Hwnd;
                else w.WindowStartupLocation = WindowStartupLocation.CenterScreen;
                w.ShowDialog();
                return 0;
        }
    }

    static void ShowSaver(Application app)
    {
        var media = Settings.FindMedia();
        bool sound = Settings.Sound;
        var screens = System.Windows.Forms.Screen.AllScreens;
        foreach (var s in screens.OrderByDescending(s => s.Primary))
        {
            var stage = new Stage(media, sound && s.Primary);
            var w = new SaverWindow(stage, s.Bounds, () => { foreach (Window x in app.Windows) if (x.Content is Stage st) st.Stop(); app.Shutdown(); });
            w.Show();
            stage.Start();
        }
    }

    static bool ShowPreview(Application app, IntPtr parent)
    {
        if (parent == IntPtr.Zero || !Native.IsWindow(parent)) return false;
        Native.GetClientRect(parent, out var r);
        var p = new HwndSourceParameters("UNIQLO SCREENSAVER preview")
        {
            ParentWindow = parent, WindowStyle = Native.WS_CHILD | Native.WS_VISIBLE | Native.WS_CLIPCHILDREN,
            PositionX = 0, PositionY = 0, Width = r.Right - r.Left, Height = r.Bottom - r.Top,
        };
        var src = new HwndSource(p);
        var stage = new Stage(Settings.FindMedia(), sound: false);
        src.RootVisual = stage;
        src.SizeToContent = SizeToContent.Manual;
        stage.Start();
        var watch = new DispatcherTimer { Interval = TimeSpan.FromMilliseconds(500) };
        watch.Tick += (_, _) => { if (!Native.IsWindow(parent)) { watch.Stop(); stage.Stop(); app.Shutdown(); } };
        watch.Start();
        src.Disposed += (_, _) => { stage.Stop(); app.Shutdown(); };
        return true;
    }
}

/// <summary>A borderless topmost window covering one monitor; any input ends the screen saver.</summary>
sealed class SaverWindow : Window
{
    readonly System.Drawing.Rectangle bounds;
    readonly Action quit;
    Native.POINT start;
    bool haveStart;

    public SaverWindow(Stage stage, System.Drawing.Rectangle bounds, Action quit)
    {
        this.bounds = bounds; this.quit = quit;
        WindowStyle = WindowStyle.None; ResizeMode = ResizeMode.NoResize; ShowInTaskbar = false; Topmost = true;
        Background = Brushes.Black; Cursor = Cursors.None; Title = "UNIQLO SCREENSAVER";
        WindowStartupLocation = WindowStartupLocation.Manual;
        Left = bounds.Left; Top = bounds.Top; Width = bounds.Width; Height = bounds.Height;
        Content = stage;
        SourceInitialized += (_, _) =>
        {   // place in physical pixels (WPF units differ per monitor DPI)
            var h = new WindowInteropHelper(this).Handle;
            Native.SetWindowPos(h, Native.HWND_TOPMOST, bounds.Left, bounds.Top, bounds.Width, bounds.Height, Native.SWP_SHOWWINDOW);
        };
        Loaded += (_, _) => WindowState = WindowState.Maximized;   // fills exactly the monitor it sits on
        PreviewMouseMove += (_, _) =>
        {
            Native.GetCursorPos(out var p);
            if (!haveStart) { start = p; haveStart = true; return; }
            if (Math.Abs(p.X - start.X) > 8 || Math.Abs(p.Y - start.Y) > 8) quit();
        };
        PreviewMouseDown += (_, _) => quit();
        PreviewKeyDown += (_, _) => quit();
        PreviewMouseWheel += (_, _) => quit();
    }
}

sealed class SettingsWindow : Window
{
    public SettingsWindow()
    {
        Title = "UNIQLO SCREENSAVER";
        SizeToContent = SizeToContent.WidthAndHeight; ResizeMode = ResizeMode.NoResize;
        var media = Settings.FindMedia();
        var sound = new CheckBox { Content = "Play music and sounds", IsChecked = Settings.Sound, Margin = new Thickness(0, 0, 0, 12) };
        var info = new TextBlock
        {
            Text = media != null ? "Media: " + media : "No media found. Run install-windows.ps1 from the release download.",
            TextWrapping = TextWrapping.Wrap, MaxWidth = 380, Foreground = Brushes.DimGray, Margin = new Thickness(0, 0, 0, 6),
        };
        var note = new TextBlock
        {
            Text = "Plays every installed channel in SHUFFLE PLAY.\nUnofficial fan rebuild, not affiliated with UNIQLO.",
            TextWrapping = TextWrapping.Wrap, MaxWidth = 380, Foreground = Brushes.DimGray, Margin = new Thickness(0, 0, 0, 14),
        };
        var open = new Button { Content = "Open media folder", Padding = new Thickness(10, 3, 10, 3), IsEnabled = media != null };
        open.Click += (_, _) => { if (media != null) Process.Start(new ProcessStartInfo("explorer.exe", $"\"{media}\"") { UseShellExecute = true }); };
        var ok = new Button { Content = "OK", Width = 80, IsDefault = true, Margin = new Thickness(8, 0, 0, 0) };
        ok.Click += (_, _) => { Settings.Sound = sound.IsChecked == true; Close(); };
        var cancel = new Button { Content = "Cancel", Width = 80, IsCancel = true, Margin = new Thickness(8, 0, 0, 0) };
        var buttons = new DockPanel { LastChildFill = false };
        DockPanel.SetDock(open, Dock.Left); buttons.Children.Add(open);
        DockPanel.SetDock(cancel, Dock.Right); buttons.Children.Add(cancel);
        DockPanel.SetDock(ok, Dock.Right); buttons.Children.Add(ok);
        var panel = new StackPanel { Margin = new Thickness(18), MinWidth = 340 };
        panel.Children.Add(new TextBlock { Text = "UNIQLO SCREENSAVER", FontWeight = FontWeights.Bold, FontSize = 15, Margin = new Thickness(0, 0, 0, 12) });
        panel.Children.Add(sound); panel.Children.Add(info); panel.Children.Add(note); panel.Children.Add(buttons);
        Content = panel;
    }
}
