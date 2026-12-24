# Native Android app

Notati in Kotlin, without a web page inside. For now a trial, installed beside the present app under its own id
(`io.github.mabdulwahed.notati.next`). It has no sync: its notes stay on the phone, and backups are the same files as the web version's.

- `text/`: the note as lines and styles, read from and written to the same HTML as the web editor. No Android in it.
- `editor/`: the view that shows a note and turns typing into edits. An Android `EditText`, for its keyboard and Arabic support.
- `data/`: the notes, folders and labels, kept in a Room database (its shape is in `app/schemas`), and backups.
- `ui/`: the screens, in Compose.

`./gradlew testDebugUnitTest lintDebug assembleRelease` builds it; pictures of the screens are left in `app/build/screens`.
`smoke-test.py` drives the installed app on an emulator, as CI does on Android 9 and 15.
