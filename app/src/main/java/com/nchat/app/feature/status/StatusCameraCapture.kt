package com.nchat.app.feature.status

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.nchat.app.core.designsystem.NcToaster
import java.io.File
import java.util.concurrent.CancellationException
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The one status camera: a full-screen viewfinder that shoots both ways, the way
 * WhatsApp's does — **tap the shutter for a photo, hold it to record video**
 * (release early and no video was meant; release late or at [MAX_VIDEO_STATUS_MS]
 * and the clip is kept). No second entry point and no hand-off to the system
 * camera apps: preview, capture and recording all run here on CameraX.
 *
 * Files land in `cacheDir/captures` and come back as FileProvider uris — exactly
 * what the editor's prepare pipeline already consumes. The camera permission is
 * asked by the screen before this opens; the microphone is asked the first time
 * a recording is attempted.
 *
 * @param onClose Back out without a capture (X or system back).
 * @param onCaptured A finished photo (`isVideo = false`) or video (`true`).
 */
@Composable
fun StatusCameraCapture(
    onClose: () -> Unit,
    onCaptured: (Uri, Boolean) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var previewView by remember { mutableStateOf<PreviewView?>(null) }
    var provider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var videoCapture by remember { mutableStateOf<VideoCapture<Recorder>?>(null) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var lensFront by remember { mutableStateOf(false) }
    var flashOn by remember { mutableStateOf(false) }
    var recording by remember { mutableStateOf<Recording?>(null) }
    /** Set when the clip must be thrown away (X/back while rolling). */
    var discardRecording by remember { mutableStateOf(false) }
    /** Own monotonic clock for the progress ring — no CameraX stats needed. */
    var recordStartMs by remember { mutableStateOf(0L) }
    var saving by remember { mutableStateOf(false) }
    var photoInFlight by remember { mutableStateOf(false) }
    /** Held long enough to mean video — that press must never also fire a photo. */
    var holdConsumed by remember { mutableStateOf(false) }
    var recordProgress by remember { mutableFloatStateOf(0f) }
    var recordSeconds by remember { mutableStateOf(0) }
    /** Native ask the first time a recording wants the microphone (Settings recovery after). */
    val permissionRequester = com.nchat.app.core.permission.rememberPermissionRequester()

    // ------------------------------------------------------------- viewfinder
    LaunchedEffect(lensFront, previewView) {
        val view = previewView ?: return@LaunchedEffect
        val providerFuture = ProcessCameraProvider.getInstance(context)
        val cameraProvider = suspendCancellableCoroutine<ProcessCameraProvider> { continuation ->
            // The listener is a plain Runnable — the future itself hands over the provider.
            providerFuture.addListener(
                { continuation.resume(providerFuture.get()) },
                ContextCompat.getMainExecutor(context)
            )
        }
        provider = cameraProvider
        val preview = Preview.Builder().build().also { it.setSurfaceProvider(view.surfaceProvider) }
        val image = ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .build()
        val recorder = Recorder.Builder()
            // 720p by default: comfortable for an 18s status and safely inside the
            // 48MB ceiling; the strategy steps down when a device lacks it.
            .setQualitySelector(
                QualitySelector.from(Quality.HD, FallbackStrategy.higherQualityOrLowerThan(Quality.SD))
            )
            .build()
        val video = VideoCapture.withOutput(recorder)
        val selector = CameraSelector.Builder()
            .requireLensFacing(if (lensFront) CameraSelector.LENS_FACING_FRONT else CameraSelector.LENS_FACING_BACK)
            .build()
        runCatching {
            cameraProvider.unbindAll()
            val bound = cameraProvider.bindToLifecycle(lifecycleOwner, selector, preview, image, video)
            imageCapture = image
            videoCapture = video
            boundCamera = bound
            if (flashOn) runCatching { bound.cameraControl.enableTorch(flashOn) }
        }.onFailure {
            NcToaster.show("The camera is not available on this device")
            onClose()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            discardRecording = true
            runCatching { recording?.stop() }
            runCatching { provider?.unbindAll() }
        }
    }

    // Recording progress: polled lightly while the shutter is held.
    LaunchedEffect(recording) {
        if (recording == null) return@LaunchedEffect
        recordProgress = 0f
        recordSeconds = 0
        while (recording != null) {
            val elapsed = android.os.SystemClock.elapsedRealtime() - recordStartMs
            recordProgress = (elapsed.toFloat() / MAX_VIDEO_STATUS_MS).coerceIn(0f, 1f)
            recordSeconds = (elapsed / 1000).toInt()
            kotlinx.coroutines.delay(100)
        }
        recordProgress = 0f
        recordSeconds = 0
    }

    // ---------------------------------------------------------------- capture
    fun captureDir(): File = File(context.cacheDir, "captures").apply { mkdirs() }

    fun fileUri(file: File): Uri? = runCatching {
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }.getOrNull()

    fun takePhoto() {
        val capture = imageCapture ?: return
        if (photoInFlight || recording != null || saving) return
        photoInFlight = true
        capture.flashMode = if (flashOn) ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_AUTO
        val file = File(captureDir(), "status_${System.currentTimeMillis()}.jpg")
        capture.takePicture(
            ImageCapture.OutputFileOptions.Builder(file).build(),
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                    photoInFlight = false
                    val uri = fileUri(file)
                    if (uri != null) onCaptured(uri, false)
                    else NcToaster.show("Couldn't take that photo")
                }

                override fun onError(exception: ImageCaptureException) {
                    photoInFlight = false
                    NcToaster.show("Couldn't take that photo")
                }
            }
        )
    }

    fun beginRecording(): Recording? {
        val video = videoCapture ?: return null
        if (saving || photoInFlight || recording != null) return null
        val micHeld = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (!micHeld) {
            permissionRequester(
                Manifest.permission.RECORD_AUDIO,
                "Microphone",
                "record video with sound"
            ) { /* Granted: the press that asked has ended — hold the shutter again. */ }
            return null
        }
        val file = File(captureDir(), "status_${System.currentTimeMillis()}.mp4")
        return try {
            discardRecording = false
            video.output
                .prepareRecording(context, FileOutputOptions.Builder(file).build())
                .withAudioEnabled()
                .start(ContextCompat.getMainExecutor(context)) { event ->
                    if (event is VideoRecordEvent.Finalize) {
                        // A discarded clip (X/back while rolling) is deleted, never handed on.
                        val discarded = discardRecording
                        discardRecording = false
                        recording = null
                        saving = false
                        when {
                            discarded -> runCatching { file.delete() }
                            event.hasError() && event.cause !is CancellationException ->
                                NcToaster.show("Couldn't record that video")
                            !event.hasError() -> {
                                val uri = fileUri(file)
                                if (uri != null && file.length() > 0) onCaptured(uri, true)
                                else NcToaster.show("Couldn't save that video")
                            }
                        }
                    }
                }
                .also { started ->
                    recording = started
                    saving = true
                    recordStartMs = android.os.SystemClock.elapsedRealtime()
                }
        } catch (t: Throwable) {
            NcToaster.show("Couldn't start recording — try again")
            null
        }
    }

    fun stopRecording() {
        val active = recording ?: return
        runCatching { active.stop() }
    }

    // -------------------------------------------------------------------- UI
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                PreviewView(ctx).apply {
                    scaleType = PreviewView.ScaleType.FILL_CENTER
                    previewView = this
                }
            }
        )
        if (previewView == null) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp)
            }
        }

        // Top: close + flash, with the recording timer between them while rolling.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(Color(0x33000000))
                    .clickable {
                        discardRecording = true
                        runCatching { recording?.stop() }
                        onClose()
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Close, contentDescription = "Close camera", tint = Color.White, modifier = Modifier.size(20.dp))
            }
            if (recording != null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(Color(0xFFF87171)))
                    Text(
                        text = "%d:%02d".format(recordSeconds / 60, recordSeconds % 60),
                        color = Color.White,
                        fontSize = 14.sp
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(Color(0x33000000))
                        .clickable {
                            flashOn = !flashOn
                            runCatching { boundCamera?.cameraControl?.enableTorch(flashOn) }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (flashOn) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff,
                        contentDescription = if (flashOn) "Flash on" else "Flash off",
                        tint = if (flashOn) Color(0xFFFDE047) else Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        // Bottom: the shutter — tap for photo, hold for video — flip to its right.
        // Aligned explicitly: a Box places children at TopStart by default, which is
        // what dropped this row onto the header when it was first written.
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 32.dp),
            horizontalArrangement = Arrangement.spacedBy(48.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(Color(0x33000000))
                    .clickable(enabled = recording == null) { lensFront = !lensFront },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Cameraswitch, contentDescription = "Flip camera", tint = Color.White, modifier = Modifier.size(24.dp))
            }

            val isRecording = recording != null
            Box(
                modifier = Modifier
                    .size(76.dp)
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onPress = {
                                val releasedQuickly = withTimeoutOrNull(LONG_PRESS_MS) { awaitRelease() }
                                if (releasedQuickly == null) {
                                    // Held: this press means video — never a photo on release,
                                    // even when the recording itself cannot start.
                                    holdConsumed = true
                                    if (beginRecording() != null) {
                                        withTimeoutOrNull(MAX_VIDEO_STATUS_MS - LONG_PRESS_MS) { awaitRelease() }
                                        stopRecording()
                                    }
                                }
                            },
                            onTap = {
                                if (holdConsumed) holdConsumed = false else takePhoto()
                            }
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val ring = Stroke(width = 5.dp.toPx(), cap = StrokeCap.Round)
                    drawCircle(color = Color(0x66FFFFFF), radius = size.minDimension / 2 - 2.dp.toPx(), style = ring)
                    if (isRecording) {
                        drawArc(
                            color = Color(0xFFF87171),
                            startAngle = -90f,
                            sweepAngle = 360f * recordProgress,
                            useCenter = false,
                            style = ring
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .size(if (isRecording) 30.dp else 58.dp)
                        .clip(if (isRecording) RoundedCornerShape(10.dp) else CircleShape)
                        .background(
                            when {
                                photoInFlight || saving -> Color(0x99FFFFFF)
                                isRecording -> Color(0xFFF87171)
                                else -> Color.White
                            }
                        )
                )
            }

            // Mirrors the flip's footprint so the shutter stays optically centred.
            Box(modifier = Modifier.size(48.dp))
        }

        Text(
            text = if (recording != null) "Release to stop" else "Tap for photo · hold for video",
            color = Color(0xB3FFFFFF),
            fontSize = 12.sp,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 116.dp)
        )
    }
}

/** Long-press window: a press held past this is a video, not a photo. */
private const val LONG_PRESS_MS = 350L
