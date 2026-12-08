package com.gokuspeedthree.snakecamera.camera

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.ColorSpaceTransform
import android.hardware.camera2.params.RggbChannelVector
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Size
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.core.Camera
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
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
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class CaptureMode { PHOTO, VIDEO }

/** One selectable physical/logical camera, labelled by its 35mm-equivalent focal length. */
data class LensOption(
    val key: String,
    val label: String,
    val equivalentMm: Int,
    val physicalCameraId: String?
)

/** Diagonal of a 35mm frame, used to convert focal length to its full-frame equivalent. */
private const val FULL_FRAME_DIAGONAL_MM = 43.266615f

/** Lowest / highest colour temperature the white balance slider offers. */
private const val MIN_KELVIN = 2000
private const val MAX_KELVIN = 9000

/**
 * Holds the CameraX use cases and exposes the camera state the Compose UI renders.
 *
 * Zoom is driven through a single target value plus a short, frame paced animation so that the
 * preview follows the gesture continuously instead of stepping through HAL zoom jumps.
 */
class SnakeCameraController(
    private val context: Context,
    private val lifecycleOwner: LifecycleOwner
) {
    private val mainExecutor = ContextCompat.getMainExecutor(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val preview = Preview.Builder()
        .setResolutionSelector(fourByThree())
        .build()
    private val cameraProviderFuture = ProcessCameraProvider.getInstance(context)

    private var previewView: PreviewView? = null
    private var started = false

    private var cameraProvider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var camera2Control: Camera2CameraControl? = null
    private var imageCapture: ImageCapture? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var recording: Recording? = null
    private var timerJob: Job? = null
    private var zoomJob: Job? = null
    private var selectedPhysicalCameraId: String? = null

    /** Zoom currently pushed to the sensor; always trails [zoomRatio] a little. */
    private var appliedZoom = 1f
    private var lastPushedZoom = 1f

    /** Skips identical manual requests so slider drags do not flood the capture session. */
    private var lastManualSignature: String? = null

    var lensFacing by mutableStateOf(CameraSelector.LENS_FACING_BACK)
        private set
    var flashMode by mutableIntStateOf(ImageCapture.FLASH_MODE_OFF)
        private set

    /** Requested zoom. The UI reads this so the pill reacts instantly. */
    var zoomRatio by mutableFloatStateOf(1f)
        private set
    var minZoomRatio by mutableFloatStateOf(1f)
        private set
    var maxZoomRatio by mutableFloatStateOf(1f)
        private set
    var zoomStops by mutableStateOf(listOf(1f))
        private set
    var lenses by mutableStateOf<List<LensOption>>(emptyList())
        private set
    var selectedLensKey by mutableStateOf<String?>(null)
        private set

    /** 35mm-equivalent focal length of the selected lens at 1x. */
    var equivalentMm by mutableIntStateOf(24)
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
        private set

    // Pro mode
    var proEnabled by mutableStateOf(false)
        private set
    var isoManual by mutableStateOf(false)
        private set
    var isoValue by mutableIntStateOf(400)
        private set
    var isoRange by mutableStateOf(100..3200)
        private set
    var isoSupported by mutableStateOf(false)
        private set
    var shutterManual by mutableStateOf(false)
        private set
    var shutterNs by mutableLongStateOf(16_666_667L)
        private set
    var shutterRange by mutableStateOf(1_000_000L..100_000_000L)
        private set
    var shutterSupported by mutableStateOf(false)
        private set
    var whiteBalanceAuto by mutableStateOf(true)
        private set
    var whiteBalanceKelvin by mutableIntStateOf(5500)
        private set
    var manualExposureSupported by mutableStateOf(false)
        private set
    var manualWhiteBalanceSupported by mutableStateOf(false)
        private set

    val zoomEquivalentMm: Int
        get() = (equivalentMm * zoomRatio).roundToInt().coerceAtLeast(1)

    fun clearError() {
        errorMessage = null
    }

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

    private fun currentSelector(): CameraSelector {
        val builder = CameraSelector.Builder().requireLensFacing(lensFacing)
        selectedPhysicalCameraId?.let { id ->
            try {
                builder.setPhysicalCameraId(id)
            } catch (_: Exception) {
            }
        }
        return builder.build()
    }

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
            .setResolutionSelector(fourByThree())
            .setFlashMode(flashMode)
            .build()
        val videoCaptureUseCase = VideoCapture.withOutput(buildRecorder())

        imageCapture = imageCaptureUseCase
        videoCapture = videoCaptureUseCase

        previewView?.let { preview.setSurfaceProvider(it.surfaceProvider) }
        camera2Control = null
        lastManualSignature = null
        try {
            provider.unbindAll()
        } catch (_: Exception) {
        }

        camera = try {
            provider.bindToLifecycle(
                lifecycleOwner,
                currentSelector(),
                preview,
                imageCaptureUseCase,
                videoCaptureUseCase
            )
        } catch (exception: Exception) {
            // A physical lens some HALs refuse to stream on its own: fall back to the logical camera.
            if (selectedPhysicalCameraId != null) {
                selectedPhysicalCameraId = null
                selectedLensKey = null
                errorMessage = "That lens cannot be used alone; using the main camera"
                try {
                    provider.bindToLifecycle(
                        lifecycleOwner,
                        currentSelector(),
                        preview,
                        imageCaptureUseCase,
                        videoCaptureUseCase
                    )
                } catch (retry: Exception) {
                    errorMessage = "Could not start camera: ${retry.message}"
                    null
                }
            } else {
                errorMessage = "Could not start camera: ${exception.message}"
                null
            }
        }

        appliedZoom = 1f
        lastPushedZoom = 1f
        zoomRatio = 1f
        rebuildLenses(provider)
        syncCameraState()
        applyManualCaptureOptions()
    }

    /** Preview and photos use the full sensor, which is 4:3 on the vast majority of phones. */
    private fun fourByThree(): ResolutionSelector = ResolutionSelector.Builder()
        .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
        .build()

    /**
     * Lists the cameras behind the active facing. Logical cameras are listed first, then the
     * physical lenses the device exposes through its logical camera (ultra-wide, tele, ...).
     */
    private fun rebuildLenses(provider: ProcessCameraProvider) {
        val facing = lensFacing
        val found = mutableListOf<LensOption>()

        val infos = try {
            provider.availableCameraInfos.filter { it.lensFacing == facing }
        } catch (_: Exception) {
            emptyList()
        }

        infos.forEach { info ->
            val logicalMm = equivalentMm(info) ?: fallbackEquivalentMm(info)
            val logicalId = cameraIdOf(info)
            if (logicalMm > 0) {
                found += LensOption(
                    key = "logical:${logicalId ?: logicalMm}",
                    label = "",
                    equivalentMm = logicalMm,
                    physicalCameraId = null
                )
            }
            try {
                info.physicalCameraInfos.forEach { physical ->
                    val mm = equivalentMm(physical) ?: return@forEach
                    val id = cameraIdOf(physical) ?: return@forEach
                    found += LensOption(
                        key = "physical:$id",
                        label = "",
                        equivalentMm = mm,
                        physicalCameraId = id
                    )
                }
            } catch (_: Exception) {
            }
        }

        val distinct = found
            .sortedBy { it.equivalentMm }
            .distinctBy { (it.equivalentMm / 2) } // near-identical lenses (e.g. 24 vs 25mm)
        if (distinct.isEmpty()) {
            lenses = emptyList()
            selectedLensKey = null
            rebuildZoomStops()
            return
        }

        val referenceMm = distinct.firstOrNull { it.physicalCameraId == null }?.equivalentMm
            ?: distinct.first().equivalentMm
        val labelled = distinct.map { lens ->
            val ratio = lens.equivalentMm.toFloat() / referenceMm
            lens.copy(
                label = if (ratio > 0.95f && ratio < 1.05f) {
                    "1x"
                } else {
                    String.format(Locale.US, "%.1fx", ratio)
                }
            )
        }

        lenses = labelled
        val selected = labelled.firstOrNull { it.key == selectedLensKey }
            ?: labelled.firstOrNull { it.physicalCameraId == null && it.equivalentMm == referenceMm }
            ?: labelled.firstOrNull { it.physicalCameraId != null && it.equivalentMm == referenceMm }
            ?: labelled.first()
        selectedLensKey = selected.key
        if (selectedPhysicalCameraId == null) {
            selectedPhysicalCameraId = selected.physicalCameraId
        }
        equivalentMm = selected.equivalentMm
        rebuildZoomStops()
    }

    private fun rebuildZoomStops() {
        val referenceMm = lenses.firstOrNull { it.physicalCameraId == null }?.equivalentMm
            ?: equivalentMm
        val stops = linkedSetOf<Float>()
        lenses.forEach { lens ->
            if (referenceMm > 0) stops.add(lens.equivalentMm.toFloat() / referenceMm)
        }
        listOf(2f, 3f, 5f, 10f).forEach { if (it <= maxZoomRatio + 0.01f) stops.add(it) }
        val filtered = stops
            .filter { it >= minZoomRatio - 0.01f && it <= maxZoomRatio + 0.01f }
            .map { it.coerceIn(minZoomRatio, maxZoomRatio) }
            .distinctBy { (it * 20).roundToInt() }
            .sorted()
        zoomStops = if (filtered.isEmpty()) listOf(1f) else filtered
    }

    private fun cameraIdOf(info: CameraInfo): String? = try {
        Camera2CameraInfo.from(info).cameraId
    } catch (_: Exception) {
        null
    }

    private fun equivalentMm(info: CameraInfo): Int? = try {
        val camera2 = Camera2CameraInfo.from(info)
        val focal = camera2
            .getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
            ?.firstOrNull()
        val size = camera2.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
        val diagonal = if (size == null) {
            0f
        } else {
            hypot(size.width.toDouble(), size.height.toDouble()).toFloat()
        }
        if (focal != null && diagonal > 0f) {
            (focal * FULL_FRAME_DIAGONAL_MM / diagonal).roundToInt()
        } else {
            null
        }
    } catch (_: Exception) {
        null
    }

    private fun fallbackEquivalentMm(info: CameraInfo): Int {
        val ratio = try {
            info.intrinsicZoomRatio
        } catch (_: Exception) {
            1f
        }
        val safeRatio = if (ratio.isFinite() && ratio > 0f) ratio else 1f
        return (24f * safeRatio).roundToInt()
    }

    private fun syncCameraState() {
        val boundCamera = camera ?: return
        val info = boundCamera.cameraInfo

        hasFlashUnit = try {
            info.hasFlashUnit()
        } catch (_: Exception) {
            false
        }
        try {
            info.zoomState.value?.let { state ->
                minZoomRatio = state.minZoomRatio
                maxZoomRatio = state.maxZoomRatio
            }
        } catch (_: Exception) {
        }
        if (maxZoomRatio < minZoomRatio) maxZoomRatio = minZoomRatio

        try {
            val exposureState = info.exposureState
            val compensationRange = exposureState.exposureCompensationRange
            exposureRange = compensationRange.lower..compensationRange.upper
            exposureIndex = exposureState.exposureCompensationIndex
        } catch (_: Exception) {
            exposureRange = 0..0
            exposureIndex = 0
        }

        syncManualCapabilities(info)

        if (hasFlashUnit && flashMode == ImageCapture.FLASH_MODE_ON) {
            try {
                boundCamera.cameraControl.enableTorch(true)
            } catch (_: Exception) {
            }
        }
        rebuildZoomStops()
    }

    private fun syncManualCapabilities(info: CameraInfo) {
        val camera2 = try {
            Camera2CameraInfo.from(info)
        } catch (_: Exception) {
            resetManualCapabilities()
            return
        }
        val capabilities = try {
            camera2.getCameraCharacteristic(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
        } catch (_: Exception) {
            null
        }
        val manualSensor = capabilities?.contains(
            CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR
        ) == true
        manualExposureSupported = manualSensor
        manualWhiteBalanceSupported = capabilities?.contains(
            CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_POST_PROCESSING
        ) == true

        // Guard against odd HAL values: a single value or an inverted range would break the sliders.
        try {
            val range = camera2
                .getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
            if (range != null && range.upper > range.lower && range.lower > 0 && manualSensor) {
                isoRange = range.lower..range.upper
                isoSupported = true
                isoValue = isoValue.coerceIn(isoRange.first, isoRange.last)
            } else {
                isoSupported = false
            }
        } catch (_: Exception) {
            isoSupported = false
        }
        try {
            val range = camera2
                .getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
            if (range != null && range.upper > range.lower && range.lower > 0 && manualSensor) {
                shutterRange = range.lower..range.upper
                shutterSupported = true
                shutterNs = shutterNs.coerceIn(shutterRange.first, shutterRange.last)
            } else {
                shutterSupported = false
            }
        } catch (_: Exception) {
            shutterSupported = false
        }

        if (!isoSupported) isoManual = false
        if (!shutterSupported) shutterManual = false
        if (!manualWhiteBalanceSupported) whiteBalanceAuto = true
    }

    private fun resetManualCapabilities() {
        manualExposureSupported = false
        manualWhiteBalanceSupported = false
        isoSupported = false
        shutterSupported = false
        isoManual = false
        shutterManual = false
        whiteBalanceAuto = true
    }

    fun flipCamera() {
        if (isRecording) return
        lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK) {
            CameraSelector.LENS_FACING_FRONT
        } else {
            CameraSelector.LENS_FACING_BACK
        }
        flashMode = ImageCapture.FLASH_MODE_OFF
        selectedPhysicalCameraId = null
        selectedLensKey = null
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
        try {
            camera?.cameraControl?.enableTorch(flashMode == ImageCapture.FLASH_MODE_ON)
        } catch (_: Exception) {
        }
    }

    /** Requests a zoom level; the preview eases into it over a few frames. */
    fun applyZoom(ratio: Float) {
        val target = ratio.coerceIn(minZoomRatio, maxZoomRatio)
        zoomRatio = target
        startZoomAnimation()
    }

    fun zoomBy(factor: Float) {
        if (!factor.isFinite() || factor <= 0f) return
        applyZoom(zoomRatio * factor)
    }

    /**
     * Zoom pill drag: [fraction] is the horizontal movement as a share of the pill width, so a
     * full sweep across the pill travels the whole zoom range and the speed matches the finger.
     */
    fun zoomByDrag(fraction: Float) {
        if (!fraction.isFinite() || fraction == 0f) return
        val span = ln((maxZoomRatio / minZoomRatio).coerceAtLeast(1.0001f))
        applyZoom(zoomRatio * exp(fraction * span))
    }

    /** Jumps to a preset, with the same easing used for gestures. */
    fun stepZoom(stop: Float) {
        applyZoom(stop)
    }

    /** Applies zoom smoothly, one small step per frame (~100ms to settle). */
    private fun startZoomAnimation() {
        if (zoomJob?.isActive == true) return
        zoomJob = scope.launch {
            while (isActive) {
                val target = zoomRatio
                val current = appliedZoom
                val delta = target - current
                if (abs(delta) <= max(0.002f, target * 0.002f)) {
                    appliedZoom = target
                    pushZoom(target)
                    break
                }
                appliedZoom = current + delta * 0.4f
                pushZoom(appliedZoom)
                delay(16)
            }
            zoomJob = null
        }
    }

    private fun pushZoom(value: Float) {
        if (abs(value - lastPushedZoom) < lastPushedZoom * 0.002f) return
        lastPushedZoom = value
        try {
            camera?.cameraControl?.setZoomRatio(value)
        } catch (_: Exception) {
        }
    }

    fun selectLens(lens: LensOption) {
        if (isRecording || lens.key == selectedLensKey) return
        val provider = cameraProvider ?: return
        selectedLensKey = lens.key
        selectedPhysicalCameraId = lens.physicalCameraId
        equivalentMm = lens.equivalentMm
        bindUseCases(provider)
    }

    fun applyExposure(index: Int) {
        val clamped = index.coerceIn(exposureRange.first, exposureRange.last)
        exposureIndex = clamped
        try {
            camera?.cameraControl?.setExposureCompensationIndex(clamped)
        } catch (_: Exception) {
        }
    }

    fun togglePro() {
        proEnabled = !proEnabled
        if (!proEnabled) {
            isoManual = false
            shutterManual = false
            whiteBalanceAuto = true
            applyManualCaptureOptions()
        }
    }

    fun applyIso(value: Int) {
        if (!isoSupported) return
        isoValue = value.coerceIn(isoRange.first, isoRange.last)
        isoManual = true
        applyManualCaptureOptions()
    }

    fun setIsoAuto() {
        isoManual = false
        applyManualCaptureOptions()
    }

    fun applyShutter(nanoseconds: Long) {
        if (!shutterSupported) return
        shutterNs = nanoseconds.coerceIn(shutterRange.first, shutterRange.last)
        shutterManual = true
        applyManualCaptureOptions()
    }

    fun setShutterAuto() {
        shutterManual = false
        applyManualCaptureOptions()
    }

    fun applyWhiteBalance(kelvin: Int) {
        if (!manualWhiteBalanceSupported) return
        whiteBalanceKelvin = kelvin.coerceIn(MIN_KELVIN, MAX_KELVIN)
        whiteBalanceAuto = false
        applyManualCaptureOptions()
    }

    fun setWhiteBalanceAuto() {
        whiteBalanceAuto = true
        applyManualCaptureOptions()
    }

    /**
     * Pushes the manual ISO / shutter speed / white-balance capture request values onto the
     * running session. Android only allows them when the hardware advertises the matching
     * capabilities, so anything unsupported is left alone and every interop call is guarded:
     * a HAL that rejects an option must not take the app down with it.
     */
    private fun applyManualCaptureOptions() {
        val boundCamera = camera ?: return
        val control = camera2Control ?: try {
            Camera2CameraControl.from(boundCamera.cameraControl).also { camera2Control = it }
        } catch (_: Exception) {
            null
        } ?: return

        val exposureManual = (isoManual && isoSupported) || (shutterManual && shutterSupported)
        val whiteBalanceManual = manualWhiteBalanceSupported && !whiteBalanceAuto
        if (!exposureManual && !whiteBalanceManual) {
            if (lastManualSignature != null) {
                lastManualSignature = null
                try {
                    control.clearCaptureRequestOptions()
                } catch (_: Exception) {
                }
            }
            return
        }

        val signature = buildString {
            append(exposureManual).append('|')
            append(if (isoManual && isoSupported) isoValue else -1).append('|')
            append(if (shutterManual && shutterSupported) shutterNs else -1L).append('|')
            append(whiteBalanceManual).append('|')
            append(if (whiteBalanceManual) whiteBalanceKelvin else -1)
        }
        if (signature == lastManualSignature) return

        try {
            val builder = CaptureRequestOptions.Builder()
            if (exposureManual) {
                builder.setCaptureRequestOption(
                    CaptureRequest.CONTROL_AE_MODE,
                    CameraMetadata.CONTROL_AE_MODE_OFF
                )
                if (isoManual && isoSupported) {
                    builder.setCaptureRequestOption(
                        CaptureRequest.SENSOR_SENSITIVITY,
                        isoValue.coerceIn(isoRange.first, isoRange.last)
                    )
                }
                if (shutterManual && shutterSupported) {
                    val shutter = shutterNs.coerceIn(shutterRange.first, shutterRange.last)
                    builder.setCaptureRequestOption(CaptureRequest.SENSOR_EXPOSURE_TIME, shutter)
                    // Some HALs refuse a manual exposure without an explicit frame duration.
                    builder.setCaptureRequestOption(
                        CaptureRequest.SENSOR_FRAME_DURATION,
                        shutter
                    )
                }
            }
            if (whiteBalanceManual) {
                builder.setCaptureRequestOption(
                    CaptureRequest.CONTROL_AWB_MODE,
                    CameraMetadata.CONTROL_AWB_MODE_OFF
                )
                builder.setCaptureRequestOption(
                    CaptureRequest.COLOR_CORRECTION_MODE,
                    CameraMetadata.COLOR_CORRECTION_MODE_TRANSFORM_MATRIX
                )
                builder.setCaptureRequestOption(
                    CaptureRequest.COLOR_CORRECTION_TRANSFORM,
                    ColorSpaceTransform(
                        intArrayOf(
                            1, 0, 0,
                            0, 1, 0,
                            0, 0, 1
                        )
                    )
                )
                builder.setCaptureRequestOption(
                    CaptureRequest.COLOR_CORRECTION_GAINS,
                    whiteBalanceGains(whiteBalanceKelvin)
                )
            }
            control.setCaptureRequestOptions(builder.build())
            lastManualSignature = signature
        } catch (exception: Exception) {
            lastManualSignature = null
            errorMessage = "Manual controls are not available here"
        }
    }

    /** Approximates the R/B channel gains needed to shoot a grey card lit at [kelvin]. */
    private fun whiteBalanceGains(kelvin: Int): RggbChannelVector {
        val temperature = kelvin.coerceIn(MIN_KELVIN, MAX_KELVIN) / 100f
        val red: Float
        val green: Float
        val blue: Float
        if (temperature <= 66f) {
            red = 255f
            green = 99.4708025861f * ln(temperature) - 161.1195681661f
            blue = if (temperature <= 19f) {
                1f
            } else {
                138.5177312231f * ln(temperature - 10f) - 305.0447927307f
            }
        } else {
            red = 329.698727446f * (temperature - 60f).pow(-0.1332047592f)
            green = 288.1221695283f * (temperature - 60f).pow(-0.0755148492f)
            blue = 255f
        }
        val r = red.coerceIn(1f, 255f) / 255f
        val g = green.coerceIn(1f, 255f) / 255f
        val b = blue.coerceIn(1f, 255f) / 255f
        val redGain = (g / r.coerceAtLeast(0.0001f)).coerceIn(0.25f, 4f)
        val blueGain = (g / b.coerceAtLeast(0.0001f)).coerceIn(0.25f, 4f)
        return RggbChannelVector(redGain, 1f, 1f, blueGain)
    }

    /** Tap-to-focus with auto exposure, in PreviewView pixels. */
    fun focus(x: Float, y: Float) {
        val view = previewView ?: return
        try {
            val point = view.meteringPointFactory.createPoint(x, y)
            val action = FocusMeteringAction.Builder(
                point,
                FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE
            ).setAutoCancelDuration(3, TimeUnit.SECONDS).build()
            camera?.cameraControl?.startFocusAndMetering(action)
        } catch (_: Exception) {
        }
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

        try {
            val pending = capture.output.prepareRecording(context, options).apply {
                if (audioEnabled) withAudioEnabled()
            }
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
        try {
            recording?.stop()
        } catch (_: Exception) {
        }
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
        zoomJob?.cancel()
        zoomJob = null
        try {
            if (isRecording) recording?.stop()
        } catch (_: Exception) {
        }
        recording = null
        isRecording = false
        try {
            cameraProvider?.unbindAll()
        } catch (_: Exception) {
        }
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
