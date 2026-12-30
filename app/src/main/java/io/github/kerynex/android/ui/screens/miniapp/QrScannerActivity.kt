package io.github.kerynex.android.ui.screens.miniapp

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import androidx.lifecycle.LifecycleOwner
import io.github.kerynex.android.R
import io.github.kerynex.android.ui.theme.KerynexTheme


class QrScannerActivity : AppCompatActivity() {

    companion object {
        const val RESULT_QR_DATA = "qr_data"
    }

    @ExperimentalGetImage
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            KerynexTheme {
                var scanning by remember { mutableStateOf(false) }
                var unavailable by remember { mutableStateOf(false) }
                val permission = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission()
                ) { granted ->
                    if (granted) scanning = true else finish()
                }
                if (scanning) {
                    CameraPreview(
                        owner = this,
                        onResult = { data ->
                            setResult(RESULT_OK, Intent().putExtra(RESULT_QR_DATA, data))
                            finish()
                        },
                        onUnavailable = {
                            scanning = false
                            unavailable = true
                        },
                        onClose = { finish() }
                    )
                } else {
                    ScanNotice(
                        unavailable = unavailable,
                        onStart = {
                            if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
                                PackageManager.PERMISSION_GRANTED
                            ) {
                                scanning = true
                            } else {
                                permission.launch(Manifest.permission.CAMERA)
                            }
                        },
                        onClose = { finish() }
                    )
                }
            }
        }
    }
}

@Composable
internal fun ScanNotice(unavailable: Boolean, onStart: () -> Unit, onClose: () -> Unit) {
    Surface(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically)
        ) {
            Text(stringResource(R.string.qr_title), style = MaterialTheme.typography.headlineSmall)
            Text(stringResource(R.string.qr_privacy))
            if (unavailable) {
                Text(stringResource(R.string.qr_unavailable), color = MaterialTheme.colorScheme.error)
            }
            Button(onClick = onStart, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.qr_start))
            }
            TextButton(onClick = onClose, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.cancel))
            }
        }
    }
}

@Composable
@ExperimentalGetImage
private fun CameraPreview(
    owner: LifecycleOwner,
    onResult: (String) -> Unit,
    onUnavailable: () -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val view = remember(context) { PreviewView(context) }
    var active by remember { mutableStateOf(true) }
    DisposableEffect(owner, view) {
        val executor = ContextCompat.getMainExecutor(context)
        val future = ProcessCameraProvider.getInstance(context)
        val preview = Preview.Builder().build().also { it.surfaceProvider = view.surfaceProvider }
        val analysis = ImageAnalysis.Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .build()
        var provider: ProcessCameraProvider? = null
        var scanner: BarcodeScanner? = null
        var disposed = false
        fun fail() {
            if (!disposed && active) {
                active = false
                onUnavailable()
            }
        }
        future.addListener({
            if (!disposed && active) {
                try {
                    val camera = future.get()
                    provider = camera
                    val reader = BarcodeScanning.getClient()
                    scanner = reader
                    // ML Kit processes frames asynchronously. Keep lifecycle and callbacks serialized.
                    analysis.setAnalyzer(executor) { frame ->
                        val image = frame.image
                        if (image == null || disposed || !active) {
                            frame.close()
                            return@setAnalyzer
                        }
                        try {
                            reader.process(InputImage.fromMediaImage(image, frame.imageInfo.rotationDegrees))
                                .addOnCompleteListener(executor) { task ->
                                    frame.close()
                                    if (disposed || !active) return@addOnCompleteListener
                                    if (!task.isSuccessful) {
                                        fail()
                                        return@addOnCompleteListener
                                    }
                                    val code = task.result.firstOrNull { it.format == Barcode.FORMAT_QR_CODE }
                                    code?.rawValue?.let {
                                        active = false
                                        onResult(it)
                                    }
                                }
                        } catch (_: RuntimeException) {
                            frame.close()
                            fail()
                        }
                    }
                    camera.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
                } catch (_: Exception) {
                    fail()
                }
            }
        }, executor)
        onDispose {
            disposed = true
            analysis.clearAnalyzer()
            provider?.unbind(preview, analysis)
            scanner?.close()
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        AndroidView(factory = { view }, modifier = Modifier.fillMaxSize())
        Box(Modifier.size(250.dp).border(2.dp, Color.White, RoundedCornerShape(16.dp)))
        IconButton(
            onClick = {
                active = false
                onClose()
            },
            modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(16.dp)
        ) {
            Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.cancel), tint = Color.White)
        }
    }
}
