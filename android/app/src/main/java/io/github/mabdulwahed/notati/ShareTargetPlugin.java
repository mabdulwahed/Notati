package io.github.mabdulwahed.notati;

import android.content.ClipData;
import android.content.ContentResolver;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Logger;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.LinkedHashSet;
import java.util.Set;

/** Receives text and files shared from other apps. The page calls take() at start and after each "shared" event. */
@CapacitorPlugin(name = "ShareTarget")
public class ShareTargetPlugin extends Plugin {

    private Intent waiting;

    @Override
    public void load() {
        receive(getActivity().getIntent());
    }

    @Override
    protected void handleOnNewIntent(Intent intent) {
        super.handleOnNewIntent(intent);
        if (receive(intent)) notifyListeners("shared", new JSObject());
    }

    private synchronized boolean receive(Intent intent) {
        if (intent == null) return false;
        String action = intent.getAction();
        if (!Intent.ACTION_SEND.equals(action) && !Intent.ACTION_SEND_MULTIPLE.equals(action)) return false;
        // Reopening the app from the recent apps list repeats the intent that first started it.
        if ((intent.getFlags() & Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0) return false;
        waiting = intent;
        return true;
    }

    private synchronized Intent next() {
        Intent intent = waiting;
        waiting = null;
        // So a restart of the activity does not deliver it again.
        if (intent != null) getActivity().setIntent(new Intent(getContext(), MainActivity.class));
        return intent;
    }

    /** Resolves with { title, text, files: [{ path, name, mime }], failed }, or nothing when nothing is waiting. */
    @PluginMethod
    public void take(PluginCall call) {
        Intent intent = next();
        if (intent == null) {
            call.resolve();
            return;
        }
        JSArray files = new JSArray();
        int failed = 0;
        clear(folder());
        int index = 0;
        CharSequence text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT);
        for (Uri uri : uris(intent, text != null)) {
            JSObject file = copy(uri, intent.getType(), index++);
            if (file == null) failed++;
            else files.put(file);
        }
        CharSequence title = intent.getCharSequenceExtra(Intent.EXTRA_SUBJECT);
        if (title == null || title.length() == 0) title = intent.getCharSequenceExtra(Intent.EXTRA_TITLE);
        JSObject result = new JSObject();
        result.put("title", title == null ? null : title.toString());
        result.put("text", text == null ? null : text.toString());
        result.put("files", files);
        result.put("failed", failed);
        call.resolve(result);
    }

    /** { url } gives { html }, the start of that web page, or nothing. The page itself can't read other sites. */
    @PluginMethod
    public void pageHead(PluginCall call) {
        new Thread(() -> {
            try {
                String html = PageHead.read(call.getString("url"));
                call.resolve(html == null ? new JSObject() : new JSObject().put("html", html));
            } catch (IOException | RuntimeException e) {
                call.reject("Could not read the page", e);
            }
        }).start();
    }

    /** Deletes the copies once the page has stored them. */
    @PluginMethod
    public void done(PluginCall call) {
        clear(folder());
        call.resolve();
    }

    @SuppressWarnings("deprecation") // the typed getters need Android 13
    private Set<Uri> uris(Intent intent, boolean hasText) {
        Set<Uri> found = new LinkedHashSet<>();
        if (Intent.ACTION_SEND_MULTIPLE.equals(intent.getAction())) {
            Iterable<Uri> list = intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
            if (list != null) for (Uri uri : list) found.add(uri);
        } else {
            Uri uri = intent.getParcelableExtra(Intent.EXTRA_STREAM);
            if (uri != null && !(hasText && isPreview(intent, uri))) found.add(uri);
        }
        // With text, a picture that is only in the clip data is a preview for the share sheet, such as a site's icon.
        ClipData clip = intent.getClipData();
        if (found.isEmpty() && !hasText && clip != null) {
            for (int i = 0; i < clip.getItemCount(); i++) if (clip.getItemAt(i).getUri() != null) found.add(clip.getItemAt(i).getUri());
        }
        return found;
    }

    /** Some browsers send the site's icon as a file too, although what they share is text. */
    private boolean isPreview(Intent intent, Uri uri) {
        if (intent.getType() == null || !intent.getType().startsWith("text/")) return false;
        try {
            String type = getContext().getContentResolver().getType(uri);
            return type != null && type.startsWith("image/");
        } catch (RuntimeException e) { // another app's provider can throw anything
            return false;
        }
    }

    private File folder() {
        return new File(getContext().getCacheDir(), "shared");
    }

    private void clear(File folder) {
        File[] files = folder.listFiles();
        if (files != null) for (File file : files) file.delete();
    }

    private JSObject copy(Uri uri, String intentType, int index) {
        // Only other apps' content: a file:// address or this app's own provider would expose this app's private files.
        if (uri == null || !ContentResolver.SCHEME_CONTENT.equals(uri.getScheme())) return null;
        if (uri.getAuthority() == null || uri.getAuthority().endsWith(getContext().getPackageName() + ".fileprovider")) return null;
        ContentResolver resolver = getContext().getContentResolver();
        File file = new File(folder(), String.valueOf(index));
        try {
            String name = null;
            try (Cursor cursor = resolver.query(uri, new String[] { OpenableColumns.DISPLAY_NAME }, null, null, null)) {
                if (cursor != null && cursor.moveToFirst()) name = cursor.getString(0);
            }
            folder().mkdirs();
            try (InputStream in = resolver.openInputStream(uri); OutputStream out = new FileOutputStream(file)) {
                if (in == null) return null;
                byte[] buffer = new byte[64 * 1024];
                for (int n; (n = in.read(buffer)) > 0; ) out.write(buffer, 0, n);
            }
            String type = resolver.getType(uri);
            JSObject result = new JSObject();
            result.put("path", file.getAbsolutePath());
            result.put("name", name == null ? "" : name);
            result.put("mime", type != null ? type : intentType);
            return result;
        } catch (IOException | RuntimeException e) { // another app's provider can throw anything
            Logger.error("Could not read a shared file", e);
            file.delete();
            return null;
        }
    }
}
