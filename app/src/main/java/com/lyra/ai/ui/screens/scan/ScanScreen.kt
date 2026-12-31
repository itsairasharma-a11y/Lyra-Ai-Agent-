package com.lyra.ai.ui.screens.scan

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.lyra.ai.core.data.PreferencesRepository
import com.lyra.ai.core.llm.GeminiClient
import com.lyra.ai.core.security.ApiKeyStore
import com.lyra.ai.ui.components.GradientButton
import com.lyra.ai.ui.components.LyraLoadChip
import com.lyra.ai.ui.components.LyraTopBar
import com.lyra.ai.ui.components.NeumorphicCard
import com.lyra.ai.ui.components.RoundIconButton
import com.lyra.ai.ui.theme.LyraThemeTokens
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import kotlin.math.max

private enum class ScanMode(val label: String, val prompt: String) {
    OBJECT("Object", "Identify what is in this photo clearly and explain briefly in warm tone."),
    TEXT("Read Text", "Extract and transcribe all readable text from this photo cleanly."),
    TRANSLATE("Translate", "Read all text in this image and translate it into simple Hinglish/English.")
}

@Composable
fun ScanScreen(
    geminiClient: GeminiClient,
    apiKeyStore: ApiKeyStore,
    prefsRepo: PreferencesRepository,
    onOpenMenu: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val clipboard = LocalClipboardManager.current
    val palette = LyraThemeTokens.palette
    val scope = rememberCoroutineScope()

    var hasCamera by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var useFront by remember { mutableStateOf(false) }
    var selectedMode by remember { mutableStateOf(ScanMode.OBJECT) }
    var isAnalyzing by remember { mutableStateOf(false) }
    var resultText by remember { mutableStateOf<String?>(null) }
    var copiedResult by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    val previewView = remember(context) { PreviewView(context) }

    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> hasCamera = granted }

    LifecycleResumeEffect(Unit) {
        hasCamera = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        onPauseOrDispose {}
    }

    LaunchedEffect(Unit) {
        if (!hasCamera) launcher.launch(Manifest.permission.CAMERA)
    }

    LaunchedEffect(hasCamera, useFront, lifecycleOwner) {
        if (!hasCamera) return@LaunchedEffect
        val providerFuture = ProcessCameraProvider.getInstance(context)
        providerFuture.addListener({
            runCatching {
                val provider = providerFuture.get()
                val preview = Preview.Builder().build().also {
                    it.setSurfaceProvider(previewView.surfaceProvider)
                }
                val capture = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .build()
                imageCapture = capture
                val selector = if (useFront) CameraSelector.DEFAULT_FRONT_CAMERA
                else CameraSelector.DEFAULT_BACK_CAMERA
                provider.unbindAll()
                provider.bindToLifecycle(lifecycleOwner, selector, preview, capture)
            }
        }, ContextCompat.getMainExecutor(context))
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { ProcessCameraProvider.getInstance(context).get().unbindAll() }
        }
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        LyraTopBar(
            title = "Scan",
            leftIcon = Icons.Outlined.Menu,
            leftContentDescription = "Open side menu",
            onLeftClick = onOpenMenu,
            rightContent = {
                RoundIconButton(
                    icon = Icons.Rounded.Cameraswitch,
                    contentDescription = "Flip camera",
                    onClick = { useFront = !useFront },
                    testTag = "scan_flip_camera"
                )
            }
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .widthIn(max = 600.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Mode pills
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ScanMode.entries.forEach { mode ->
                    val selected = selectedMode == mode
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .clip(RoundedCornerShape(50))
                            .background(
                                if (selected) Brush.horizontalGradient(listOf(palette.accentStart, palette.accentEnd))
                                else Brush.horizontalGradient(listOf(palette.cardSurface, palette.cardSurface))
                            )
                            .border(1.dp, if (selected) Color.Transparent else palette.outline.copy(alpha = 0.5f), RoundedCornerShape(50))
                            .clickable(role = Role.RadioButton) { selectedMode = mode }
                            .testTag("scan_mode_${mode.name.lowercase()}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(mode.label, color = if (selected) Color.White else palette.textPrimary, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }

            if (!hasCamera) {
                NeumorphicCard(modifier = Modifier.fillMaxWidth(), contentPadding = 20.dp) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(Icons.Rounded.DocumentScanner, contentDescription = null, tint = palette.accentEnd, modifier = Modifier.size(44.dp))
                        Text("Camera permission chahiye", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                        Text("Photo se object pehchaanne, text padhne aur translate karne ke liye Camera allow karo.", style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
                        GradientButton(
                            text = "Camera allow karo",
                            onClick = { launcher.launch(Manifest.permission.CAMERA) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            } else {
                // CameraX live preview card
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(320.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .border(1.dp, palette.cardHighlight.copy(alpha = 0.45f), RoundedCornerShape(24.dp))
                ) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { previewView }
                    )

                    if (isAnalyzing) {
                        Box(
                            modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f)),
                            contentAlignment = Alignment.Center
                        ) {
                            LyraLoadChip(
                                label = "Gemini dekh rahi hai",
                                icon = Icons.Outlined.AutoAwesome,
                                accentStart = palette.accentStart,
                                accentEnd = palette.accentEnd,
                                animateIconSpin = true,
                                testTag = "scan_analyzing_load_chip"
                            )
                        }
                    }
                }

                // Capture & Analyze shutter button
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .background(Brush.horizontalGradient(listOf(palette.accentStart, palette.accentEnd)))
                        .border(3.dp, Color.White.copy(alpha = 0.65f), CircleShape)
                        .clickable(enabled = !isAnalyzing, role = Role.Button) {
                            val cap = imageCapture ?: return@clickable
                            isAnalyzing = true
                            errorText = null
                            cap.takePicture(
                                ContextCompat.getMainExecutor(context),
                                object : ImageCapture.OnImageCapturedCallback() {
                                    override fun onCaptureSuccess(image: ImageProxy) {
                                        val jpeg = imageProxyToScaledJpeg(image, 1024, 80)
                                        image.close()
                                        scope.launch {
                                            val key = apiKeyStore.getGeminiKey().orEmpty()
                                            val prefs = prefsRepo.getSnapshot()
                                            if (key.isBlank()) {
                                                errorText = "Gemini API key missing hai. Voice engine me add karo."
                                                isAnalyzing = false
                                                return@launch
                                            }
                                            geminiClient.generateWithImage(
                                                apiKey = key,
                                                modelId = prefs.selectedModelId,
                                                jpegBytes = jpeg,
                                                prompt = selectedMode.prompt,
                                                systemInstruction = prefs.language.instruction
                                            ).fold(
                                                onSuccess = {
                                                    resultText = it.ifBlank { "Kuch clear nahi dikha." }
                                                    prefsRepo.incrementUsage()
                                                },
                                                onFailure = { err ->
                                                    errorText = err.message ?: "Scan analyze fail hua."
                                                }
                                            )
                                            isAnalyzing = false
                                        }
                                    }

                                    override fun onError(exception: ImageCaptureException) {
                                        errorText = exception.message ?: "Photo capture fail hua."
                                        isAnalyzing = false
                                    }
                                }
                            )
                        }
                        .testTag("scan_capture_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.CameraAlt, contentDescription = "Capture and scan", tint = Color.White, modifier = Modifier.size(30.dp))
                }
            }

            if (errorText != null) {
                NeumorphicCard(modifier = Modifier.fillMaxWidth(), contentPadding = 14.dp) {
                    Text(errorText.orEmpty(), color = palette.error, style = MaterialTheme.typography.bodyMedium)
                }
            }

            if (resultText != null) {
                NeumorphicCard(modifier = Modifier.fillMaxWidth(), contentPadding = 16.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("${selectedMode.label} Result", style = MaterialTheme.typography.titleMedium, color = palette.accentEnd)
                            Row {
                                IconButton(onClick = {
                                    clipboard.setText(AnnotatedString(resultText.orEmpty()))
                                    copiedResult = true
                                }) {
                                    Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy result", tint = if (copiedResult) palette.success else palette.cyanGlow)
                                }
                                IconButton(onClick = {
                                    resultText = null
                                    copiedResult = false
                                }) {
                                    Icon(Icons.Outlined.Close, contentDescription = "Clear result", tint = palette.textSecondary)
                                }
                            }
                        }
                        if (copiedResult) {
                            Text("Copied!", style = MaterialTheme.typography.labelSmall, color = palette.success)
                        }
                        Text(resultText.orEmpty(), style = MaterialTheme.typography.bodyLarge, color = palette.textPrimary)
                    }
                }
            }
            Spacer(modifier = Modifier.height(14.dp))
        }
    }
}

fun imageProxyToScaledJpeg(image: ImageProxy, maxSide: Int, quality: Int): ByteArray {
    val buffer = image.planes[0].buffer
    val rawBytes = ByteArray(buffer.remaining())
    buffer.get(rawBytes)
    val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size) ?: return rawBytes
    val rot = image.imageInfo.rotationDegrees
    val rotated = if (rot != 0) {
        val m = Matrix().apply { postRotate(rot.toFloat()) }
        Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, m, true)
    } else decoded

    val maxDim = max(rotated.width, rotated.height)
    val scaled = if (maxDim > maxSide) {
        val ratio = maxSide.toFloat() / maxDim.toFloat()
        Bitmap.createScaledBitmap(
            rotated,
            (rotated.width * ratio).toInt().coerceAtLeast(1),
            (rotated.height * ratio).toInt().coerceAtLeast(1),
            true
        )
    } else rotated

    val out = ByteArrayOutputStream()
    scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
    if (scaled !== rotated) scaled.recycle()
    if (rotated !== decoded) rotated.recycle()
    decoded.recycle()
    return out.toByteArray()
}
