package io.github.mabdulwahed.notati;

import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import java.io.IOException;

/** Reads what a link's card shows. The app's own page can't read other sites. */
@CapacitorPlugin(name = "WebPage")
public class WebPagePlugin extends Plugin {

    private interface Work {
        JSObject run(String url) throws IOException;
    }

    /** { url } gives { html, url }, the start of that web page and its final address, or nothing when it is not a page. */
    @PluginMethod
    public void head(PluginCall call) {
        run(call, (url) -> {
            PageHead page = PageHead.read(url);
            return page == null ? new JSObject() : new JSObject().put("html", page.html).put("url", page.url);
        });
    }

    /** { url } gives { image }, a small picture as a data: address, or nothing. */
    @PluginMethod
    public void picture(PluginCall call) {
        run(call, (url) -> {
            byte[] bytes = PageHead.picture(url);
            String image = bytes == null ? null : Thumbnail.of(bytes);
            return image == null ? new JSObject() : new JSObject().put("image", image);
        });
    }

    private void run(PluginCall call, Work work) {
        new Thread(() -> {
            try {
                call.resolve(work.run(call.getString("url")));
            } catch (IOException | RuntimeException e) {
                call.reject("Could not read the page", e);
            }
        }).start();
    }
}
