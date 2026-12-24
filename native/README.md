# Native Android app

Notati in Kotlin, without a web page inside. For now a trial of the editor, installed beside the present app under its own id
(`io.github.mabdulwahed.notati.next`). It has no sync: it opens a backup of Notati and keeps its own copy.

- `text/`: the note as lines and styles, read from and written to the same HTML as the web editor. No Android in it.
- `editor/`: the view that shows a note and turns typing into edits. An Android `EditText`, for its keyboard and Arabic support.
- `ui/`: the screens, in Compose.

`./gradlew testDebugUnitTest lintDebug assembleRelease` builds it; pictures of the screens are left in `app/build/screens`.
`smoke-test.py` drives the installed app on an emulator, as CI does on Android 9 and 15.
