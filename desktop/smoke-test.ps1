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
$note = "$env:LOCALAPPDATA\Notati Data\trial\note.html"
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
  $has = Get-Content -Raw -Encoding utf8 $note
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
$CTRL = 0x11; $SHIFT = 0x10; $ENTER = 0x0D; $END = 0x23; $HOMEKEY = 0x24; $LEFT = 0x25; $BACK = 0x08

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
[Win]::Press($CTRL, $END)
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
$data = New-Object System.Windows.Forms.DataObject
$data.SetData('HTML Format', (New-Object IO.MemoryStream (, [Text.Encoding]::UTF8.GetBytes($html))))
$data.SetText('من Word وتحته خط')
[System.Windows.Forms.Clipboard]::SetDataObject($data, $true)
[Win]::Press($CTRL, $END); [Win]::Press($ENTER); [Win]::Press($CTRL, [byte][char]'V')
Expect 'paste with styles' 'من <strong>Word</strong> و<u>تحته خط</u>'
Expect 'paste of a list' 'بند ملصق'

$picture = New-Object System.Drawing.Bitmap 240, 120
$g = [System.Drawing.Graphics]::FromImage($picture); $g.Clear([System.Drawing.Color]::SteelBlue); $g.Dispose()
[System.Windows.Forms.Clipboard]::SetImage($picture)
[Win]::Press($CTRL, $END); [Win]::Press($CTRL, [byte][char]'V')
Expect 'paste of a picture' 'data-attachment='
Shot '3-pasted'

# The mouse: a double click takes a word, and the right button opens the menu.
$box = New-Object Win+Box; [void][Win]::GetWindowRect($app.MainWindowHandle, [ref]$box)
[Win]::Press($CTRL, $HOMEKEY); Start-Sleep 1
$at = New-Object System.Drawing.Point ([int](($box.Left + $box.Right) / 2)), ([int](($box.Top + $box.Bottom) / 2))
[System.Windows.Forms.Cursor]::Position = $at; Start-Sleep -Milliseconds 300
foreach ($i in 1, 2) { [Win]::mouse_event(2, 0, 0, 0, [UIntPtr]::Zero); [Win]::mouse_event(4, 0, 0, 0, [UIntPtr]::Zero); Start-Sleep -Milliseconds 80 }
[Win]::mouse_event(8, 0, 0, 0, [UIntPtr]::Zero); [Win]::mouse_event(16, 0, 0, 0, [UIntPtr]::Zero); Start-Sleep 1
Shot '4-menu'

# Closed with its button and opened again.
$before = Get-Content -Raw -Encoding utf8 $note
[void]$app.CloseMainWindow(); Start-Sleep 3
if (Get-Process Notati -ErrorAction SilentlyContinue) { $script:wrong += 'closing' }
$app = Open-App
Shot '5-again'
if ((Get-Content -Raw -Encoding utf8 $note) -ne $before) { $script:wrong += 'the note after opening again' }
[void]$app.CloseMainWindow()

if ($script:wrong) { throw "Wrong: $($script:wrong -join ', ')" }
Write-Host 'All right.'
