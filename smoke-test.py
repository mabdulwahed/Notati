"""Drives the app through adb: python3 smoke-test.py <apk>. Screenshots and the log go to smoke-test/."""
import base64
import json
import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
import zipfile

APP = 'io.github.mabdulwahed.notati'
OUT = 'smoke-test'


def adb(*args, check=True):
    return subprocess.run(['adb', *args], check=check, capture_output=True, text=True).stdout


def shot(name):
    with open(f'{OUT}/{name}.png', 'wb') as f:
        subprocess.run(['adb', 'exec-out', 'screencap', '-p'], check=True, stdout=f)


def screen():
    """The elements on screen as (text and description, bounds) pairs."""
    # A dump that fails leaves the file of the one before it, which shows another page.
    adb('shell', 'rm', '-f', '/sdcard/ui.xml')
    said = subprocess.run(['adb', 'shell', 'uiautomator', 'dump', '/sdcard/ui.xml'], capture_output=True, text=True)
    if 'ERROR' in said.stdout + said.stderr:
        print('uiautomator:', (said.stdout + said.stderr).strip(), flush=True)
    try:
        root = ET.fromstring(adb('exec-out', 'cat', '/sdcard/ui.xml', check=False))
    except ET.ParseError:
        return []
    return [(f"{n.get('text', '')}\n{n.get('content-desc', '')}", tuple(map(int, re.findall(r'\d+', n.get('bounds'))))) for n in root.iter('node')]


def wait_for(text, seconds=40, first=False):
    end = time.time() + seconds
    while time.time() < end:
        items = screen()
        # The emulator's own launcher can stop responding right after boot. Only its dialog is dismissed: one about the app has to fail the test.
        if any("Pixel Launcher isn't responding" in t for t, _ in items):
            x1, y1, x2, y2 = next(box for t, box in items if t.strip() == 'Wait')
            tap_at((x1 + x2) / 2, (y1 + y2) / 2)
            continue
        found = next((box for t, box in items if (t.startswith(text) if first else text in t)), None)
        if found:
            return found
        time.sleep(1)
    raise AssertionError(f'{text!r} did not appear')


def tap_at(x, y):
    adb('shell', 'input', 'tap', str(int(x)), str(int(y)))
    time.sleep(1)


def tap(text, seconds=40):
    x1, y1, x2, y2 = wait_for(text, seconds)
    tap_at((x1 + x2) / 2, (y1 + y2) / 2)


def tap_whole(text):
    """What says this and no more, where other things on screen start with the same word."""
    x1, y1, x2, y2 = next(box for t, box in screen() if t.strip() == text)
    tap_at((x1 + x2) / 2, (y1 + y2) / 2)


def scroll_to(text):
    """Moves the page up until the text shows, clear of the bottom edge."""
    for _ in range(12):
        if any(text in t and box[3] < 2200 for t, box in screen()):
            return
        adb('shell', 'input', 'swipe', '540', '1700', '540', '900', '300')
        time.sleep(1)


def tool(name):
    """One of the tools of a note, which are away until they are asked for."""
    for _ in range(40):
        items = [t for t, _ in screen()]
        if any(name in t for t in items):
            break
        if any('إظهار شريط الأدوات' in t for t in items):
            tap('إظهار شريط الأدوات')
        time.sleep(1)
    tap(name)


def tap_save():
    """The button of the window for shared things, whose title starts with the same word."""
    wait_for('حفظ في نوتاتي')
    tap_whole('حفظ')


def key(*names):
    for name in names:
        adb('shell', 'input', 'keyevent', name)
    time.sleep(.5)


def write(text):
    adb('shell', 'input', 'text', text.replace(' ', '%s'))
    time.sleep(.5)


def launch(seconds=60):
    adb('shell', 'am', 'start', '-W', '-n', f'{APP}/io.github.mabdulwahed.notati.MainActivity')
    wait_for('ملاحظة جديدة', seconds)


