package com.smarttranslator.pro.ui.camera

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Camera
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.smarttranslator.pro.AppContainer
import com.smarttranslator.pro.R
import com.smarttranslator.pro.data.Languages
import com.smarttranslator.pro.data.ocr.OcrPackMissingException
import com.smarttranslator.pro.data.offline.MissingModelsException
import com.smarttranslator.pro.ui.components.ErrorCard
import com.smarttranslator.pro.ui.components.LanguageButton
import com.smarttranslator.pro.ui.components.ResultCard
import com.smarttranslator.pro.ui.components.ScreenHeader
import com.smarttranslator.pro.ui.components.hasPermission
import com.smarttranslator.pro.ui.components.showSpeakIssue
import com.smarttranslator.pro.util.copyText
import com.smarttranslator.pro.util.errorMessage
import com.smarttranslator.pro.util.openAppSettings
import com.smarttranslator.pro.util.shareText
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

@Composable
fun CameraScreen(c: AppContainer, onOpenPacks: () -> Unit) {
    val vm: CameraViewModel = viewModel(factory = viewModelFactory { initializer { CameraViewModel(c) } })
    val st by vm.state.collectAsStateWithLifecycle()
    val speaking by vm.speaking.collectAsStateWithLifecycle()
    val downloaded by vm.downloaded.collectAsStateWithLifecycle()
    val ocrInstalled by vm.ocrInstalled.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val snackbar = remember { SnackbarHostState() }

    var hasCamera by remember { mutableStateOf(ctx.hasPermission(Manifest.permission.CAMERA)) }
    var asked by remember { mutableStateOf(false) }
    var liveMode by rememberSaveable { mutableStateOf(false) }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        hasCamera = ok; asked = true
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) vm.onPicked(ctx, uri)
    }
    val imageCapture = remember {
        ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY).build()
    }

    LaunchedEffect(st.speakIssue) {
        st.speakIssue?.let { vm.consume(); showSpeakIssue(ctx, snackbar, it) }
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            ScreenHeader(stringResource(R.string.tab_camera))

            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                LanguageButton(st.lang, vm::setLang, Modifier.weight(1f), allowAuto = true, downloaded = downloaded, detected = st.detectedLang)
                Icon(Icons.AutoMirrored.Filled.ArrowForward, null, Modifier.padding(horizontal = 8.dp))
                LanguageButton(st.target, vm::setTarget, Modifier.weight(1f), downloaded = downloaded)
            }

            androidx.compose.material3.TabRow(selectedTabIndex = if (liveMode) 1 else 0, modifier = Modifier.padding(top = 8.dp)) {
                androidx.compose.material3.Tab(!liveMode, { liveMode = false }, text = { Text(stringResource(R.string.camera_photo)) })
                androidx.compose.material3.Tab(liveMode, { liveMode = true; vm.reset() }, text = { Text(stringResource(R.string.camera_live)) })
            }
            if (liveMode) {
                Spacer(Modifier.height(8.dp))
                if (hasCamera) LiveCameraView(c, st.lang, st.target)
                else Button(onClick = {
                    if (asked) ctx.openAppSettings() else permLauncher.launch(Manifest.permission.CAMERA)
                }, modifier = Modifier.padding(16.dp)) { Text(stringResource(if (asked) R.string.open_settings else R.string.allow_camera)) }
            } else {
            // Ενημέρωση αν η γλώσσα κειμένου χρειάζεται πακέτο OCR (π.χ. Ελληνικά)
            val needsPack = remember(st.lang, ocrInstalled) { vm.needsOcrPack(st.lang) }
            if (needsPack && !st.downloading) {
                ErrorCard(
                    stringResource(R.string.ocr_pack_needed, Languages.displayName(st.lang)),
                    stringResource(R.string.download), vm::downloadOcrPackAndRetry,
                    Modifier.padding(12.dp),
                )
            }

            Spacer(Modifier.height(8.dp))
            val image = st.image
            if (image != null) {
                Image(
                    bitmap = image.asImageBitmap(),
                    contentDescription = stringResource(R.string.captured_image),
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp).padding(horizontal = 12.dp).clip(RoundedCornerShape(12.dp)),
                )
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = vm::reset) {
                        Icon(Icons.Filled.Refresh, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.new_photo))
                    }
                    OutlinedButton(onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                        Icon(Icons.Filled.PhotoLibrary, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.gallery))
                    }
                }
            } else if (hasCamera) {
                CameraPreview(
                    imageCapture = imageCapture,
                    onCapture = {
                        imageCapture.takePicture(ContextCompat.getMainExecutor(ctx), object : ImageCapture.OnImageCapturedCallback() {
                            override fun onCaptureSuccess(image: ImageProxy) {
                                try {
                                    val bmp = image.toBitmap()
                                    vm.onCaptured(bmp, image.imageInfo.rotationDegrees)
                                } catch (e: Exception) {
                                    vm.onCaptureError(e)
                                } finally {
                                    image.close()
                                }
                            }
                            override fun onError(exception: ImageCaptureException) = vm.onCaptureError(exception)
                        })
                    },
                    onGallery = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                )
            } else {
                Card(Modifier.fillMaxWidth().padding(12.dp)) {
                    Column(Modifier.padding(16.dp)) {
                        Text(stringResource(R.string.perm_camera_rationale))
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = {
                                if (asked) ctx.openAppSettings() else permLauncher.launch(Manifest.permission.CAMERA)
                            }) { Text(stringResource(if (asked) R.string.open_settings else R.string.allow_camera)) }
                            FilledTonalButton(onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                                Text(stringResource(R.string.gallery))
                            }
                        }
                    }
                }
            }

            if (st.recognizing || st.translating || st.downloading) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Text(
                        stringResource(
                            when {
                                st.downloading -> R.string.downloading_packs
                                st.recognizing -> R.string.recognizing_text
                                else -> R.string.translating
                            }
                        )
                    )
                    LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 6.dp))
                }
            }
            if (st.lowConfidence && st.ocrText.isNotBlank()) {
                val sug = remember(st.lang, ocrInstalled) { vm.suggestedOcrLang() }
                ErrorCard(
                    if (sug != null) stringResource(R.string.ocr_unsure_pack, Languages.displayName(sug))
                    else stringResource(R.string.ocr_unsure),
                    if (sug != null) stringResource(R.string.download) else null,
                    if (sug != null) vm::downloadOcrPackAndRetry else null,
                    Modifier.padding(12.dp),
                )
            }
            if (st.noText) {
                Text(stringResource(R.string.ocr_no_text), modifier = Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error)
            }

            st.error?.let { e ->
                when (e) {
                    is OcrPackMissingException -> ErrorCard(errorMessage(ctx, e), stringResource(R.string.download), vm::downloadOcrPackAndRetry, Modifier.padding(12.dp))
                    is MissingModelsException -> {
                        ErrorCard(errorMessage(ctx, e), stringResource(R.string.download_packs), { vm.downloadModelsAndRetry(e.languages) }, Modifier.padding(12.dp))
                        TextButton(onClick = onOpenPacks, modifier = Modifier.padding(horizontal = 8.dp)) { Text(stringResource(R.string.manage_packs)) }
                    }
                    else -> ErrorCard(errorMessage(ctx, e), stringResource(R.string.retry), vm::translate, Modifier.padding(12.dp))
                }
            }

            if (st.ocrText.isNotBlank()) {
                Text(stringResource(R.string.recognized_text), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(start = 16.dp, top = 8.dp))
                OutlinedTextField(
                    value = st.ocrText,
                    onValueChange = vm::onOcrTextEdited,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                    minLines = 2,
                )
                Row(Modifier.padding(horizontal = 12.dp)) {
                    Button(onClick = vm::translate, enabled = !st.translating) {
                        Icon(Icons.Filled.Translate, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.translate))
                    }
                    Spacer(Modifier.width(8.dp))
                    TextButton(onClick = { ctx.copyText(st.ocrText) }) { Text(stringResource(R.string.copy_original)) }
                }
            }
            st.result?.let { r ->
                Spacer(Modifier.height(8.dp))
                ResultCard(
                    text = r.text,
                    caption = stringResource(if (r.mode == "online") R.string.via_online else R.string.via_offline),
                    favorite = r.favorite,
                    speaking = speaking == CameraViewModel.SPEAK_ID,
                    onSpeak = vm::speak,
                    onCopy = { ctx.copyText(r.text) },
                    onShare = { ctx.shareText(r.text) },
                    onFavorite = vm::toggleFavorite,
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
            }
            } // !liveMode
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
private fun CameraPreview(imageCapture: ImageCapture, onCapture: () -> Unit, onGallery: () -> Unit) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val previewView = remember { PreviewView(ctx).apply { scaleType = PreviewView.ScaleType.FILL_CENTER } }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var torch by remember { mutableStateOf(false) }
    var bindError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(owner) {
        try {
            val provider = ProcessCameraProvider.getInstance(ctx).awaitResult()
            val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
            provider.unbindAll()
            camera = provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, imageCapture)
        } catch (e: Exception) {
            bindError = e.message ?: e.javaClass.simpleName
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            runCatching { ProcessCameraProvider.getInstance(ctx).get().unbindAll() }
        }
    }

    Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp).aspectRatio(3f / 4f).clip(RoundedCornerShape(16.dp))) {
        AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
        bindError?.let {
            Text(stringResource(R.string.camera_error, it), color = MaterialTheme.colorScheme.error, modifier = Modifier.align(Alignment.Center).padding(16.dp))
        }
        Row(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilledIconButton(onClick = onGallery) { Icon(Icons.Filled.PhotoLibrary, stringResource(R.string.gallery)) }
            FilledIconButton(onClick = onCapture, modifier = Modifier.size(72.dp), enabled = camera != null) {
                Icon(Icons.Filled.Camera, stringResource(R.string.capture), Modifier.size(36.dp))
            }
            val hasFlash = camera?.cameraInfo?.hasFlashUnit() == true
            IconButton(onClick = {
                torch = !torch
                camera?.cameraControl?.enableTorch(torch)
            }, enabled = hasFlash) {
                Icon(if (torch) Icons.Filled.FlashOn else Icons.Filled.FlashOff, stringResource(R.string.flash),
                    tint = androidx.compose.ui.graphics.Color.White)
            }
        }
    }
}

/** Αναμονή ListenableFuture χωρίς επιπλέον βιβλιοθήκη. */
private suspend fun <T> com.google.common.util.concurrent.ListenableFuture<T>.awaitResult(): T =
    suspendCancellableCoroutine { cont ->
        addListener({
            try {
                cont.resume(get())
            } catch (e: Exception) {
                cont.resumeWithException(e.cause ?: e)
            }
        }, Runnable::run)
        cont.invokeOnCancellation { cancel(false) }
    }
