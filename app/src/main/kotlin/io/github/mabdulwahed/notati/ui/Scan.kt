package io.github.mabdulwahed.notati.ui

import android.app.Activity
import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts.StartIntentSenderForResult
import androidx.compose.runtime.*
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
        fun failed(e: Exception) { Log.w("Scan", "no scanner", e); activity.toast(R.string.scan_failed) }
        val options = GmsDocumentScannerOptions.Builder().setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL).setGalleryImportAllowed(true).setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_PDF).build()
        try {
            GmsDocumentScanning.getClient(options).getStartScanIntent(activity)
                .addOnSuccessListener { launcher.launch(IntentSenderRequest.Builder(it).build()) }
                .addOnFailureListener(::failed)
        } catch (e: Exception) { failed(e) } // a phone without Google's services
    }
}
