using System;
using System.IO;
using Microsoft.Win32;
using Uniqlock.Core;

namespace UniqloScreensaver;

/// <summary>HKCU\Software\UNIQLO SCREENSAVER</summary>
static class Settings
{
    const string Key = @"Software\UNIQLO SCREENSAVER";

    public static bool Sound
    {
        get
        {
            try { using var k = Registry.CurrentUser.OpenSubKey(Key); return k?.GetValue("Sound") is not int v || v != 0; }
            catch (Exception) { return true; }
        }
        set
        {
            try { using var k = Registry.CurrentUser.CreateSubKey(Key); k.SetValue("Sound", value ? 1 : 0, RegistryValueKind.DWord); }
            catch (Exception) { }
        }
    }

    public static string LocalAppData => Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData);
    public static string ExeDir => AppContext.BaseDirectory;
    public static string InstalledMedia => Path.Combine(LocalAppData, MediaLocator.FolderName, "media");
    public static string? FindMedia() => MediaLocator.Find(LocalAppData, ExeDir);
}
