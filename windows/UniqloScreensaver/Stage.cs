// The screen saver's stage: SHUFFLE PLAY through every installed channel (like the macOS .saver).
using System;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using System.Windows.Threading;
using Uniqlock.Core;

namespace UniqloScreensaver;

sealed class Stage : Grid
{
    readonly string? media;
    readonly bool sound;
    readonly Manifest? manifest;
    readonly ChannelShuffler shuffler;
    readonly DispatcherTimer shuffleTimer = new() { Interval = ChannelShuffler.Period };
    public readonly SystemClock Clock = new();
    UniqlockView? uniqlock;
    CalendarView? calendar;
    WakeupView? wakeup;
    public Channel? Channel { get; private set; }

    public Stage(string? media, bool sound)
    {
        this.media = media;
        this.sound = sound;
        Background = Brushes.Black;
        ClipToBounds = true;
        manifest = media != null ? Manifest.Load(media) : null;
        shuffler = new ChannelShuffler(media != null ? Lineup.AvailableChannels(media, manifest) : Array.Empty<Channel>());
        shuffleTimer.Tick += (_, _) => Shuffle();
        if (shuffler.IsEmpty)
        {
            Children.Add(new TextBlock
            {
                Text = "UNIQLO SCREENSAVER: no media found.\nRun install-windows.ps1 from the release download\n(it puts the media in %LOCALAPPDATA%\\UNIQLO SCREENSAVER\\media).",
                Foreground = Brushes.White, TextAlignment = TextAlignment.Center, TextWrapping = TextWrapping.Wrap,
                HorizontalAlignment = HorizontalAlignment.Center, VerticalAlignment = VerticalAlignment.Center, Margin = new Thickness(12),
            });
        }
    }

    public bool HasMedia => !shuffler.IsEmpty;

    public void Start() => Shuffle();

    /// <summary>Next random channel; WAKE UP moves on when its film ends, the others every 3 minutes.</summary>
    public void Shuffle()
    {
        shuffleTimer.Stop();
        if (shuffler.Next() is not Channel c) return;
        Play(c);
        if (ChannelShuffler.Timed(c)) shuffleTimer.Start();
    }

    /// <summary>Plays one channel (the self-test uses this directly).</summary>
    public void Play(Channel c)
    {
        StopChannel();
        if (media == null) return;
        Channel = c;
        Log.Write("channel " + Lineup.Title(c));
        if (Lineup.SeasonOf(c) is int s)
        {
            uniqlock = new UniqlockView(media, Clock, sound);
            Children.Add(uniqlock);
            uniqlock.Start(s, manifest);
        }
        else if (c == Uniqlock.Core.Channel.Calendar)
        {
            calendar = new CalendarView(media, sound);
            Children.Add(calendar);
            calendar.Start();
        }
        else
        {
            wakeup = new WakeupView(media, sound);
            wakeup.Finished += Shuffle;
            Children.Add(wakeup);
            wakeup.Start();
        }
    }

    void StopChannel()
    {
        uniqlock?.Stop(); calendar?.Stop(); wakeup?.Stop();
        foreach (var v in new UIElement?[] { uniqlock, calendar, wakeup }) if (v != null) Children.Remove(v);
        uniqlock = null; calendar = null; wakeup = null;
    }

    public void Stop()
    {
        shuffleTimer.Stop();
        StopChannel();
    }
}
