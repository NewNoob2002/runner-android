package com.wycstudios.runner.android.ui.onboarding

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.wycstudios.runner.android.models.PairingLink
import com.wycstudios.runner.android.models.SecretRedactor
import com.wycstudios.runner.android.ui.components.RunnerCard
import com.wycstudios.runner.android.ui.components.RunnerIcons
import com.wycstudios.runner.android.ui.components.RunnerPrimaryButton
import com.wycstudios.runner.android.ui.components.RunnerSecondaryButton
import com.wycstudios.runner.android.ui.components.RunnerTopBar
import com.wycstudios.runner.android.ui.theme.RunnerThemeTokens
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

@Composable
fun QrScannerScreen(
    onBack: () -> Unit,
    onLinkParsed: (PairingLink) -> Unit,
) {
    val colors = RunnerThemeTokens.colors
    val context = LocalContext.current
    val hasCameraFeature = remember {
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
    }
    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var permissionRequested by remember { mutableStateOf(false) }
    var pasteText by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var cameraError by remember { mutableStateOf<String?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasPermission = granted
    }

    LaunchedEffect(hasCameraFeature) {
        if (hasCameraFeature && !hasPermission && !permissionRequested) {
            permissionRequested = true
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    fun submitRawLink(raw: String) {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) {
            errorMessage = "Paste a runner://pair link from Runner on your computer."
            return
        }
        PairingLink.parse(trimmed).fold(
            onSuccess = { link ->
                errorMessage = null
                onLinkParsed(link)
            },
            onFailure = { err ->
                errorMessage = SecretRedactor.redact(err.message ?: "Enter a valid runner://pair link.")
            },
        )
    }

    Column(modifier = Modifier.fillMaxSize()) {
        RunnerTopBar(
            title = "Pair a computer",
            onBack = onBack,
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (hasCameraFeature && hasPermission && cameraError == null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1.15f)
                        .clip(RoundedCornerShape(18.dp))
                        .background(colors.sidebar)
                        .border(1.dp, colors.lineStrong, RoundedCornerShape(18.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    CameraQrPreview(
                        onQrDecoded = { link ->
                            errorMessage = null
                            onLinkParsed(link)
                        },
                        onInvalidQr = { msg -> errorMessage = msg },
                        onCameraFailure = { msg -> cameraError = msg },
                    )
                    Box(
                        modifier = Modifier
                            .size(190.dp)
                            .border(2.dp, colors.accent, RoundedCornerShape(16.dp)),
                    )
                }
                Text(
                    text = "Point your camera at the QR code in Runner → Settings → Remote access.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.fg2,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                RunnerCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = RunnerIcons.QrCode,
                            contentDescription = null,
                            tint = colors.accent,
                            modifier = Modifier.size(30.dp),
                        )
                        Text(
                            text = when {
                                !hasCameraFeature -> "Camera unavailable"
                                cameraError != null -> "Camera preview unavailable"
                                else -> "Camera permission needed for QR scan"
                            },
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.fg,
                        )
                        Text(
                            text = cameraError
                                ?: "You can grant camera access or paste a runner://pair link directly below.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.fg2,
                            textAlign = TextAlign.Center,
                        )
                        if (hasCameraFeature && !hasPermission) {
                            RunnerSecondaryButton(
                                text = "Allow camera",
                                onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                            )
                        }
                    }
                }
            }

            RunnerCard {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Paste pairing link",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.fg,
                        )
                        Text(
                            text = "Paste from clipboard",
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.accent,
                            modifier = Modifier.clickable {
                                val clipped = ExternalLinks.readClipboardText(context)
                                if (clipped != null) {
                                    pasteText = clipped
                                    errorMessage = null
                                } else {
                                    errorMessage = "Clipboard is empty."
                                }
                            },
                        )
                    }

                    OutlinedTextField(
                        value = pasteText,
                        onValueChange = {
                            pasteText = it
                            errorMessage = null
                        },
                        placeholder = {
                            Text(
                                text = "runner://pair?v=1&fp=...",
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                color = colors.fg3,
                            )
                        },
                        textStyle = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = FontFamily.Monospace,
                            color = colors.fg,
                        ),
                        singleLine = false,
                        maxLines = 4,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { submitRawLink(pasteText) }),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = colors.accent,
                            unfocusedBorderColor = colors.lineStrong,
                            focusedContainerColor = colors.raised,
                            unfocusedContainerColor = colors.raised,
                            cursorColor = colors.accent,
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    if (errorMessage != null) {
                        Text(
                            text = errorMessage!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.danger,
                        )
                    }

                    RunnerPrimaryButton(
                        text = "Review link & fingerprint",
                        enabled = pasteText.isNotBlank(),
                        onClick = { submitRawLink(pasteText) },
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@Composable
private fun CameraQrPreview(
    onQrDecoded: (PairingLink) -> Unit,
    onInvalidQr: (String) -> Unit,
    onCameraFailure: (String) -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val executor = remember { Executors.newSingleThreadExecutor() }
    val delivered = remember { AtomicBoolean(false) }
    val disposed = remember { AtomicBoolean(false) }
    val boundProvider = remember { mutableStateOf<ProcessCameraProvider?>(null) }
    val boundPreview = remember { mutableStateOf<Preview?>(null) }
    val boundAnalysis = remember { mutableStateOf<ImageAnalysis?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            disposed.set(true)
            boundAnalysis.value?.clearAnalyzer()
            val useCases = listOfNotNull(boundPreview.value, boundAnalysis.value)
            if (useCases.isNotEmpty()) {
                runCatching { boundProvider.value?.unbind(*useCases.toTypedArray()) }
            }
            boundAnalysis.value = null
            boundPreview.value = null
            boundProvider.value = null
            executor.shutdownNow()
        }
    }

    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            val previewView = PreviewView(ctx).apply {
                scaleType = PreviewView.ScaleType.FILL_CENTER
            }
            val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
            cameraProviderFuture.addListener(
                {
                    if (disposed.get()) return@addListener
                    try {
                        val cameraProvider = cameraProviderFuture.get()
                        if (disposed.get()) return@addListener
                        val preview = Preview.Builder().build().also {
                            it.surfaceProvider = previewView.surfaceProvider
                        }
                        val analysis = ImageAnalysis.Builder()
                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                            .build()
                            .also { imageAnalysis ->
                                val reader = QRCodeReader()
                                val hints = mapOf(
                                    DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
                                )
                                imageAnalysis.setAnalyzer(executor) { imageProxy ->
                                    try {
                                        if (!disposed.get() && !delivered.get()) {
                                            val decoded = decodeQrFromImageProxy(imageProxy, reader, hints)
                                            if (decoded != null && !disposed.get()) {
                                                PairingLink.parse(decoded.trim()).fold(
                                                    onSuccess = { link ->
                                                        if (!disposed.get() && delivered.compareAndSet(false, true)) {
                                                            previewView.post {
                                                                if (!disposed.get()) onQrDecoded(link)
                                                            }
                                                        }
                                                    },
                                                    onFailure = { err ->
                                                        if (!disposed.get()) {
                                                            val redacted = SecretRedactor.redact(
                                                                err.message ?: "Not a valid Runner pairing QR code.",
                                                            )
                                                            previewView.post {
                                                                if (!disposed.get()) onInvalidQr(redacted)
                                                            }
                                                        }
                                                    },
                                                )
                                            }
                                        }
                                    } finally {
                                        imageProxy.close()
                                    }
                                }
                            }
                        if (disposed.get()) {
                            analysis.clearAnalyzer()
                            return@addListener
                        }
                        val selector = when {
                            cameraProvider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) ->
                                CameraSelector.DEFAULT_BACK_CAMERA
                            cameraProvider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) ->
                                CameraSelector.DEFAULT_FRONT_CAMERA
                            else -> CameraSelector.DEFAULT_BACK_CAMERA
                        }
                        cameraProvider.unbindAll()
                        cameraProvider.bindToLifecycle(
                            lifecycleOwner,
                            selector,
                            preview,
                            analysis,
                        )
                        boundProvider.value = cameraProvider
                        boundPreview.value = preview
                        boundAnalysis.value = analysis
                    } catch (err: Exception) {
                        if (!disposed.get()) {
                            previewView.post {
                                if (!disposed.get()) onCameraFailure(err.message ?: "Unable to open camera.")
                            }
                        }
                    }
                },
                ContextCompat.getMainExecutor(context),
            )
            previewView
        },
    )
}

private fun decodeQrFromImageProxy(
    image: ImageProxy,
    reader: QRCodeReader,
    hints: Map<DecodeHintType, Any>,
): String? {
    val yPlane = image.planes.firstOrNull() ?: return null
    val buffer = yPlane.buffer
    val data = ByteArray(buffer.remaining())
    buffer.get(data)
    val rowStride = yPlane.rowStride
    val width = image.width
    val height = image.height
    if (width <= 0 || height <= 0 || rowStride < width) return null
    val source = PlanarYUVLuminanceSource(
        data,
        rowStride,
        height,
        0,
        0,
        width,
        height,
        false,
    )
    val bitmap = BinaryBitmap(HybridBinarizer(source))
    return try {
        reader.decode(bitmap, hints).text
    } catch (_: Exception) {
        null
    } finally {
        reader.reset()
    }
}
