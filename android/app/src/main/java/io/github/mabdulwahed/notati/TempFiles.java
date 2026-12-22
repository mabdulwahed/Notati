package io.github.mabdulwahed.notati;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.function.BooleanSupplier;
import java.util.function.LongConsumer;

/**
 * Large files opened from OneDrive, one folder each: root/id/name. They are written to disk piece by piece, and a file that
 * is not complete is called name.part, so that a stopped download can continue.
 */
final class TempFiles {

    static final class NoSpace extends IOException {}

    static final class Cancelled extends IOException {}

    private static final long SPARE = 200L * 1024 * 1024; // left free for the phone

    private final File root;

    TempFiles(File root) {
        this.root = root;
    }

    /** The complete file, or null. Finding it counts as using it. */
    File find(String id, String name, long size) {
        File file = new File(new File(root, id), name);
        if (!file.isFile() || file.length() != size) return null;
        file.getParentFile().setLastModified(System.currentTimeMillis());
        return file;
    }

    File download(String id, String name, long size, String url, LongConsumer progress, BooleanSupplier cancelled) throws IOException {
        File done = find(id, name, size);
        if (done != null) return done;
        clean(0, id); // only one large file is kept
        File folder = new File(root, id);
        if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("No folder for the file");
        folder.setLastModified(System.currentTimeMillis());
        File part = new File(folder, name + ".part");
        if (part.length() > size) part.delete();
        if (folder.getUsableSpace() < size - part.length() + SPARE) throw new NoSpace();
        if (part.length() < size) fetch(url, part, size, progress, cancelled);
        if (part.length() != size) throw new IOException("Expected " + size + " bytes, got " + part.length());
        File file = new File(folder, name);
        if (!part.renameTo(file)) throw new IOException("Could not name the file");
        return file;
    }

    private void fetch(String url, File part, long size, LongConsumer progress, BooleanSupplier cancelled) throws IOException {
        long have = part.length();
        HttpURLConnection http = (HttpURLConnection) new URL(url).openConnection();
        http.setConnectTimeout(30_000);
        http.setReadTimeout(60_000);
        http.setRequestProperty("Accept-Encoding", "identity");
        if (have > 0) http.setRequestProperty("Range", "bytes=" + have + "-");
        try {
            int status = http.getResponseCode();
            if (status != 200 && status != 206) throw new IOException("Download refused: " + status);
            if (status == 200) have = 0; // the whole file is coming, not the rest of it
            try (InputStream in = http.getInputStream(); OutputStream out = new FileOutputStream(part, have > 0)) {
                byte[] buffer = new byte[128 * 1024];
                long told = 0;
                for (int n; (n = in.read(buffer)) > 0; ) {
                    if (cancelled.getAsBoolean()) throw new Cancelled();
                    out.write(buffer, 0, n);
                    have += n;
                    if (have > size) throw new IOException("More data than expected");
                    long now = System.nanoTime();
                    if (now - told > 250_000_000L) {
                        told = now;
                        progress.accept(have);
                    }
                }
            }
        } finally {
            http.disconnect();
        }
    }

    /** Deletes files not used for `age` milliseconds, except those of `keep`. */
    void clean(long age, String keep) {
        File[] folders = root.listFiles();
        if (folders == null) return;
        long limit = System.currentTimeMillis() - age;
        for (File folder : folders) {
            if (folder.getName().equals(keep) || folder.lastModified() > limit) continue;
            File[] files = folder.listFiles();
            if (files != null) for (File file : files) file.delete();
            folder.delete();
        }
    }
}
