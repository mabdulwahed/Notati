package io.github.mabdulwahed.notati;

import android.os.Bundle;
import androidx.activity.EdgeToEdge;
import com.getcapacitor.BridgeActivity;

public class MainActivity extends BridgeActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        registerPlugin(FileOpenerPlugin.class);
        registerPlugin(FileSaverPlugin.class);
        registerPlugin(ShareTargetPlugin.class);
        registerPlugin(TempFilesPlugin.class);
        registerPlugin(TouchPlugin.class);
        registerPlugin(WebPagePlugin.class);
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
    }
}
