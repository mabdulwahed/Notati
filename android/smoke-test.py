"""Drives the installed app through adb: python3 android/smoke-test.py <apk>. Screenshots and the log go to smoke-test/."""
import base64
import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

APP = 'io.github.mabdulwahed.notati'
OUT = 'smoke-test'
NOTE = 'smoketest'


def adb(*args, check=True):
    return subprocess.run(['adb', *args], check=check, capture_output=True, text=True).stdout


def shot(name):
    with open(f'{OUT}/{name}.png', 'wb') as f:
        subprocess.run(['adb', 'exec-out', 'screencap', '-p'], check=True, stdout=f)


def screen():
    """The elements on screen as (text and description, centre) pairs."""
    adb('shell', 'uiautomator', 'dump', '/sdcard/ui.xml', check=False)
    try:
        root = ET.fromstring(adb('exec-out', 'cat', '/sdcard/ui.xml', check=False))
    except ET.ParseError:
        return []
    items = []
    for node in root.iter('node'):
        x1, y1, x2, y2 = map(int, re.findall(r'\d+', node.get('bounds')))
        items.append((f"{node.get('text', '')}\n{node.get('content-desc', '')}", ((x1 + x2) // 2, (y1 + y2) // 2)))
    return items


def find(text):
    """Centre of the first on-screen element whose text or description contains `text`, or None."""
    items = screen()
    # Only the launcher's dialog is dismissed: one about the app itself has to fail the test.
    if any("Pixel Launcher isn't responding" in t for t, _ in items):
        wait = next((at for t, at in items if t.strip() == 'Wait'), None)
        if wait:
            adb('shell', 'input', 'tap', *map(str, wait))
            time.sleep(2)
            items = screen()
    return next((at for t, at in items if text in t), None)


def wait_for(text, present=True, seconds=60):
    end = time.time() + seconds
    while time.time() < end:
        at = find(text)
        if bool(at) == present:
            return at
        time.sleep(1)
    raise AssertionError(f'{text!r} {"did not appear" if present else "is still on screen"}')


def tap(text):
    adb('shell', 'input', 'tap', *map(str, wait_for(text)))
    time.sleep(1)


def back():
    adb('shell', 'input', 'keyevent', 'BACK')
    time.sleep(1)


def launch(seconds=60):
    adb('shell', 'am', 'start', '-W', '-n', f'{APP}/.MainActivity')
    wait_for('ملاحظة جديدة', seconds=seconds)


def in_front():
    return APP in adb('shell', 'dumpsys activity activities | grep -m1 ResumedActivity', check=False)


def attempt(step):
    """Runs a step, up to three times. Now and then uiautomator keeps getting the page as it was before a change, although the
    screen shows the new one (seen in the picture of a failed run), and only a restart of the app helps."""
    for left in (2, 1, 0):
        try:
            return step()
        except AssertionError as e:
            if not left:
                raise
            print(f'{step.__name__}: {e}. Trying again.', flush=True)
            shot('failure')
            print_picture()
            adb('shell', 'am', 'force-stop', APP)
            launch()


def run(apk):
    # The emulator's own launcher can stop responding right after boot, and its dialog would cover the app.
    # Failures of the app itself are looked for in the log at the end.
    adb('shell', 'settings', 'put', 'global', 'hide_error_dialogs', '1')
    adb('install', apk)
    adb('logcat', '-c')
    launch(seconds=180)  # the emulator has only just booted
    shot('1-home')

    # The draft is saved when the app goes to the background, even though the editor is still open.
    def write_note():
        tap('ملاحظة جديدة')
        wait_for('إغلاق', seconds=30)  # the editor is open
        adb('shell', 'input', 'text', NOTE)
        wait_for(NOTE)  # typed keys can take a while to arrive on a slow emulator

    attempt(write_note)
    shot('2-editor')
    adb('shell', 'input', 'keyevent', 'HOME')
    time.sleep(3)
    adb('shell', 'am', 'force-stop', APP)
    launch()
    wait_for(NOTE)
    shot('3-note-kept')

    # A long press selects the note, and back clears the selection.
    def select():
        x, y = map(str, wait_for(NOTE))
        adb('shell', 'input', 'swipe', x, y, x, y, '1500')
        wait_for('إلغاء التحديد', seconds=30)
        shot('4-selected')
        back()
        wait_for('إلغاء التحديد', present=False, seconds=30)

    attempt(select)
    assert in_front(), 'back left the app instead of clearing the selection'

    # Back closes the settings dialog, then leaves the app.
    def settings():
        tap('القائمة')
        wait_for('الإعدادات', seconds=30)
        tap('الإعدادات')
        wait_for('تسجيل الدخول بحساب مايكروسوفت', seconds=30)
        shot('5-settings')
        back()
        wait_for('تسجيل الدخول بحساب مايكروسوفت', present=False, seconds=30)

    attempt(settings)
    assert in_front(), 'back left the app instead of closing the dialog'
    back()
    assert not in_front(), 'back on the home screen should leave the app'

    # The sign-in link returns to the app, which ignores one it did not ask for.
    adb('shell', 'am', 'start', '-W', '-a', 'android.intent.action.VIEW', '-c', 'android.intent.category.BROWSABLE',
        '-d', 'msal21cf10f9-cacd-4c41-aad1-da6b54245403://auth?code=x')
    wait_for(NOTE)
    assert in_front(), 'the sign-in link did not open the app'

    # Text shared from another app becomes a saved note, both while the app is open and when sharing starts it.
    for text, running in (('sharedwarm', True), ('sharedcold', False)):
        def share():
            if not running:
                adb('shell', 'am', 'force-stop', APP)
            adb('shell', 'am', 'start', '-W', '-a', 'android.intent.action.SEND', '-t', 'text/plain',
                '--es', 'android.intent.extra.TEXT', text, '-n', f'{APP}/.MainActivity')
            wait_for('إغلاق', seconds=30)  # it opens in the editor
            wait_for(text)

        attempt(share)
        shot(f'6-{text}')
    adb('shell', 'am', 'force-stop', APP)
    launch()
    wait_for('sharedwarm')
    wait_for('sharedcold')

    # A tap on an address in a note hands it to the browser. It is long enough to reach the middle of the page.
    link = 'https://example.com/an-address-as-wide-as-the-page'

    def share_link():
        adb('shell', 'am', 'start', '-W', '-a', 'android.intent.action.SEND', '-t', 'text/plain',
            '--es', 'android.intent.extra.TEXT', link, '-n', f'{APP}/.MainActivity')
        wait_for('إغلاق', seconds=30)
        wait_for(link)

    attempt(share_link)
    x, y = [at for t, at in screen() if link in t][-1]  # the text area, after the card behind it, and taller than its two lines
    adb('shell', 'input', 'tap', str(x), str(y - 80))  # the first line
    for _ in range(20):
        opened = re.search(r'START .*act=android\.intent\.action\.VIEW .*dat=https://example\.com', adb('logcat', '-d'))
        if opened:
            break
        time.sleep(1)
    shot('7-link')
    assert opened, 'a tap on a link did not open it'

    # The card of a link shows the page's own title.
    adb('shell', 'am', 'force-stop', APP)
    page = 'https://github.com/mabdulwahed/Notati'

    def share_page():
        adb('shell', 'am', 'start', '-W', '-a', 'android.intent.action.SEND', '-t', 'text/plain',
            '--es', 'android.intent.extra.TEXT', page, '--es', 'android.intent.extra.SUBJECT', 'withcard', '-n', f'{APP}/.MainActivity')
        wait_for('withcard', seconds=30)
        wait_for('GitHub - ', seconds=30)

    attempt(share_page)
    shot('8-link-card')
    log = adb('logcat', '-d')
    assert f'Process: {APP}' not in log, 'the app crashed'
    assert f'ANR in {APP}' not in log, 'the app stopped responding'


def print_picture():
    """The failure picture in the job log, for those who can't download the artifact."""
    with open(f'{OUT}/failure.png', 'rb') as f:
        print('PICTURE', base64.b64encode(f.read()).decode(), flush=True)


os.makedirs(OUT, exist_ok=True)
try:
    run(sys.argv[1])
    print('smoke test passed')
except BaseException:
    shot('failure')
    # Also in the job log, so a failure can be read without downloading the artifact.
    print(adb('shell', 'uiautomator dump /sdcard/ui.xml 2>&1; dumpsys window | grep -E "mCurrentFocus|mFocusedApp"', check=False))
    print('On screen:', re.findall(r'(?:text|content-desc)="([^"]+)"', adb('exec-out', 'cat', '/sdcard/ui.xml', check=False)))
    log = adb('logcat', '-d', check=False).splitlines()
    print('\n'.join([l for l in log if re.search(r'ANR in|FATAL|Capacitor|\[INFO:CONSOLE|has died', l)][-60:]))
    print_picture()
    raise
finally:
    with open(f'{OUT}/logcat.txt', 'w') as f:
        f.write(adb('logcat', '-d', check=False))
