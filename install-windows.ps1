<#
  Installs UNIQLO SCREENSAVER (unofficial fan rebuild) for the current Windows user.

  One line in PowerShell (downloads the latest release, about 800 MB):
    irm https://raw.githubusercontent.com/femifleming/uniqlo-screensaver/main/install-windows.ps1 | iex
  From the release zip: double-click Install.cmd (or run .\install-windows.ps1)
  Options:   -SystemWide   also copy the .scr into C:\Windows\System32 (admin) so it is listed in the dropdown
             -NoDialog     don't open the Screen Saver Settings dialog
             -Version 1.0.0
  Uninstall: .\install-windows.ps1 -Uninstall
             (or: & ([scriptblock]::Create((irm https://raw.githubusercontent.com/femifleming/uniqlo-screensaver/main/install-windows.ps1))) -Uninstall)

  Puts UniqloScreensaver.scr and media\ in %LOCALAPPDATA%\UNIQLO SCREENSAVER, unblocks them,
  makes it the screen saver and opens the Screen Saver Settings dialog.
#>
param([switch]$Uninstall, [switch]$SystemWide, [switch]$NoDialog, [string]$Version = 'latest')
$ErrorActionPreference = 'Stop'
$Repo = 'femifleming/uniqlo-screensaver'
$Name = 'UNIQLO SCREENSAVER'
$Asset = 'UNIQLO-SCREENSAVER-windows.zip'
$Target = Join-Path $env:LOCALAPPDATA $Name
$Scr = Join-Path $Target 'UniqloScreensaver.scr'
$SysScr = Join-Path $env:WINDIR 'System32\UniqloScreensaver.scr'
$Desk = 'HKCU:\Control Panel\Desktop'

function Test-Admin {
    ([Security.Principal.WindowsPrincipal][Security.Principal.WindowsIdentity]::GetCurrent()).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)
}

if ($Uninstall) {
    $cur = (Get-ItemProperty $Desk -ErrorAction SilentlyContinue).'SCRNSAVE.EXE'
    if ($cur -and $cur -match 'UNIQLO|UniqloScreensaver|UNIQLO~') {
        Remove-ItemProperty $Desk -Name 'SCRNSAVE.EXE' -ErrorAction SilentlyContinue
        Set-ItemProperty $Desk -Name 'ScreenSaveActive' -Value '0'
    }
    Get-Process UniqloScreensaver* -ErrorAction SilentlyContinue | Stop-Process -Force -ErrorAction SilentlyContinue
    if (Test-Path $Target) { Remove-Item $Target -Recurse -Force }
    if (Test-Path $SysScr) {
        if (Test-Admin) { Remove-Item $SysScr -Force } else { Write-Warning "Run as administrator to remove $SysScr" }
    }
    Remove-Item 'HKCU:\Software\UNIQLO SCREENSAVER' -Recurse -ErrorAction SilentlyContinue
    Write-Host "Removed $Name."
    return
}

# Where the files come from: the unzipped release folder this script sits in, or a fresh download
$src = $PSScriptRoot
$tmp = $null
if (-not $src -or -not (Test-Path (Join-Path $src 'UniqloScreensaver.scr'))) {
    $url = if ($Version -eq 'latest') { "https://github.com/$Repo/releases/latest/download/$Asset" }
           else { "https://github.com/$Repo/releases/download/v$Version/$Asset" }
    $tmp = Join-Path $env:TEMP ('uniqlo-screensaver-' + [guid]::NewGuid().ToString('N'))
    New-Item -ItemType Directory -Path $tmp | Out-Null
    $zip = Join-Path $tmp $Asset
    Write-Host "Downloading $url (about 800 MB)..."
    [Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12
    $ProgressPreference = 'SilentlyContinue'   # the progress bar makes Invoke-WebRequest very slow
    Invoke-WebRequest -Uri $url -OutFile $zip -UseBasicParsing
    Write-Host 'Unpacking...'
    Expand-Archive -Path $zip -DestinationPath $tmp -Force
    $found = Get-ChildItem $tmp -Recurse -Filter 'UniqloScreensaver.scr' | Select-Object -First 1
    if (-not $found) { throw "The download has no UniqloScreensaver.scr" }
    $src = $found.DirectoryName
}
if (-not (Test-Path (Join-Path $src 'media'))) { throw "No media folder next to UniqloScreensaver.scr in $src" }

Write-Host "Installing to $Target ..."
Get-Process UniqloScreensaver* -ErrorAction SilentlyContinue | Stop-Process -Force -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force -Path $Target | Out-Null
Copy-Item (Join-Path $src 'UniqloScreensaver.scr') $Scr -Force
& robocopy (Join-Path $src 'media') (Join-Path $Target 'media') /MIR /NFL /NDL /NJH /NJS /NP | Out-Null
if ($LASTEXITCODE -ge 8) { throw "Copying the media failed (robocopy $LASTEXITCODE)" }
$global:LASTEXITCODE = 0   # robocopy's 1 means "copied", not an error
Get-ChildItem $Target -Recurse -File | Unblock-File
if ($tmp) { Remove-Item $tmp -Recurse -Force -ErrorAction SilentlyContinue }

if ($SystemWide) {
    if (Test-Admin) { Copy-Item $Scr $SysScr -Force; Write-Host "Also copied to $SysScr" }
    else { Write-Warning 'Run PowerShell as administrator for -SystemWide; skipped.' }
}

# Make it the screen saver (the short 8.3 path avoids spaces in the registry value)
$path = $Scr
try { $path = (New-Object -ComObject Scripting.FileSystemObject).GetFile($Scr).ShortPath } catch { }
Set-ItemProperty $Desk -Name 'SCRNSAVE.EXE' -Value $path
Set-ItemProperty $Desk -Name 'ScreenSaveActive' -Value '1'

Write-Host ''
Write-Host "Installed $Name. It is now your screen saver."
Write-Host 'Settings (sound, wait time, preview): Settings > Personalization > Lock screen > Screen saver.'
if (-not $NoDialog) { Start-Process 'control.exe' -ArgumentList 'desk.cpl,,@screensaver' }
