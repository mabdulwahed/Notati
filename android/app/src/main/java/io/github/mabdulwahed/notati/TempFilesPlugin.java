package io.github.mabdulwahed.notati;

import android.net.Uri;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import java.io.File;
import java.io.IOException;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Keeps large OneDrive files in the app's cache only while they are in use, see TempFiles. */
@CapacitorPlugin(name = "TempFiles")
public class TempFilesPlugin extends Plugin {

    private static final long KEEP = 24 * 60 * 60 * 1000L;

    // One at a time, and apart from the thread that all plugin calls share.
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Set<String> cancelled = ConcurrentHashMap.newKeySet();
    private TempFiles files;

    @Override
    public void load() {
        files = new TempFiles(new File(getContext().getCacheDir(), "onedrive"));
        worker.execute(() -> files.clean(KEEP, null));
    }

    /** { id, name, size } gives { uri }, or nothing when the file is not here. */
    @PluginMethod
    public void find(PluginCall call) {
        File file = files.find(call.getString("id"), call.getString("name"), size(call));
        if (file == null) call.resolve();
        else call.resolve(new JSObject().put("uri", Uri.fromFile(file).toString()));
    }

    /** { id, name, size, url } gives { uri }. Sends "progress" events with { id, done }. */
    @PluginMethod
    public void download(PluginCall call) {
        String id = call.getString("id");
        cancelled.remove(id);
        worker.execute(() -> {
            try {
                File file = files.download(id, call.getString("name"), size(call), call.getString("url"),
                    (done) -> notifyListeners("progress", new JSObject().put("id", id).put("done", done)),
                    () -> cancelled.contains(id));
                call.resolve(new JSObject().put("uri", Uri.fromFile(file).toString()));
            } catch (TempFiles.NoSpace e) {
                call.reject("Not enough space", "NO_SPACE");
            } catch (TempFiles.Cancelled e) {
                call.reject("Cancelled", "CANCELLED");
            } catch (IOException | RuntimeException e) {
                call.reject("Download failed", "FAILED", e);
            }
        });
    }

    @PluginMethod
    public void cancel(PluginCall call) {
        cancelled.add(call.getString("id"));
        call.resolve();
    }

    @Override
    protected void handleOnDestroy() {
        worker.shutdown();
    }

    // A JSON number arrives as an Integer or a Long, depending on its size.
    private static long size(PluginCall call) {
        return call.getData().optLong("size");
    }
}
