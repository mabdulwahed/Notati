# Installs the app that was built, writes in it as a person would, and reads what it saved. Pictures of each step go to smoke-test/.
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Windows.Forms, System.Drawing
Add-Type @'
using System;
using System.Runtime.InteropServices;
public static class Win {
  [DllImport("user32.dll")] public static extern bool SetForegroundWindow(IntPtr w);
  [DllImport("user32.dll")] public static extern IntPtr GetForegroundWindow();
  [DllImport("user32.dll")] public static extern bool SetProcessDPIAware();
  [DllImport("user32.dll")] public static extern bool GetWindowRect(IntPtr w, out Box b);
  [DllImport("user32.dll", CharSet = CharSet.Unicode)] public static extern IntPtr LoadKeyboardLayout(string id, uint flags);
  [DllImport("user32.dll")] public static extern bool PostMessage(IntPtr w, uint m, IntPtr a, IntPtr b);
  [DllImport("user32.dll")] public static extern void keybd_event(byte key, byte scan, uint flags, UIntPtr extra);
  [DllImport("user32.dll")] public static extern uint MapVirtualKey(uint code, uint type);
  [DllImport("user32.dll")] public static extern void mouse_event(uint flags, int x, int y, uint data, UIntPtr extra);
  [DllImport("user32.dll", SetLastError = true)] public static extern uint SendInput(uint n, Input[] all, int size);
  public struct Box { public int Left, Top, Right, Bottom; }
  [StructLayout(LayoutKind.Explicit, Size = 40)] public struct Input {
    [FieldOffset(0)] public uint Type; [FieldOffset(8)] public ushort Key; [FieldOffset(10)] public ushort Scan; [FieldOffset(12)] public uint Flags;
  }
  static void Send(byte key, bool up) {
    bool wide = key >= 0x21 && key <= 0x2E;
    keybd_event(key, (byte)MapVirtualKey(key, 0), (up ? 2u : 0u) | (wide ? 1u : 0u), UIntPtr.Zero);
  }
  public static void Press(params byte[] keys) {
    foreach (byte k in keys) Send(k, false);
    for (int i = keys.Length - 1; i >= 0; i--) Send(keys[i], true);
    System.Threading.Thread.Sleep(60);
  }
  // As the emoji panel does.
  public static void Letters(string text) {
    foreach (char c in text) foreach (uint way in new uint[] { 4, 6 }) SendInput(1, new[] { new Input { Type = 1, Scan = c, Flags = way } }, Marshal.SizeOf(typeof(Input)));
    System.Threading.Thread.Sleep(300);
  }
}
'@
[void][Win]::SetProcessDPIAware()
$out = Join-Path (Get-Location) 'smoke-test'
New-Item -ItemType Directory -Force $out | Out-Null
$data = "$env:LOCALAPPDATA\Notati Data"
# The notes as they are on the disk, each as the text of its JSON.
@'
import sqlite3, sys
db = sqlite3.connect(sys.argv[1] + "/notes.db")
open(sys.argv[2], "w", encoding="utf-8").write("\n".join(row[0] for row in db.execute("SELECT json FROM notes ORDER BY id")))
'@ | Set-Content -Encoding utf8 "$env:TEMP\notes.py"
function Read-Notes { python "$env:TEMP\notes.py" $data "$env:TEMP\notes.txt"; Get-Content -Raw -Encoding utf8 "$env:TEMP\notes.txt" }
$script:wrong = @()

function Shot($name) {
  $s = [System.Windows.Forms.SystemInformation]::VirtualScreen
  $b = New-Object System.Drawing.Bitmap $s.Width, $s.Height
  $g = [System.Drawing.Graphics]::FromImage($b)
  $g.CopyFromScreen($s.Location, [System.Drawing.Point]::Empty, $s.Size)
  $b.Save("$out\$name.png")
  # Also in the log, for whoever can read only that.
  $m = New-Object IO.MemoryStream; $b.Save($m, [System.Drawing.Imaging.ImageFormat]::Jpeg)
  Write-Host "SHOT $name $([Convert]::ToBase64String($m.ToArray()))"
  $g.Dispose(); $b.Dispose()
}
function Expect($what, $text) {
  Start-Sleep -Milliseconds 1500
  $has = Read-Notes
  if ($has.Contains($text)) { Write-Host "ok     $what" } else { Write-Host "WRONG  $what : no '$text' in`n$has"; $script:wrong += $what }
}
function Open-App {
  Start-Process $exe
  foreach ($i in 1..60) {
    Start-Sleep 1
    $p = Get-Process Notati -ErrorAction SilentlyContinue | Where-Object MainWindowHandle -ne 0 | Select-Object -First 1
    if ($p) { Start-Sleep 4; [void][Win]::SetForegroundWindow($p.MainWindowHandle); Start-Sleep 1; return $p }
  }
  Shot 'not-open'; throw 'The window did not open.'
}
$CTRL = 0x11; $SHIFT = 0x10; $ENTER = 0x0D; $END = 0x23; $HOMEKEY = 0x24; $LEFT = 0x25; $ESC = 0x1B; $DEL = 0x2E