def backup():
    def note(id, title, body):
        return {'id': id, 'title': title, 'body': body, 'text': title, 'folderId': None, 'color': 'default', 'pinned': False, 'archived': False,
                'trashed': False, 'labels': [], 'attachments': [], 'createdAt': '2026-12-24T10:00:00.000Z', 'updatedAt': '2026-12-24T10:00:00.000Z'}
    notes = [note('n1', 'frombackup', '<p dir="auto">نص <strong>عريض</strong></p>')]
    with zipfile.ZipFile(f'{OUT}/notati-backup.zip', 'w') as z:
        z.writestr('notati.json', json.dumps({'app': 'notati', 'format': 1, 'notes': notes, 'folders': [], 'labels': []}))


def run(apk):
    adb('shell', 'settings', 'put', 'global', 'hide_error_dialogs', '1')
    adb('install', apk)
    adb('logcat', '-c')
    launch(180)  # the emulator has only just booted
    shot('1-folders')
    tap('كل الملاحظات')
    tap('جرّب المحرر')
    wait_for('آخر تعديل')
    shot('2-sample')
    key('BACK', 'BACK')

    # A folder, and in it a note with a title and tasks.
    tap('مجلد جديد')
    time.sleep(2)
    write('smokefolder')
    key('ENTER')
    tap('smokefolder')
    tap('ملاحظة جديدة')
    tap('إظهار شريط الأدوات')
    time.sleep(2)
    write('smoketest')
    key('ENTER')
    tap('قائمة مهام')
    write('one')
    key('ENTER')
    write('two')
    key('ENTER', 'DEL')  # an empty task becomes a plain line
    write('after')
    x1, y1, x2, y2 = wait_for('one\ntwo\nafter')
    shot('3-tasks')
    density = int(re.findall(r'\d+', adb('shell', 'wm', 'density'))[-1]) / 160
    tap_at(x1 + 14 * density, y1 + (y2 - y1) / 6)  # English starts from the left, and so does its box
    wait_for('two\none\nafter')  # a finished task goes last
    shot('4-done')
    tool('التنسيق')
    wait_for('عنوان كبير')
    shot('5-format')

    # It is saved when the app goes to the background, though the note is still open.
    key('HOME')
    time.sleep(2)
    adb('shell', 'am', 'force-stop', APP)
    launch()
    tap('smokefolder')
    tap('smoketest')
    wait_for('two\none\nafter')
    shot('6-kept')
    key('BACK')

    # A push to the side archives it, and that can be undone.
    x1, y1, x2, y2 = wait_for('smoketest')
    width = int(re.findall(r'\d+', adb('shell', 'wm', 'size'))[-2])
    adb('shell', 'input', 'swipe', str(int(width * .8)), str((y1 + y2) // 2), str(int(width * .1)), str((y1 + y2) // 2), '300')
    tap('تراجع')
    wait_for('smoketest')
    shot('7-undone')
    key('BACK')

    # The other font, then backups, which go through the phone's file picker.
    tap('الإعدادات')
    scroll_to('خط الجهاز')
    tap('خط الجهاز')
    tap('Inter + IBM Plex Sans Arabic')
    shot('8-font')
    scroll_to('حفظ نسخة احتياطية')
    time.sleep(1)
    tap('حفظ نسخة احتياطية')
    time.sleep(3)
    shot('9-save')
    x1, y1, x2, y2 = next(box for t, box in screen() if t.split('\n')[0].lower() == 'save')
    tap_at((x1 + x2) / 2, (y1 + y2) / 2)
    wait_for('حُفظت النسخة الاحتياطية')
    tap('حسناً')
    backup()
    adb('push', f'{OUT}/notati-backup.zip', '/sdcard/Download/notati-backup.zip')
    scroll_to('فتح نسخة احتياطية')
    tap('فتح نسخة احتياطية')
    time.sleep(3)
    shot('10-picker')
    try:
        wait_for('notati-backup.zip', seconds=15)
    except AssertionError:
        tap('Show roots')
        tap('Downloads')
    x1, y1, x2, y2 = wait_for('notati-backup.zip', first=True)  # not the button that previews it
    tap_at((x1 + x2) / 2, (y1 + y2) / 2)
    wait_for('ملاحظات أُضيفت: 1')
    shot('10-backup')
    tap('حسناً')
    key('BACK')  # from the settings
    tap('كل الملاحظات')
    wait_for('frombackup')

    # What another app shares is saved from a window over it.
    adb('shell', 'am', 'start', '-W', '-a', 'android.intent.action.SEND', '-t', 'text/plain', '--es', 'android.intent.extra.SUBJECT', 'sharedpage',
        '--es', 'android.intent.extra.TEXT', 'https://example.com', '-n', f'{APP}/io.github.mabdulwahed.notati.ShareActivity')
    wait_for('حفظ في نوتاتي')
    tap('smokefolder')
    shot('11-share')
    tap_save()
    launch()
    wait_for('sharedpage')
    # The words of a post, from what X gives without signing in. This is no part of the test either, as X may refuse.
    adb('shell', 'am', 'start', '-W', '-a', 'android.intent.action.SEND', '-t', 'text/plain', '--es', 'android.intent.extra.TEXT', 'https://x.com/jack/status/20',
        '-n', f'{APP}/io.github.mabdulwahed.notati.ShareActivity')
    time.sleep(12)
    shot('11-share-post')
    print('a post is called', [t.strip() for t, _ in screen() if 'twttr' in t or '@jack' in t], flush=True)
    key('BACK')
    launch()

    # The page's own title, read from the web. The network is no part of the test.
    try:
        wait_for('Example Domain', seconds=20)
        print('the link has a preview')
    except AssertionError as e:
        print('no preview of the link:', e)
    shot('12-link')

    # The phone on its side, with the notes in a grid.
    tap('عرض شبكي')
    adb('shell', 'settings', 'put', 'system', 'accelerometer_rotation', '0')
    adb('shell', 'settings', 'put', 'system', 'user_rotation', '1')
    time.sleep(3)
    shot('13-side')
    adb('shell', 'input', 'swipe', '1200', '900', '1200', '300', '600')
    time.sleep(1)
    shot('13-side-scrolled')
    adb('shell', 'settings', 'put', 'system', 'user_rotation', '0')
    time.sleep(3)

    # Google's scanner. An emulator may not have it, but the app has to get as far as asking for it.
    tap('ملاحظة جديدة')
    tool('إرفاق')
    tap('مسح')
    time.sleep(8)
    shot('14-scan')
    said = [l for l in adb('logcat', '-d').splitlines() if re.search(r' Scan *:|ComponentDiscovery|documentscan', l, re.I)]
    print('the scanner:', *said[:25], sep='\n', flush=True)
    assert not any(re.search('NullPointer|Instantiation|NoSuchMethod|InvalidRegistrar|Could not', l) for l in said), 'the scanner is broken in the release build'
    for _ in range(4):
        if any('ملاحظة جديدة' in t for t, _ in screen()):
            break
        key('BACK')

    # The camera app opens for the note, and its picture comes back to it. Not every emulator has a camera.
    tap('ملاحظة جديدة')
    tool('إرفاق')
    tap('كاميرا')
    time.sleep(5)
    shot('14-camera')
    try:
        for name in ('NEXT', 'While using the app'):  # what a camera app asks at first
            if any(name in t for t, _ in screen()):
                tap(name)
        key('KEYCODE_CAMERA')
        tap('Done', seconds=20)
        wait_for('الكلمات', seconds=20)
        print('a picture came from the camera')
    except AssertionError as e:
        print('no picture from the camera:', e)
    time.sleep(2)
    shot('14-taken')

    # A voice recording, made and played. The emulator's microphone hears nothing, which makes a file all the same.
    tool('إرفاق')
    tap('تسجيل')
    tap('While using the app')
    wait_for('يجري التسجيل')
    key('KEYCODE_POWER')  # it goes on while the screen is off
    time.sleep(4)
    key('KEYCODE_WAKEUP')
    adb('shell', 'wm', 'dismiss-keyguard')
    time.sleep(2)
    tap_whole('حفظ')
    tap('تشغيل')
    wait_for('موضع التشغيل')
    shot('14-recording')

    # One that is cut off, as when Android closes the app, is in its note at the next start, and can be played.
    key('BACK')
    tap('ملاحظة جديدة')
    time.sleep(2)
    write('cutoff')
    tool('إرفاق')
    tap('تسجيل')
    wait_for('يجري التسجيل')
    time.sleep(6)
    adb('shell', 'am', 'force-stop', APP)
    launch()
    for _ in range(4):
        if any('كل الملاحظات' in t for t, _ in screen()):
            break
        key('BACK')
    tap('كل الملاحظات')
    tap('cutoff')
    tap('تشغيل')
    wait_for('موضع التشغيل')
    shot('14-recording-cut-off')

    # A drawing, opened as if a pen were pulled out of the phone, and drawn with a finger.
    adb('shell', 'am', 'broadcast', '-a', 'com.samsung.pen.INSERT', '--ez', 'penInsert', 'false')
    wait_for('ممحاة')
    if any('ارسم بالقلم' in t for t, _ in screen()):
        tap('الرسم بالإصبع')
    for line in ((200, 700, 850, 900), (850, 700, 200, 900)):
        adb('shell', 'input', 'swipe', *map(str, line), '400')
    shot('14-drawing')
    tap('تم')
    wait_for('الكلمات')
    time.sleep(2)
    shot('14-drawn')

    # In a note of its own, a pen on the drawing goes on with it, where Android would write letters in the note.
    key('BACK')
    tap('ملاحظة جديدة')
    tool('إرفاق')
    tap('رسم')
    wait_for('ممحاة')
    for line in ((200, 700, 850, 1000), (850, 700, 200, 1000)):
        adb('shell', 'input', 'swipe', *map(str, line), '400')
    tap('تم')
    wait_for('الكلمات: 0')
    time.sleep(2)
    shot('14-drawn-alone')
    adb('shell', 'input', 'stylus', 'swipe', '400', '760', '700', '840', '300')
    wait_for('ممحاة')
    tap('تم')
    wait_for('الكلمات: 0')

    # Sharing a note makes a PDF of it.
    tap('مشاركة')
    wait_for('.pdf')
    shot('14-share-pdf')
    key('BACK')

    # The page of all files, and the app in English.
    for _ in range(5):
        if any('الإعدادات' in t for t, _ in screen()):
            break
        key('BACK')
    tap('الإعدادات')
    # Not signed in here, so only that the page offers it, and that Microsoft's page can come back to the app.
    wait_for('تسجيل الدخول بحساب Microsoft')
    key('HOME')
    adb('shell', 'am', 'start', '-a', 'android.intent.action.VIEW', '-c', 'android.intent.category.BROWSABLE', '-d', 'msal21cf10f9-cacd-4c41-aad1-da6b54245403://auth?error=access_denied')
    wait_for('تسجيل الدخول بحساب Microsoft')
    tap('English')
    wait_for('Appearance')
    shot('15-english')
    tap('Notati')
    wait_for('My folders')
    tap('Settings')
    tap('العربية')
    wait_for('المظهر')

    # A note made into a PDF, shared back into the app, and found by a word that only the PDF has.
    key('BACK')
    tap('ملاحظة جديدة')
    write('zebra')
    key('ENTER')
    write('offer giraffe')
    tap('خيارات الملاحظة')  # while writing, undo and redo are in the place of its button
    tap('مشاركة')
    tap('Notati')
    tap_save()
    time.sleep(2)
    for _ in range(4):
        if any('بحث في الملاحظات' in t for t, _ in screen()):
            break
        key('BACK')
    tap('بحث في الملاحظات')
    write('giraffe')
    wait_for('صفحة 1')
    shot('16-search-pdf')

    # The buttons for the home screen
    key('HOME')
    adb('shell', 'am', 'start', '-n', f'{APP}/io.github.mabdulwahed.notati.MainActivity', '-a', f'{APP}.DRAW')
    wait_for('ممحاة')
    tap('تم')
    key('BACK')

    # A table, written in cell after cell
    tap('ملاحظة جديدة')
    tool('التنسيق')
    tap('جدول')
    wait_for('الخلية التالية')
    write('alpha')
    tap('الخلية التالية')
    write('beta')
    shot('16-table')
    tap('إنهاء الكتابة في الجدول')
    wait_for('الكلمات: 2')
    key('BACK')
    tap('كل الملاحظات')
    wait_for('alpha · beta')
    key('BACK')

    # A reminder for tomorrow morning, heard once the clock is moved there, if the emulator allows that
    tap('ملاحظة جديدة')
    write('callback')
    tap('تذكير')
    tap('غداً صباحاً')
    wait_for('Allow')
    tap_whole('Allow')
    wait_for('غداً 9:00')
    shot('16-reminder')
    key('BACK')
    assert APP in ''.join(re.findall(r'RTC_WAKEUP.*', adb('shell', 'dumpsys', 'alarm'))), 'no alarm is set'
    key('HOME')
    now = int(adb('shell', 'date', '+%s'))
    adb('shell', 'cmd', 'alarm', 'set-time', str((now + 24 * 3600) * 1000), check=False)
    if int(adb('shell', 'date', '+%s')) - now > 3600:
        adb('shell', 'cmd', 'statusbar', 'expand-notifications')
        wait_for('callback', 60)
        shot('16-reminder-rang')
        adb('shell', 'cmd', 'statusbar', 'collapse')
        print('the reminder rang')
    else:
        print('the clock of this emulator does not move')
    adb('shell', 'am', 'start', '-W', '-n', f'{APP}/io.github.mabdulwahed.notati.MainActivity')
    # It comes back to the note, and the first press may only close the keyboard.
    for _ in range(4):
        time.sleep(2)
        if any('ملاحظة جديدة' in t for t, _ in screen()):
            break
        key('BACK')
    wait_for('التذكيرات')

    # The lock, with the code of the phone in place of a finger
    adb('shell', 'locksettings', 'set-pin', '1234')
    tap('الإعدادات')

    # Another icon for the home screen, and the first one again. The app stays open, and the phone finds it by its new icon.
    for number, name in ((13, 'Icon13'), (8, 'MainActivity')):
        scroll_to('أيقونة التطبيق')
        tap('أيقونة التطبيق')
        tap(f'أيقونة {number}')
        time.sleep(3)
        wait_for('أيقونة التطبيق')
        found = adb('shell', 'cmd', 'package', 'resolve-activity', '--brief', '-a', 'android.intent.action.MAIN', '-c', 'android.intent.category.LAUNCHER', APP)
        assert found.strip().endswith(f'.{name}'), found
        key('HOME')
        time.sleep(2)
        shot(f'16-icon-{number}')
        adb('shell', 'monkey', '-p', APP, '-c', 'android.intent.category.LAUNCHER', '1')
        wait_for('أيقونة التطبيق')

    scroll_to('قفل التطبيق')
    tap('قفل التطبيق')
    time.sleep(3)
    shot('17-ask')
    write('1234')
    key('ENTER')
    time.sleep(2)
    adb('shell', 'am', 'force-stop', APP)
    adb('shell', 'am', 'start', '-W', '-n', f'{APP}/io.github.mabdulwahed.notati.MainActivity')
    time.sleep(3)
    shot('18-locked')
    # The phone's own window for the code is over the page. The first press may only close the keyboard.
    for _ in range(4):
        if any('فتح القفل' in t for t, _ in screen()):
            break
        key('BACK')
    tap('فتح القفل')
    time.sleep(3)
    write('1234')
    key('ENTER')
    wait_for('مجلداتي')
    adb('shell', 'locksettings', 'clear', '--old', '1234')

    log = adb('logcat', '-d')
    assert f'Process: {APP}' not in log, 'the app crashed'
    assert f'ANR in {APP}' not in log, 'the app stopped responding'


os.makedirs(OUT, exist_ok=True)
try:
    run(sys.argv[1])
    print('smoke test passed')
except BaseException:
    shot('failure')
    print('On screen:', [t for t, _ in screen() if t.strip()])
    log = adb('logcat', '-d', check=False).splitlines()
    print('\n'.join([l for l in log if re.search(r'ANR in|FATAL|AndroidRuntime|has died', l)][-60:]))
    # The picture in the job log too, for those who can't download the artifact.
    with open(f'{OUT}/failure.png', 'rb') as f:
        print('PICTURE', base64.b64encode(f.read()).decode(), flush=True)
    raise
finally:
    with open(f'{OUT}/logcat.txt', 'w') as f:
        f.write(adb('logcat', '-d', check=False))
