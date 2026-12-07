package com.gokuspeedthree.snakecamera.camera

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Size
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class CaptureMode { PHOTO, VIDEO }

/**
 * Holds the CameraX use cases and exposes the camera state the Compose UI renders.
 */
class SnakeCameraController(
    private val context: Context,
    private val lifecycleOwner: LifecycleOwner
) {
    private val mainExecutor = ContextCompat.getMainExecutor(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val preview = Preview.Builder().build()
    private val cameraProviderFuture = ProcessCameraProvider.getInstance(context)

    private var previewView: PreviewView? = null
    private var started = false

    private var cameraProvider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var imageCapture: ImageCapture? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var recording: Recording? = null
    private var timerJob: Job? = null

    var lensFacing by mutableStateOf(CameraSelector.LENS_FACING_BACK)
        private set
    var flashMode by mutableIntStateOf(ImageCapture.FLASH_MODE_OFF)
        private set
    var zoomRatio by mutableFloatStateOf(1f)
        private set
    var minZoomRatio by mutableFloatStateOf(1f)
        private set
    var maxZoomRatio by mutableFloatStateOf(1f)
        private set
    var exposureIndex by mutableIntStateOf(0)
        private set
    var exposureRange by mutableStateOf(0..0)
        private set
    var hasFlashUnit by mutableStateOf(false)
        private set
    var isRecording by mutableStateOf(false)
        private set
    var isBusy by mutableStateOf(false)
        private set
    var recordingSeconds by mutableIntStateOf(0)
        private set
    var lastCaptureUri by mutableStateOf<Uri?>(null)
        private set
    var lastCaptureThumbnail by mutableStateOf<Bitmap?>(null)
        private set
    var errorMessage by mutableStateOf<String?>(null)

    /** Called from the PreviewView factory/update callback. Binds the camera once. */
    fun attachPreview(view: PreviewView) {
        previewView = view
        if (started) return
        started = true
        preview.setSurfaceProvider(view.surfaceProvider)
        cameraProviderFuture.addListener({
            try {
                val provider = cameraProviderFuture.get()
                cameraProvider = provider
                bindUseCases(provider)
            } catch (exception: Exception) {
                errorMessage = "Camera unavailable: ${exception.message}"
            }
        }, mainExecutor)
    }

    private fun currentSelector(): CameraSelector =
        CameraSelector.Builder().requireLensFacing(lensFacing).build()

    private fun buildRecorder(): Recorder = Recorder.Builder()
        .setQualitySelector(
            QualitySelector.fromOrderedList(
                listOf(Quality.HD, Quality.SD),
                FallbackStrategy.lowerQualityOrHigherThan(Quality.SD)
            )
        )
        .build()

    private fun bindUseCases(provider: ProcessCameraProvider) {
        val imageCaptureUseCase = ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .setFlashMode(flashMode)
            .build()
        val videoCaptureUseCase = VideoCapture.withOutput(buildRecorder())

        imageCapture = imageCaptureUseCase
        videoCapture = videoCaptureUseCase

        previewView?.let { preview.setSurfaceProvider(it.surfaceProvider) }
        provider.unbindAll()

        camera = try {
            provider.bindToLifecycle(
                lifecycleOwner,
                currentSelector(),
                preview,
                imageCaptureUseCase,
                videoCaptureUseCase
            )
        } catch (exception: Exception) {
            errorMessage = "Could not start camera: ${exception.message}"
            null
        }
        syncCameraState()
    }

    private fun syncCameraState() {
        val boundCamera = camera ?: return
        val info = boundCamera.cameraInfo

        hasFlashUnit = info.hasFlashUnit()
        info.zoomState.value?.let { state ->
            minZoomRatio = state.minZoomRatio
            maxZoomRatio = state.maxZoomRatio
            zoomRatio = state.zoomRatio
        }
        val exposureState = info.exposureState
        val compensationRange = exposureState.exposureCompensationRange
        exposureRange = compensationRange.lower..compensationRange.upper
        exposureIndex = exposureState.exposureCompensationIndex

        if (hasFlashUnit && flashMode == ImageCapture.FLASH_MODE_ON) {
            boundCamera.cameraControl.enableTorch(true)
        }
    }

    fun flipCamera() {
        if (isRecording) return
        lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK) {
            CameraSelector.LENS_FACING_FRONT
        } else {
            CameraSelector.LENS_FACING_BACK
        }
        flashMode = ImageCapture.FLASH_MODE_OFF
        cameraProvider?.let { bindUseCases(it) }
    }

    /** Cycles flash off -> auto -> on, applying torch while recording video. */
    fun cycleFlash() {
        if (!hasFlashUnit && lensFacing == CameraSelector.LENS_FACING_FRONT) return
        flashMode = when (flashMode) {
            ImageCapture.FLASH_MODE_OFF -> ImageCapture.FLASH_MODE_AUTO
            ImageCapture.FLASH_MODE_AUTO -> ImageCapture.FLASH_MODE_ON
            else -> ImageCapture.FLASH_MODE_OFF
        }
        imageCapture?.flashMode = flashMode
        camera?.cameraControl?.enableTorch(flashMode == ImageCapture.FLASH_MODE_ON)
    }

    fun applyZoom(ratio: Float) {
        val target = ratio.coerceIn(minZoomRatio, maxZoomRatio)
        zoomRatio = target
        camera?.cameraControl?.setZoomRatio(target)
    }

    fun zoomBy(factor: Float) {
        applyZoom(zoomRatio * factor)
    }

    fun applyExposure(index: Int) {
        val clamped = index.coerceIn(exposureRange.first, exposureRange.last)
        exposureIndex = clamped
        camera?.cameraControl?.setExposureCompensationIndex(clamped)
    }

    /** Tap-to-focus with auto exposure, in PreviewView pixels. */
    fun focus(x: Float, y: Float) {
        val view = previewView ?: return
        val point = view.meteringPointFactory.createPoint(x, y)
        val action = FocusMeteringAction.Builder(
            point,
            FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE
        ).setAutoCancelDuration(3, TimeUnit.SECONDS).build()
        camera?.cameraControl?.startFocusAndMetering(action)
    }

    fun takePhoto() {
        val capture = imageCapture ?: return
        if (isBusy) return
        isBusy = true

        val name = "SnakeCamera_${timestamp()}.jpg"
        val uri = createPhotoEntry(name)
        if (uri == null) {
            isBusy = false
            errorMessage = "Could not create the photo file"
            return
        }

        val metadata = ImageCapture.Metadata().apply {
            isReversedHorizontal = lensFacing == CameraSelector.LENS_FACING_FRONT
        }
        val options = ImageCapture.OutputFileOptions
            .Builder(context.contentResolver, uri, ContentValues())
            .setMetadata(metadata)
            .build()

        capture.flashMode = flashMode
        capture.takePicture(options, mainExecutor, object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                publishPendingEntry(uri)
                lastCaptureUri = uri
                lastCaptureThumbnail = loadThumbnail(uri)
                isBusy = false
            }

            override fun onError(exception: ImageCaptureException) {
                context.contentResolver.delete(uri, null, null)
                errorMessage = "Photo failed: ${exception.message}"
                isBusy = false
            }
        })
    }

    fun toggleVideoRecording(audioEnabled: Boolean) {
        if (isRecording) stopRecording() else startRecording(audioEnabled)
    }

    private fun startRecording(audioEnabled: Boolean) {
        val capture = videoCapture ?: return
        if (isBusy || isRecording) return

        val name = "SnakeCamera_${timestamp()}.mp4"
        val values = createVideoValues(name)
        if (values == null) {
            errorMessage = "Could not prepare the video file"
            return
        }
        isBusy = true

        val options = MediaStoreOutputOptions.Builder(
            context.contentResolver,
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        ).setContentValues(values).build()
        val pending = capture.output.prepareRecording(context, options).apply {
            if (audioEnabled) withAudioEnabled()
        }

        try {
            recording = pending.start(mainExecutor) { event ->
                when (event) {
                    is VideoRecordEvent.Start -> {
                        isBusy = false
                        isRecording = true
                        startTimer()
                    }

                    is VideoRecordEvent.Finalize -> {
                        stopTimer()
                        isRecording = false
                        isBusy = false
                        recording = null
                        val uri = event.outputResults.outputUri
                        if (event.hasError()) {
                            errorMessage = "Recording stopped with error ${event.error}"
                        } else if (uri != Uri.EMPTY) {
                            lastCaptureUri = uri
                            lastCaptureThumbnail = loadThumbnail(uri)
                        }
                    }

                    else -> Unit
                }
            }
        } catch (exception: Exception) {
            isBusy = false
            errorMessage = "Could not start recording: ${exception.message}"
        }
    }

    fun stopRecording() {
        recording?.stop()
        recording = null
        stopTimer()
        isRecording = false
    }

    private fun startTimer() {
        timerJob?.cancel()
        recordingSeconds = 0
        timerJob = scope.launch {
            while (isActive) {
                delay(1_000)
                recordingSeconds += 1
            }
        }
    }

    private fun stopTimer() {
        timerJob?.cancel()
        timerJob = null
    }

    fun release() {
        stopTimer()
        try {
            if (isRecording) recording?.stop()
        } catch (_: Exception) {
        }
        recording = null
        isRecording = false
        cameraProvider?.unbindAll()
        scope.cancel()
    }

    private fun timestamp(): String =
        SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())

    private fun publicDirectoryName(isVideo: Boolean): String =
        if (isVideo) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES

    private fun relativeDirectory(isVideo: Boolean): String =
        "${publicDirectoryName(isVideo)}/SnakeCamera"

    /** Inserts a MediaStore image row and returns its content Uri. */
    private fun createPhotoEntry(displayName: String): Uri? {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, relativeDirectory(false))
                put(MediaStore.Images.Media.IS_PENDING, 1)
            } else {
                val directory = legacyDirectory(isVideo = false) ?: return null
                put(MediaStore.Images.Media.DATA, File(directory, displayName).absolutePath)
            }
        }
        return try {
            context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        } catch (exception: Exception) {
            null
        }
    }

    private fun publishPendingEntry(uri: Uri) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        val values = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
        try {
            context.contentResolver.update(uri, values, null, null)
        } catch (_: Exception) {
        }
    }

    private fun createVideoValues(displayName: String): ContentValues? {
        return ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Video.Media.RELATIVE_PATH, relativeDirectory(true))
            } else {
                val directory = legacyDirectory(isVideo = true) ?: return null
                put(MediaStore.Video.Media.DATA, File(directory, displayName).absolutePath)
            }
        }
    }

    private fun legacyDirectory(isVideo: Boolean): File? {
        val directory = File(
            Environment.getExternalStoragePublicDirectory(publicDirectoryName(isVideo)),
            "SnakeCamera"
        )
        if (!directory.exists() && !directory.mkdirs()) return null
        return directory
    }

    private fun loadThumbnail(uri: Uri): Bitmap? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                context.contentResolver.loadThumbnail(uri, Size(320, 320), null)
            } else {
                val isVideo = uri.toString().contains("video")
                if (isVideo) {
                    @Suppress("DEPRECATION")
                    MediaStore.Video.Thumbnails.getThumbnail(
                        context.contentResolver,
                        android.content.ContentUris.parseId(uri),
                        MediaStore.Video.Thumbnails.MINI_KIND,
                        null
                    )
                } else {
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        BitmapFactory.decodeStream(stream)
                    }
                }
            }
        } catch (_: Exception) {
            null
        }
    }
}