$setup = Get-Item desktop/build/compose/binaries/main/exe/*.exe | Select-Object -First 1
$done = Start-Process $setup -ArgumentList '/quiet', '/norestart' -Wait -PassThru
Write-Host "Installer: $($setup.Name), $([math]::Round($setup.Length / 1MB)) MB, answer $($done.ExitCode)"
$exe = "$env:LOCALAPPDATA\Notati\Notati.exe"
if (-not (Test-Path $exe)) { throw "Not installed at $exe" }

$app = Open-App
Write-Host "In front: $([Win]::GetForegroundWindow() -eq $app.MainWindowHandle), memory $([math]::Round($app.WorkingSet64 / 1MB)) MB"
Shot '1-open'

# The Arabic keyboard: its keys, and لا which is one key and two letters.
$arabic = [Win]::LoadKeyboardLayout('00000401', 1)
[void][Win]::PostMessage($app.MainWindowHandle, 0x50, [IntPtr]::Zero, $arabic)
Start-Sleep 1
[Win]::Press($CTRL, [byte][char]'N'); Start-Sleep 1
foreach ($c in 'LVPFH'.ToCharArray()) { [Win]::Press([byte]$c) }
Expect 'a new note, named with the Arabic keyboard' '"title":"مرحبا"'
[Win]::Press($ENTER)
foreach ($c in 'LVPFH'.ToCharArray()) { [Win]::Press([byte]$c) }   # مرحبا
[Win]::Press(0x20); [Win]::Press([byte][char]'B')                  # لا
Expect 'Arabic keys' 'مرحبا لا'
[Win]::Press($CTRL, [byte][char]'Z'); [Win]::Press($CTRL, [byte][char]'Y')
Expect 'undo and redo with the Arabic keyboard' 'مرحبا لا'

$english = [Win]::LoadKeyboardLayout('00000409', 1)
[void][Win]::PostMessage($app.MainWindowHandle, 0x50, [IntPtr]::Zero, $english)
Start-Sleep 1
[Win]::Press(0x20)
foreach ($c in 'NOTE'.ToCharArray()) { [Win]::Press([byte]$c) }
[Win]::Press(0x20); foreach ($c in '2026'.ToCharArray()) { [Win]::Press([byte]$c) }
Expect 'English and numbers in the same line' 'مرحبا لا note 2026'
[Win]::Letters(' ' + [char]::ConvertFromUtf32(0x1F600))
Expect 'an emoji' ('2026 ' + [char]::ConvertFromUtf32(0x1F600))
Shot '2-typed'

# Bold on the last word but one, by the keys.
[Win]::Press($ENTER)
[Win]::Letters('غامق')
[Win]::Press($SHIFT, $HOMEKEY); [Win]::Press($CTRL, [byte][char]'B')
Expect 'bold' '<strong>غامق</strong>'
[Win]::Press($CTRL, [byte][char]'C'); Start-Sleep 1
$copied = [System.Windows.Forms.Clipboard]::GetText('Html')
if ($copied.Contains('<strong>') -and [System.Windows.Forms.Clipboard]::GetText().Contains('غامق')) { Write-Host 'ok     copy' } else { Write-Host "WRONG  copy: $copied"; $script:wrong += 'copy' }

# A paragraph and a list as Word and browsers put them: HTML in UTF-8 with places counted in bytes.
$opening = "<html><body>`r`n<!--StartFragment-->"
$part = '<p class=MsoNormal dir=RTL>من <b>Word</b> و<u>تحته خط</u></p><ul><li>بند ملصق</li></ul>'
$closing = "<!--EndFragment-->`r`n</body></html>"
$head = "Version:1.0`r`nStartHTML:{0:D8}`r`nEndHTML:{1:D8}`r`nStartFragment:{2:D8}`r`nEndFragment:{3:D8}`r`n"
$count = { param($t) [Text.Encoding]::UTF8.GetByteCount($t) }
$h = & $count ($head -f 0, 0, 0, 0); $a = $h + (& $count $opening); $b = $a + (& $count $part); $e = $b + (& $count $closing)
$html = ($head -f $h, $e, $a, $b) + $opening + $part + $closing
$copy = New-Object System.Windows.Forms.DataObject
$copy.SetData('HTML Format', (New-Object IO.MemoryStream (, [Text.Encoding]::UTF8.GetBytes($html))))
$copy.SetText('من Word وتحته خط')
[System.Windows.Forms.Clipboard]::SetDataObject($copy, $true)
[Win]::Press($CTRL, $END); [Win]::Press($ENTER); [Win]::Press($CTRL, [byte][char]'V')
Expect 'paste with styles' 'من <strong>Word</strong> و<u>تحته خط</u>'
Expect 'paste of a list' 'بند ملصق'

$picture = New-Object System.Drawing.Bitmap 240, 120
$g = [System.Drawing.Graphics]::FromImage($picture); $g.Clear([System.Drawing.Color]::SteelBlue); $g.Dispose()
[System.Windows.Forms.Clipboard]::SetImage($picture)
[Win]::Press($CTRL, $END); [Win]::Press($CTRL, [byte][char]'V')
Expect 'paste of a picture' 'data-attachment='
Shot '3-pasted'

# The mouse: a double click takes a word of the note, and the right button opens the menu. In Arabic the note is on the left.
function Click($right, $down, [switch]$menu, [int]$times = 1, [int]$pull = 0) {
  $box = New-Object Win+Box; [void][Win]::GetWindowRect($app.MainWindowHandle, [ref]$box)
  [System.Windows.Forms.Cursor]::Position = New-Object System.Drawing.Point ([int]($box.Right - ($box.Right - $box.Left) * $right)), ([int]($box.Top + $down)); Start-Sleep -Milliseconds 300
  if ($pull) {
    [Win]::mouse_event(2, 0, 0, 0, [UIntPtr]::Zero)
    foreach ($i in 1..6) { $p = [System.Windows.Forms.Cursor]::Position; $p.X -= $pull / 6; [System.Windows.Forms.Cursor]::Position = $p; Start-Sleep -Milliseconds 60 }
    [Win]::mouse_event(4, 0, 0, 0, [UIntPtr]::Zero); Start-Sleep 1; return
  }
  foreach ($i in 1..$times) { [Win]::mouse_event(2, 0, 0, 0, [UIntPtr]::Zero); [Win]::mouse_event(4, 0, 0, 0, [UIntPtr]::Zero); Start-Sleep -Milliseconds 80 }
  if ($menu) { [Win]::mouse_event(8, 0, 0, 0, [UIntPtr]::Zero); [Win]::mouse_event(16, 0, 0, 0, [UIntPtr]::Zero) }
  Start-Sleep 1
}
[Win]::Press($CTRL, $HOMEKEY); Start-Sleep 1
Click 0.6 270 -menu -times 2
Shot '4-text-menu'
[Win]::Press($ESC)

# The right button on a note of the list, a search, and Delete.
Click 0.3 200 -menu
Shot '5-note-menu'
[Win]::Press($ESC)

# The line between the list and the note is pulled, and two clicks give a note its own window, which has the keys.
Click 0.495 400 -pull 60
Shot '5-pulled'
if ((Get-Content -Raw "$data\prefs.json") -match '"listWidth":\d\d') { Write-Host 'ok     a column pulled with the mouse' } else { Write-Host 'WRONG  the column is as it was'; $script:wrong += 'pulling a column' }
Click 0.3 200 -times 2; Start-Sleep 2
Shot '5-window'
[Win]::Press($CTRL, $END); [Win]::Letters(' نافذة')
Expect 'writing in the window of a note' 'نافذة'
[Win]::Press($CTRL, [byte][char]'W'); Start-Sleep 1
Shot '5-window-closed'

# A file that was copied in Explorer is pasted into a new note, opened with its program, and changed there.
$file = "$env:TEMP\report.txt"; Set-Content -Encoding utf8 $file 'first'
[Win]::Press($CTRL, [byte][char]'N'); Start-Sleep 1; [Win]::Letters('ملف'); [Win]::Press($ENTER)
$files = New-Object System.Collections.Specialized.StringCollection; [void]$files.Add($file)
[System.Windows.Forms.Clipboard]::SetFileDropList($files); [Win]::Press($CTRL, [byte][char]'V'); Start-Sleep 1
Expect 'a pasted file' '"name":"report.txt"'
Shot '6-file'
Click 0.77 367; Start-Sleep 5
Shot '6-file-opened'
$copy = Get-ChildItem "$data\lent\*\report.txt" -ErrorAction SilentlyContinue | Select-Object -First 1
if ($copy) {
  Write-Host 'ok     a file opens'
  $was = Read-Notes; Set-Content -Encoding utf8 $copy.FullName 'changed in another program'; Start-Sleep 10
  $texts = Get-ChildItem "$data\files\*\report.txt" | Get-Content -Raw
  if ("$texts".Contains('changed in another program') -and (Read-Notes) -ne $was) { Write-Host 'ok     a change in another program' } else { Write-Host "WRONG  the note has: $texts"; $script:wrong += 'a change in another program' }
} else { Write-Host 'WRONG  the file did not open'; $script:wrong += 'opening a file' }
Get-Process notepad -ErrorAction SilentlyContinue | Stop-Process -Force
[void][Win]::SetForegroundWindow($app.MainWindowHandle); Start-Sleep 1

# Signing in opens Microsoft's page. No one signs in here, so the browser's answer is made up, and what Microsoft says to that is shown.
# It goes the whole way: the link opens Notati by what was written in the registry, and the running one gets it.
[void](New-Item -Force 'HKCU:\Software\Policies\Microsoft\Edge'); Set-ItemProperty 'HKCU:\Software\Policies\Microsoft\Edge' HideFirstRunExperience 1 -Type DWord
Click 0.188 682; Shot '7-account'
Click 0.75 115; Start-Sleep 12
Shot '7-browser'
$scheme = 'msal21cf10f9-cacd-4c41-aad1-da6b54245403'
Write-Host "Registered: $((Get-ItemProperty "HKCU:\Software\Classes\$scheme\shell\open\command" -ErrorAction SilentlyContinue).'(default)')"
Add-Type -AssemblyName System.Security
$account = "$data\account"
function Read-Account { [Text.Encoding]::UTF8.GetString([Security.Cryptography.ProtectedData]::Unprotect([IO.File]::ReadAllBytes($account), $null, 'CurrentUser')) }
try {
  if ([Text.Encoding]::UTF8.GetString([IO.File]::ReadAllBytes($account)).Contains('verifier')) { throw 'the sign-in is kept in the open' }
  $state = (Read-Account | ConvertFrom-Json).state
  Start-Process "${scheme}://auth?code=none&state=$state"; Start-Sleep 12
  if ((Read-Account).Contains('verifier')) { throw 'the answer did not arrive' }
  Write-Host 'ok     the way back from the browser'
} catch { Write-Host "WRONG  signing in: $_"; $script:wrong += 'signing in' }
Shot '7-answer'
Get-Process msedge -ErrorAction SilentlyContinue | Stop-Process -Force
[void][Win]::SetForegroundWindow($app.MainWindowHandle); Start-Sleep 1

[Win]::Press($CTRL, [byte][char]'F'); Start-Sleep 1; [Win]::Letters('ملصق'); Start-Sleep 1
Shot '6-search'
[Win]::Press($ENTER); Start-Sleep 1; [Win]::Press($DEL)
Expect 'Delete puts a note in the trash' '"trashed":true'
Shot '7-deleted'

# A second Notati brings the first to the front, and does not open beside it.
$count = @(Get-Process Notati).Count
Start-Process $exe; Start-Sleep 6
if (@(Get-Process Notati).Count -ne $count) { Write-Host 'WRONG  a second one opened'; $script:wrong += 'a second one' } else { Write-Host 'ok     only one opens' }

# Closed with its button and opened again, dark.
$before = Read-Notes
[void]$app.CloseMainWindow(); Start-Sleep 4
if (Get-Process Notati -ErrorAction SilentlyContinue) { Write-Host 'WRONG  it did not close'; $script:wrong += 'closing' }
$prefs = Get-Content -Raw -Encoding utf8 "$data\prefs.json" | ConvertFrom-Json
$prefs | Add-Member -Force dark $true
# The lock asks Windows Hello. Here it is not set up, so there is nothing to ask for and the notes show.
$prefs | Add-Member -Force lockApp $true
[IO.File]::WriteAllText("$data\prefs.json", ($prefs | ConvertTo-Json))
$app = Open-App
Shot '8-again-dark'
if ((Read-Notes) -ne $before) { Write-Host 'WRONG  the notes are not as they were'; $script:wrong += 'the notes after opening again' }
[void]$app.CloseMainWindow()

if ($script:wrong) { throw "Wrong: $($script:wrong -join ', ')" }
Write-Host 'All right.'
