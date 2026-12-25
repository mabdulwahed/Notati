package io.github.mabdulwahed.notati.ui

import android.app.Activity
import android.content.Context
import android.net.Uri
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts.StartIntentSenderForResult
import androidx.compose.runtime.*
import com.google.mlkit.common.MlKitException
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import io.github.mabdulwahed.notati.R

/**
 * Google's own page for scanning paper: it finds the edges, straightens the page and makes a PDF. It is a part of Google Play services,
 * which has the camera, so nothing is asked for here. The phone downloads it when it is first used.
 */
@Composable
fun rememberScanner(onScanned: (Uri) -> Unit): () -> Unit {
    val activity = LocalActivity.current ?: return {}
    val launcher = rememberLauncherForActivityResult(StartIntentSenderForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) GmsDocumentScanningResult.fromActivityResultIntent(result.data)?.pdf?.uri?.let(onScanned) ?: activity.toast(R.string.scan_failed)
    }
    return {
        fun failed(e: Exception) { Log.w("Scan", "no scanner", e); activity.say(e) }
        val options = GmsDocumentScannerOptions.Builder().setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL).setGalleryImportAllowed(true).setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_PDF).build()
        try {
            GmsDocumentScanning.getClient(options).getStartScanIntent(activity)
                .addOnSuccessListener { launcher.launch(IntentSenderRequest.Builder(it).build()) }
                .addOnFailureListener(::failed)
        } catch (e: Exception) { failed(e) } // a phone without Google's services
    }
}

/** Says what stopped it, with the number or name of the error, so that it can be found from a picture of the screen. */
private fun Context.say(e: Exception) {
    val code = (e as? MlKitException)?.errorCode
    val away = code == MlKitException.UNAVAILABLE || code == MlKitException.NETWORK_ISSUE
    Toast.makeText(this, getString(if (away) R.string.scan_away else R.string.scan_failed) + " (${code ?: e.javaClass.simpleName})", Toast.LENGTH_LONG).show()
}
