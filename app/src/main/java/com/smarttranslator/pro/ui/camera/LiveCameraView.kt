package com.smarttranslator.pro.ui.camera

import android.graphics.Rect
import android.os.SystemClock
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognizer
import com.smarttranslator.pro.AppContainer
import com.smarttranslator.pro.R
import com.smarttranslator.pro.data.Languages
import com.smarttranslator.pro.util.copyText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.Executors
import kotlin.math.max

/** Ένα μπλοκ κειμένου στο καρέ (συντεταγμένες της όρθιας εικόνας). */
private data class ArBlock(val key: String, val text: String, val box: Rect, val lines: Int)

/**
 * Ζωντανή μετάφραση με την κάμερα: η μετάφραση εμφανίζεται πάνω στο κείμενο (πινακίδες, μενού),
 * χωρίς φωτογραφία. Χρησιμοποιεί ML Kit (Λατινικά, Κινέζικα, Ιαπωνικά, Κορεατικά, Devanagari).
 */
@Composable
fun LiveCameraView(c: AppContainer, lang: String, target: String) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val recognizer: TextRecognizer? = remember(lang) { c.ocr.liveRecognizer(lang) }

    var blocks by remember { mutableStateOf<List<ArBlock>>(emptyList()) }
    var frameSize by remember { mutableStateOf(0 to 0) }
    var paused by remember { mutableStateOf(false) }
    var torch by remember { mutableStateOf(false) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var bindError by remember { mutableStateOf<String?>(null) }
    // Μεταφράσεις ανά κείμενο (cache), ώστε να μη μεταφράζεται ξανά το ίδιο σε κάθε καρέ
    val cache = remember(lang, target) { mutableMapOf<String, String>() }
    val pending = remember(lang, target) { mutableSetOf<String>() }
    var cacheVersion by remember { mutableStateOf(0) }
    val limiter = remember { Semaphore(2) }

    val previewView = remember { PreviewView(ctx).apply { scaleType = PreviewView.ScaleType.FILL_CENTER } }
    val executor = remember { Executors.newSingleThreadExecutor() }

    fun translate(key: String, text: String) {
        if (key in cache || key in pending || lang == target) return
        pending += key
        scope.launch {
            try {
                limiter.withPermit {
                    val d = c.offline.downloaded.value
                    val out = if (lang in d && target in d) c.offline.translate(text, lang, target)
                    else c.repository.translate(text, lang, target, origin = "camera", save = false).text
                    if (cache.size > 300) cache.clear()
                    cache[key] = out
                    cacheVersion++
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            } finally {
                pending -= key
            }
        }
    }

    @androidx.annotation.OptIn(ExperimentalGetImage::class)
    fun analyze(proxy: ImageProxy, rec: TextRecognizer, state: AnalyzeGate) {
        val media = proxy.image
        val now = SystemClock.elapsedRealtime()
        if (media == null || state.busy || state.paused || now - state.last < 450) { proxy.close(); return }
        state.busy = true
        state.last = now
        val rot = proxy.imageInfo.rotationDegrees
        val w = if (rot % 180 == 0) proxy.width else proxy.height
        val h = if (rot % 180 == 0) proxy.height else proxy.width
        rec.process(InputImage.fromMediaImage(media, rot))
            .addOnSuccessListener { text ->
                val list = text.textBlocks.mapNotNull { b ->
                    val box = b.boundingBox ?: return@mapNotNull null
                    val t = b.lines.joinToString(" ") { it.text }.replace(Regex("\\s+"), " ").trim()
                    if (t.length < 2) null else ArBlock(t.lowercase(), t, box, b.lines.size.coerceAtLeast(1))
                }
                state.onFrame(list, w, h)
            }
            .addOnCompleteListener { proxy.close(); state.busy = false }
    }

    val handler = rememberUpdatedState<(List<ArBlock>, Int, Int) -> Unit> { list, w, h ->
        blocks = list
        frameSize = w to h
        list.forEach { translate(it.key, it.text) }
    }
    val gate = remember { AnalyzeGate { list, w, h -> handler.value(list, w, h) } }
    gate.paused = paused

    if (recognizer == null) {
        Text(
            stringResource(R.string.live_camera_unsupported, Languages.displayName(lang)),
            modifier = Modifier.padding(16.dp),
            color = MaterialTheme.colorScheme.error,
        )
        return
    }

    LaunchedEffect(owner, recognizer) {
        try {
            val provider = ProcessCameraProvider.getInstance(ctx).awaitFuture()
            val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
            val analysis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
            analysis.setAnalyzer(executor) { proxy -> analyze(proxy, recognizer, gate) }
            provider.unbindAll()
            camera = provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
        } catch (e: Exception) {
            bindError = e.message ?: e.javaClass.simpleName
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            runCatching { ProcessCameraProvider.getInstance(ctx).get().unbindAll() }
            executor.shutdown()
        }
    }

    Column {
        BoxWithConstraints(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp).aspectRatio(3f / 4f).clip(RoundedCornerShape(16.dp)),
        ) {
            AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
            val (fw, fh) = frameSize
            if (fw > 0 && fh > 0) {
                val cw = constraints.maxWidth.toFloat()
                val ch = constraints.maxHeight.toFloat()
                val scale = max(cw / fw, ch / fh)
                val dx = (cw - fw * scale) / 2f
                val dy = (ch - fh * scale) / 2f
                val tick = cacheVersion // ανάγνωση ώστε να ανανεώνεται όταν έρχονται μεταφράσεις
                if (tick < 0) return@BoxWithConstraints
                blocks.forEach { b ->
                    val tr = cache[b.key] ?: return@forEach
                    with(density) {
                        val left = (b.box.left * scale + dx).toDp()
                        val top = (b.box.top * scale + dy).toDp()
                        val width = (b.box.width() * scale).toDp()
                        val height = (b.box.height() * scale).toDp()
                        val font = ((height.value / b.lines) * 0.62f).coerceIn(9f, 26f).sp
                        Box(
                            Modifier.offset(left, top).size(width.coerceAtLeast(24.dp), height.coerceAtLeast(14.dp))
                                .background(Color(0xE6FFFFFF), RoundedCornerShape(4.dp))
                                .padding(horizontal = 2.dp),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            Text(tr, color = Color(0xFF101318), fontSize = font, lineHeight = font * 1.1f, overflow = TextOverflow.Clip)
                        }
                    }
                }
            }
            bindError?.let {
                Text(stringResource(R.string.camera_error, it), color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.align(Alignment.Center).padding(16.dp))
            }
            Row(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                FilledIconButton(onClick = { paused = !paused }) {
                    Icon(if (paused) Icons.Filled.PlayArrow else Icons.Filled.Pause, stringResource(if (paused) R.string.live_camera_resume else R.string.live_camera_pause))
                }
                FilledIconButton(onClick = {
                    val all = blocks.mapNotNull { b -> cache[b.key]?.let { "${b.text}\n→ $it" } }
                    if (all.isNotEmpty()) ctx.copyText(all.joinToString("\n\n"))
                }) { Icon(Icons.Filled.ContentCopy, stringResource(R.string.copy)) }
                val hasFlash = camera?.cameraInfo?.hasFlashUnit() == true
                FilledIconButton(onClick = { torch = !torch; camera?.cameraControl?.enableTorch(torch) }, enabled = hasFlash) {
                    Icon(if (torch) Icons.Filled.FlashOn else Icons.Filled.FlashOff, stringResource(R.string.flash))
                }
            }
        }
        Text(
            stringResource(if (paused) R.string.live_camera_paused_hint else R.string.live_camera_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
        )
    }
}

/** Κατάσταση του αναλυτή (τρέχει σε άλλο thread από το UI). */
private class AnalyzeGate(private val onResult: (List<ArBlock>, Int, Int) -> Unit) {
    @Volatile var busy = false
    @Volatile var paused = false
    @Volatile var last = 0L
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    fun onFrame(list: List<ArBlock>, w: Int, h: Int) = main.post { onResult(list, w, h) }
}

private suspend fun <T> com.google.common.util.concurrent.ListenableFuture<T>.awaitFuture(): T =
    kotlinx.coroutines.suspendCancellableCoroutine { cont ->
        addListener({
            try {
                cont.resumeWith(Result.success(get()))
            } catch (e: Exception) {
                cont.resumeWith(Result.failure(e.cause ?: e))
            }
        }, Runnable::run)
        cont.invokeOnCancellation { cancel(false) }
    }
