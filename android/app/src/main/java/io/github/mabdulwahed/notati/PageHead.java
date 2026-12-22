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

/** The first part of a web page, which holds its title and names its picture. Reads no more than it needs, whatever the address leads to. */
final class PageHead {

    private static final int MOST = 1024 * 1024;
    private static final int LARGEST_PICTURE = 6 * 1024 * 1024;
    private static final long TIME = 6_000_000_000L; // for the whole answer, however slowly it comes
    private static final Pattern CHARSET = Pattern.compile("charset\\s*=\\s*[\"']?([\\w-]+)", Pattern.CASE_INSENSITIVE);

    /** The address after any redirects. */
    final String url;
    final String html;

    private PageHead(String url, String html) {
        this.url = url;
        this.html = html;
    }

    /** Null when the address does not give a web page. Throws when it may give one another time. */
    static PageHead read(String url) throws IOException {
        HttpURLConnection http = open(url, "text/html");
        try {
            String type = http.getContentType();
            if (!found(http) || type == null || !type.contains("html")) return null;
            byte[] bytes = body(http, MOST);
            Charset charset = charset(type);
            if (charset == null) charset = charset(new String(bytes, 0, Math.min(bytes.length, 2048), StandardCharsets.ISO_8859_1));
            return new PageHead(http.getURL().toString(), new String(bytes, charset == null ? StandardCharsets.UTF_8 : charset));
        } finally {
            http.disconnect();
        }
    }

    /** The bytes of a picture, or null when there is none or it is too large. */
    static byte[] picture(String url) throws IOException {
        HttpURLConnection http = open(url, "image/*");
        try {
            if (!found(http) || http.getContentLength() > LARGEST_PICTURE) return null;
            byte[] bytes = body(http, LARGEST_PICTURE + 1);
            return bytes.length > LARGEST_PICTURE ? null : bytes;
        } finally {
            http.disconnect();
        }
    }

    /** Connects over https only, which is all Android allows here. Java itself does not follow a redirect from one scheme to the other. */
    private static HttpURLConnection open(String url, String accept) throws IOException {
        URL at = new URL(url);
        for (int hops = 0; hops < 6; hops++) {
            if (at.getProtocol().equals("http")) at = new URL("https", at.getHost(), at.getFile());
            if (!at.getProtocol().equals("https")) throw new IOException("Not a web address");
            HttpURLConnection http = (HttpURLConnection) at.openConnection();
            http.setInstanceFollowRedirects(false);
            http.setConnectTimeout(4000);
            http.setReadTimeout(3000);
            http.setRequestProperty("Accept", accept);
            http.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) Notati");
            int status = http.getResponseCode();
            String next = http.getHeaderField("Location");
            if (status < 300 || status > 399 || next == null) return http;
            http.disconnect();
            at = new URL(at, next);
        }
        throw new IOException("Too many redirects");
    }

    private static boolean found(HttpURLConnection http) throws IOException {
        int status = http.getResponseCode();
        if (status == 200) return true;
        if (status == 404 || status == 410) return false;
        throw new IOException("Status " + status);
    }

    private static byte[] body(HttpURLConnection http, int most) throws IOException {
        long start = System.nanoTime();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (InputStream in = http.getInputStream()) {
            byte[] buffer = new byte[16 * 1024];
            for (int n; bytes.size() < most && System.nanoTime() - start < TIME && (n = in.read(buffer)) > 0; ) bytes.write(buffer, 0, n);
        }
        return bytes.toByteArray();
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
