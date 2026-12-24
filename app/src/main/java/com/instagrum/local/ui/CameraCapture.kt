package com.instagrum.local.ui

import android.Manifest
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.instagrum.local.model.Media
import com.instagrum.local.model.MediaKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

const val MAX_RECORDING_MILLIS = 60_000L

@Composable
fun CameraCapture(
    front: Boolean,
    flash: Boolean = false,
    captureRequest: Int = 0,
    onCaptured: (Media) -> Unit = {},
    modifier: Modifier = Modifier,
    recording: Boolean = false,
    onRecordingFinished: (Media) -> Unit = {},
    onRecordingProgress: (Float) -> Unit = {},
    externalZoom: Float = 1f,
    onZoomChanged: ((Float) -> Unit)? = null,
    onZoomLimit: ((Float) -> Unit)? = null,
    visionRequest: Int = 0,
    onVisionFrame: (ByteArray?) -> Unit = {},
) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var permitted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.CAMERA
            ) == PackageManager.PERMISSION_GRANTED
        )
    }
    var problem by remember { mutableStateOf<String?>(null) }
    var denied by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        permitted = it
        denied = !it
        problem = null
    }
    val previewView = remember {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE; scaleType =
            PreviewView.ScaleType.FILL_CENTER
        }
    }
    var capture by remember { mutableStateOf<ImageCapture?>(null) }
    var movie by remember { mutableStateOf<VideoCapture<Recorder>?>(null) }
    var session by remember { mutableStateOf<Recording?>(null) }
    var cameraInstance by remember { mutableStateOf<Camera?>(null) }
    var zoomRatio by remember { mutableFloatStateOf(1f) }
    var minZoom by remember { mutableFloatStateOf(1f) }
    var maxZoom by remember { mutableFloatStateOf(5f) }
    val callback by rememberUpdatedState(onCaptured)
    val recorded by rememberUpdatedState(onRecordingFinished)
    val progress by rememberUpdatedState(onRecordingProgress)
    val frameCallback by rememberUpdatedState(onVisionFrame)
    val visionScope = rememberCoroutineScope()

    LaunchedEffect(externalZoom, cameraInstance) {
        if (cameraInstance != null && externalZoom in minZoom..maxZoom && externalZoom != zoomRatio) {
            zoomRatio = externalZoom
            cameraInstance?.cameraControl?.setZoomRatio(externalZoom)
        }
    }

    Box(
        modifier
            .background(Color(0xFF171717))
            .pointerInput(cameraInstance) {
                detectTransformGestures { _, _, zoomFactor, _ ->
                    val target = (zoomRatio * zoomFactor).coerceIn(minZoom, maxZoom)
                    if (target != zoomRatio) {
                        zoomRatio = target
                        cameraInstance?.cameraControl?.setZoomRatio(target)
                        onZoomChanged?.invoke(target)
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        if (permitted) {
            AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
            DisposableEffect(owner, front) {
                var disposed = false
                var provider: ProcessCameraProvider? = null
                var removeZoomObserver: (() -> Unit)? = null
                val future = ProcessCameraProvider.getInstance(context)
                future.addListener({
                    if (!disposed) try {
                        provider = future.get()
                        val preview =
                            Preview.Builder().build().also { it.surfaceProvider = previewView.surfaceProvider }
                        val photo =
                            ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()
                        val recorder = Recorder.Builder().setQualitySelector(
                            QualitySelector.from(
                                Quality.HD,
                                FallbackStrategy.lowerQualityOrHigherThan(Quality.HD)
                            )
                        ).build()
                        val video = VideoCapture.withOutput(recorder)
                        val selector =
                            if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
                        provider!!.unbindAll()

                        val cam = try {
                            val c = provider!!.bindToLifecycle(owner, selector, preview, photo, video)
                            movie = video
                            c
                        } catch (_: Exception) {
                            provider!!.unbindAll()
                            val c = provider!!.bindToLifecycle(owner, selector, preview, photo)
                            movie = null
                            c
                        }
                        cameraInstance = cam
                        val zoom = cam.cameraInfo.zoomState
                        val observer = androidx.lifecycle.Observer<androidx.camera.core.ZoomState> { state ->
                            minZoom = state.minZoomRatio
                            maxZoom = state.maxZoomRatio.coerceAtMost(8f)
                            onZoomLimit?.invoke(maxZoom)
                            zoomRatio = state.zoomRatio
                        }
                        zoom.observe(owner, observer)
                        removeZoomObserver = { zoom.removeObserver(observer) }
                        capture = photo; problem = null
                    } catch (_: Exception) {
                        problem = "Camera unavailable. You can still choose media from your device."
                    }
                }, ContextCompat.getMainExecutor(context))
                onDispose {
                    removeZoomObserver?.invoke()
                    disposed = true; session?.stop(); session = null
                    provider?.unbindAll(); capture = null; movie = null; cameraInstance = null
                }
            }
            if (maxZoom > 1.05f && onZoomChanged == null) {
                Surface(
                    onClick = {
                        val nextZoom = if (zoomRatio < 1.85f) 2f.coerceAtMost(maxZoom) else 1f
                        zoomRatio = nextZoom
                        cameraInstance?.cameraControl?.setZoomRatio(nextZoom)
                    },
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.55f),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = if (recording) 85.dp else 24.dp)
                ) {
                    Text(
                        text = if (zoomRatio in 1.9f..2.1f) "2x" else if (zoomRatio < 1.15f) "1x" else String.format(java.util.Locale.US, "%.1fx", zoomRatio),
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }
        } else Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(36.dp)) {
            Text("Capture a moment", color = Color.White, style = MaterialTheme.typography.titleLarge)
            Text(
                if (denied) "Camera access was denied. Choose from your gallery or allow Camera in Android settings."
                else "Camera access is optional. You can also choose from your gallery.",
                color = Color.White.copy(alpha = .6f),
                modifier = Modifier.padding(vertical = 12.dp)
            )
            Button(onClick = { launcher.launch(Manifest.permission.CAMERA) }, colors = actionColors()) {
                Text(if (denied) "Try again" else "Enable camera")
            }
        }
        if (permitted) problem?.let { Text(it, color = Color.White,
            modifier = Modifier.padding(36.dp).background(Scrim).padding(12.dp)) }
    }
    LaunchedEffect(captureRequest) {
        if (captureRequest > 0) {
            val photo = capture
            if (photo == null) {
                problem = "Enable the camera or choose a photo from your device."; return@LaunchedEffect
            }
            photo.flashMode = if (flash) ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_OFF
            val folder = File(context.filesDir, "media").apply { mkdirs() }
            val file = File(folder, "${UUID.randomUUID()}.jpg")
            photo.takePicture(
                ImageCapture.OutputFileOptions.Builder(file).build(),
                ContextCompat.getMainExecutor(context),
                object : ImageCapture.OnImageSavedCallback {
                    override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                        callback(Media(path = Uri.fromFile(file).toString()))
                    }

                    override fun onError(exception: ImageCaptureException) {
                        file.delete(); problem = "Couldn't capture that photo. Please try again."
                    }
                })
        }
    }
    LaunchedEffect(visionRequest) {
        if (visionRequest <= 0) return@LaunchedEffect
        val photo = capture
        if (photo == null) {
            frameCallback(null)
            return@LaunchedEffect
        }
        val folder = File(context.cacheDir, "vision").apply { mkdirs() }
        val file = File(folder, "${UUID.randomUUID()}.jpg")
        try {
            photo.takePicture(
                ImageCapture.OutputFileOptions.Builder(file).build(),
                ContextCompat.getMainExecutor(context),
                object : ImageCapture.OnImageSavedCallback {
                    override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                        visionScope.launch {
                            val bytes = withContext(Dispatchers.IO) {
                                runCatching { compressVisionFrame(file) }.getOrNull()
                            }
                            file.delete()
                            frameCallback(bytes)
                        }
                    }

                    override fun onError(exception: ImageCaptureException) {
                        file.delete()
                        frameCallback(null)
                    }
                }
            )
        } catch (_: Exception) {
            file.delete()
            frameCallback(null)
        }
    }
    LaunchedEffect(recording) {
        if (!recording) {
            session?.stop(); session = null; return@LaunchedEffect
        }
        val video = movie
        if (video == null) {
            problem = "Enable the camera or choose a video from your device."; return@LaunchedEffect
        }
        val folder = File(context.filesDir, "media").apply { mkdirs() }
        val file = File(folder, "${UUID.randomUUID()}.mp4")
        session = try {
            val pending = video.output.prepareRecording(context, FileOutputOptions.Builder(file).build())

            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED) pending.withAudioEnabled()
            pending.start(ContextCompat.getMainExecutor(context)) { event ->
                when (event) {
                    is VideoRecordEvent.Status -> progress(
                        (event.recordingStats.recordedDurationNanos / 1_000_000f / MAX_RECORDING_MILLIS)
                            .coerceIn(0f, 1f)
                    )

                    is VideoRecordEvent.Finalize -> {
                        session = null; progress(0f)
                        if (event.hasError()) {
                            file.delete(); problem = "Couldn't record that video. Please try again."
                        } else recorded(Media(path = Uri.fromFile(file).toString(), kind = MediaKind.VIDEO))
                    }

                    else -> Unit
                }
            }
        } catch (_: Exception) {
            file.delete(); problem = "Couldn't record that video. Please try again."; null
        }
        delay(MAX_RECORDING_MILLIS)
        session?.stop(); session = null
    }
}

