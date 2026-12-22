package io.github.mabdulwahed.notati;

import android.view.HapticFeedbackConstants;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

/** The short vibration of Android's own long press. It follows the phone's setting for touch vibration. */
@CapacitorPlugin(name = "Touch")
public class TouchPlugin extends Plugin {

    @PluginMethod
    public void longPress(PluginCall call) {
        getActivity().runOnUiThread(() -> {
            getBridge().getWebView().performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            call.resolve();
        });
    }
}
