package io.github.mabdulwahed.notati;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The first part of a web page, which holds its title. Reads no more than it needs, whatever the address leads to. */
final class PageHead {

    private static final int MOST = 512 * 1024;
    private static final long TIME = 6_000_000_000L; // for the whole page, however slowly it comes
    private static final Pattern CHARSET = Pattern.compile("charset\\s*=\\s*[\"']?([\\w-]+)", Pattern.CASE_INSENSITIVE);

    private PageHead() {}

    /** The HTML, or null when the address does not give a web page. */
    static String read(String url) throws IOException {
        long start = System.nanoTime();
        HttpURLConnection http = (HttpURLConnection) new URL(url).openConnection();
        http.setConnectTimeout(4000);
        http.setReadTimeout(3000);
        http.setRequestProperty("Accept", "text/html");
        http.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) Notati");
        try {
            String type = http.getContentType();
            if (http.getResponseCode() != 200 || type == null || !type.contains("html")) return null;
            ByteArrayOutputStream page = new ByteArrayOutputStream();
            try (InputStream in = http.getInputStream()) {
                byte[] buffer = new byte[16 * 1024];
                for (int n; page.size() < MOST && System.nanoTime() - start < TIME && (n = in.read(buffer)) > 0; ) page.write(buffer, 0, n);
            }
            byte[] bytes = page.toByteArray();
            Charset charset = charset(type);
            if (charset == null) charset = charset(new String(bytes, 0, Math.min(bytes.length, 2048), StandardCharsets.ISO_8859_1));
            return new String(bytes, charset == null ? StandardCharsets.UTF_8 : charset);
        } finally {
            http.disconnect();
        }
    }

    private static Charset charset(String text) {
        Matcher found = CHARSET.matcher(text);
        try {
            return found.find() ? Charset.forName(found.group(1)) : null;
        } catch (IllegalArgumentException e) { // a name that Java does not know
            return null;
        }
    }
}