internal fun compressVisionFrame(file: File): ByteArray? {
    if (!file.isFile) return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 768) sample *= 2
    val decoded = BitmapFactory.decodeFile(
        file.path, BitmapFactory.Options().apply { inSampleSize = sample }
    ) ?: return null
    val orientation = runCatching {
        ExifInterface(file.absolutePath).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
    val matrix = Matrix()
    when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
        ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
        ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
    }
    val rotated = if (orientation in listOf(
            ExifInterface.ORIENTATION_ROTATE_90,
            ExifInterface.ORIENTATION_ROTATE_180,
            ExifInterface.ORIENTATION_ROTATE_270,
        )) Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true) else decoded
    if (rotated !== decoded) decoded.recycle()
    val maxSide = maxOf(rotated.width, rotated.height)
    val scaled = if (maxSide > 768) {
        Bitmap.createScaledBitmap(
            rotated,
            (rotated.width * 768f / maxSide).toInt().coerceAtLeast(1),
            (rotated.height * 768f / maxSide).toInt().coerceAtLeast(1),
            true,
        )
    } else rotated
    if (scaled !== rotated) rotated.recycle()
    val out = ByteArrayOutputStream()
    scaled.compress(Bitmap.CompressFormat.JPEG, 72, out)
    scaled.recycle()
    return out.toByteArray().takeIf { it.isNotEmpty() }
}
