package com.gokuspeedthree.snakecamera.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.FlashAuto
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.view.PreviewView
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.gokuspeedthree.snakecamera.camera.CaptureMode
import com.gokuspeedthree.snakecamera.camera.SnakeCameraController
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

private val Accent = Color(0xFF7BE495)

/** Every control fades between states instead of popping. */
private const val FADE_MS = 150

private fun zoomValueLabel(ratio: Float, mm: Int): String =
    String.format(Locale.US, "%.1fx (%dmm)", ratio, mm)

private fun zoomStopLabel(ratio: Float): String {
    val rounded = ratio.roundToInt()
    return if (abs(ratio - rounded) < 0.06f) {
        "${rounded}x"
    } else {
        String.format(Locale.US, "%.1fx", ratio)
    }
}

private fun shutterValueLabel(nanoseconds: Long): String {
    if (nanoseconds >= 1_000_000_000L) {
        return String.format(Locale.US, "%.1fs", nanoseconds / 1_000_000_000.0)
    }
    return "1/${(1_000_000_000.0 / nanoseconds.toDouble()).roundToInt().coerceAtLeast(1)}"
}

@Composable
fun CameraScreen(audioEnabled: Boolean) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val controller = remember(lifecycleOwner) {
        SnakeCameraController(context.applicationContext, lifecycleOwner)
    }
    val snackbarHostState = remember { SnackbarHostState() }
    var mode by remember { mutableStateOf(CaptureMode.PHOTO) }
    var showAdjustments by remember { mutableStateOf(false) }

    DisposableEffect(controller) {
        onDispose { controller.release() }
    }

    LaunchedEffect(controller.errorMessage) {
        val message = controller.errorMessage
        if (message != null) {
            snackbarHostState.showSnackbar(message)
            controller.clearError()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        AndroidView(
            factory = { ctx ->
                PreviewView(ctx).apply {
                    // 4:3 sensor framing stays uncropped, like a native camera app.
                    scaleType = PreviewView.ScaleType.FIT_CENTER
                    implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                }
            },
            update = { view -> controller.attachPreview(view) },
            modifier = Modifier.fillMaxSize()
        )

        // Tap to focus and pinch to zoom over the preview.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(controller) {
                    detectTapGestures { offset -> controller.focus(offset.x, offset.y) }
                }
                .pointerInput(controller) {
                    detectTransformGestures { _, _, zoom, _ -> controller.zoomBy(zoom) }
                }
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .padding(horizontal = 16.dp)
        ) {
            TopControls(
                controller = controller,
                showAdjustments = showAdjustments,
                onToggleAdjustments = { showAdjustments = !showAdjustments }
            )
            AnimatedVisibility(
                visible = showAdjustments,
                enter = expandVertically() + fadeIn(tween(FADE_MS)),
                exit = shrinkVertically() + fadeOut(tween(FADE_MS))
            ) {
                AdjustmentsPanel(controller = controller)
            }
            Spacer(modifier = Modifier.weight(1f))
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 12.dp)
                .padding(bottom = 20.dp)
        ) {
            AnimatedVisibility(
                visible = controller.proEnabled,
                enter = expandVertically() + fadeIn(tween(FADE_MS)),
                exit = shrinkVertically() + fadeOut(tween(FADE_MS))
            ) {
                ProPanel(controller = controller)
            }

            AnimatedVisibility(
                visible = !controller.isRecording,
                enter = fadeIn(tween(FADE_MS)) + expandVertically(),
                exit = fadeOut(tween(FADE_MS)) + shrinkVertically()
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Spacer(modifier = Modifier.height(10.dp))
                    ZoomPill(controller = controller)
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            ModeSelector(
                mode = mode,
                enabled = !controller.isRecording,
                onSelect = { mode = it },
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )
            Spacer(modifier = Modifier.height(14.dp))
            BottomBar(
                controller = controller,
                mode = mode,
                onToggleCapture = {
                    if (mode == CaptureMode.PHOTO) {
                        controller.takePhoto()
                    } else {
                        controller.toggleVideoRecording(audioEnabled)
                    }
                }
            )
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .systemBarsPadding()
        )
    }
}

@Composable
private fun TopControls(
    controller: SnakeCameraController,
    showAdjustments: Boolean,
    onToggleAdjustments: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Crossfade(
            targetState = controller.flashMode,
            animationSpec = tween(FADE_MS),
            label = "flashIcon"
        ) { flashMode ->
            val icon = when (flashMode) {
                ImageCapture.FLASH_MODE_ON -> Icons.Filled.FlashOn
                ImageCapture.FLASH_MODE_AUTO -> Icons.Filled.FlashAuto
                else -> Icons.Filled.FlashOff
            }
            RoundIconButton(
                icon = icon,
                contentDescription = "Toggle flash",
                tint = if (flashMode == ImageCapture.FLASH_MODE_OFF) Color.White else Accent,
                onClick = { controller.cycleFlash() }
            )
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            val proBackground by animateColorAsState(
                targetValue = if (controller.proEnabled) Accent else Color.Black.copy(alpha = 0.45f),
                animationSpec = tween(FADE_MS),
                label = "proBackground"
            )
            val proText by animateColorAsState(
                targetValue = if (controller.proEnabled) Color.Black else Color.White.copy(alpha = 0.85f),
                animationSpec = tween(FADE_MS),
                label = "proText"
            )
            Text(
                text = "PRO",
                color = proText,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(proBackground)
                    .border(
                        1.dp,
                        Color.White.copy(alpha = 0.35f),
                        RoundedCornerShape(50)
                    )
                    .clickable { controller.togglePro() }
                    .padding(horizontal = 14.dp, vertical = 7.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Crossfade(
                targetState = controller.isRecording,
                animationSpec = tween(FADE_MS),
                label = "facingOrTimer"
            ) { recording ->
                if (recording) {
                    RecordingTimer(seconds = controller.recordingSeconds)
                } else {
                    Text(
                        text = if (controller.lensFacing == CameraSelector.LENS_FACING_FRONT) {
                            "Front"
                        } else {
                            "Back"
                        },
                        color = Color.White.copy(alpha = 0.85f),
                        fontSize = 13.sp
                    )
                }
            }
        }

        RoundIconButton(
            icon = Icons.Filled.Tune,
            contentDescription = "Adjust exposure and zoom",
            tint = if (showAdjustments) Accent else Color.White,
            onClick = onToggleAdjustments
        )
    }
}

@Composable
private fun AdjustmentsPanel(controller: SnakeCameraController) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = Color.Black.copy(alpha = 0.55f),
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp)
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            SliderRow(
                label = "Exposure",
                valueLabel = if (controller.exposureIndex >= 0) {
                    "+${controller.exposureIndex}"
                } else {
                    controller.exposureIndex.toString()
                }
            ) {
                if (controller.exposureRange.last > controller.exposureRange.first) {
                    Slider(
                        value = controller.exposureIndex.toFloat().coerceIn(
                            controller.exposureRange.first.toFloat(),
                            controller.exposureRange.last.toFloat()
                        ),
                        onValueChange = { controller.applyExposure(it.roundToInt()) },
                        valueRange = controller.exposureRange.first.toFloat()..
                            controller.exposureRange.last.toFloat(),
                        steps = (controller.exposureRange.last - controller.exposureRange.first - 1)
                            .coerceAtLeast(0)
                    )
                } else {
                    Text(
                        text = "Not supported on this camera",
                        color = Color.White.copy(alpha = 0.6f),
                        fontSize = 12.sp
                    )
                }
            }

            SliderRow(
                label = "Zoom",
                valueLabel = zoomValueLabel(controller.zoomRatio, controller.zoomEquivalentMm)
            ) {
                if (controller.maxZoomRatio > controller.minZoomRatio) {
                    Slider(
                        value = controller.zoomRatio.coerceIn(
                            controller.minZoomRatio,
                            controller.maxZoomRatio
                        ),
                        onValueChange = { controller.applyZoom(it) },
                        valueRange = controller.minZoomRatio..controller.maxZoomRatio
                    )
                }
            }
        }
    }
}

@Composable
private fun SliderRow(
    label: String,
    valueLabel: String,
    content: @Composable () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text = label, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        Crossfade(
            targetState = valueLabel,
            animationSpec = tween(FADE_MS),
            label = "sliderValue"
        ) {
            Text(text = it, color = Accent, fontSize = 13.sp)
        }
    }
    content()
}

/**
 * Samsung style zoom pill. The whole ruler is one gesture surface: drag sideways and the zoom
 * tracks your finger speed (a full sweep crosses the whole range), or tap a stop to ease to it.
 * The value chip always shows the equivalent focal length, e.g. "1.0x (24mm)".
 */
@Composable
private fun ZoomPill(
    controller: SnakeCameraController,
    modifier: Modifier = Modifier
) {
    var dragging by remember { mutableStateOf(false) }
    var trackWidth by remember { mutableIntStateOf(1) }
    val tabBounds = remember { mutableStateMapOf<Float, Rect>() }

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Crossfade(
            targetState = zoomValueLabel(controller.zoomRatio, controller.zoomEquivalentMm),
            animationSpec = tween(FADE_MS),
            label = "zoomValue"
        ) { label ->
            Text(
                text = label,
                color = if (dragging) Accent else Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.45f))
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(Color.Black.copy(alpha = 0.38f))
                .padding(horizontal = 4.dp, vertical = 5.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .onSizeChanged { trackWidth = it.width.coerceAtLeast(1) }
                    .pointerInput(controller) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            var moved = false
                            var travelled = 0f
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) {
                                    change.consume()
                                    break
                                }
                                val dx = change.positionChange().x
                                if (dx != 0f) {
                                    travelled += dx
                                    if (!moved && abs(travelled) > viewConfiguration.touchSlop) {
                                        moved = true
                                        dragging = true
                                    }
                                    if (moved) {
                                        controller.zoomByDrag(dx / trackWidth)
                                        change.consume()
                                    }
                                }
                            }
                            dragging = false
                            if (!moved) {
                                tabBounds.entries
                                    .firstOrNull { it.value.contains(down.position) }
                                    ?.let { controller.stepZoom(it.key) }
                            }
                        }
                    }
            ) {
                controller.zoomStops.forEach { stop ->
                    ZoomStopTab(
                        stop = stop,
                        selected = abs(controller.zoomRatio - stop) < 0.06f,
                        onBounds = { rect -> tabBounds[stop] = rect }
                    )
                }
            }
        }
    }
}

@Composable
private fun ZoomStopTab(
    stop: Float,
    selected: Boolean,
    onBounds: (Rect) -> Unit
) {
    val background by animateColorAsState(
        targetValue = if (selected) Color.White else Color.Transparent,
        animationSpec = tween(FADE_MS),
        label = "stopBackground"
    )
    val textColor by animateColorAsState(
        targetValue = if (selected) Color.Black else Color.White.copy(alpha = 0.92f),
        animationSpec = tween(FADE_MS),
        label = "stopText"
    )
    Text(
        text = zoomStopLabel(stop),
        color = textColor,
        fontSize = 12.sp,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        modifier = Modifier
            .onGloballyPositioned { coordinates -> onBounds(coordinates.boundsInParent()) }
            .clip(RoundedCornerShape(50))
            .background(background)
            .padding(horizontal = 12.dp, vertical = 5.dp)
    )
}

/** Pro controls: physical lens, white balance, ISO, shutter speed and exposure. */
@Composable
private fun ProPanel(controller: SnakeCameraController) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = Color.Black.copy(alpha = 0.62f),
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
    ) {
        Column(
            modifier = Modifier
                .padding(horizontal = 14.dp, vertical = 12.dp)
                .heightIn(max = 264.dp)
                .verticalScroll(rememberScrollState())
        ) {
            // Lens switching
            ProHeader(
                label = "LENS",
                value = if (controller.lenses.isEmpty()) "--" else "${controller.equivalentMm}mm",
                auto = false,
                autoEnabled = false,
                onToggleAuto = {}
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                controller.lenses.forEach { lens ->
                    ProChip(
                        text = lens.label,
                        selected = lens.key == controller.selectedLensKey,
                        enabled = !controller.isRecording,
                        onClick = { controller.selectLens(lens) }
                    )
                }
                if (controller.lenses.isEmpty()) {
                    Text(
                        text = "No lenses reported",
                        color = Color.White.copy(alpha = 0.6f),
                        fontSize = 11.sp
                    )
                }
            }

            // White balance
            ProHeader(
                label = "WB",
                value = if (controller.whiteBalanceAuto) {
                    "Auto"
                } else {
                    "${controller.whiteBalanceKelvin}K"
                },
                auto = controller.whiteBalanceAuto,
                autoEnabled = controller.manualWhiteBalanceSupported,
                onToggleAuto = { controller.setWhiteBalanceAuto() }
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(2700, 4000, 5500, 6500).forEach { kelvin ->
                    ProChip(
                        text = "${kelvin}K",
                        selected = !controller.whiteBalanceAuto &&
                            controller.whiteBalanceKelvin == kelvin,
                        enabled = controller.manualWhiteBalanceSupported,
                        onClick = { controller.applyWhiteBalance(kelvin) }
                    )
                }
            }
            Slider(
                value = controller.whiteBalanceKelvin.toFloat().coerceIn(2000f, 9000f),
                onValueChange = { controller.applyWhiteBalance(it.roundToInt()) },
                valueRange = 2000f..9000f,
                enabled = controller.manualWhiteBalanceSupported,
                modifier = Modifier.height(32.dp)
            )

            // ISO
            ProHeader(
                label = "ISO",
                value = if (controller.isoManual) controller.isoValue.toString() else "Auto",
                auto = !controller.isoManual,
                autoEnabled = controller.isoSupported,
                onToggleAuto = { controller.setIsoAuto() }
            )
            if (controller.isoSupported && controller.isoRange.last > controller.isoRange.first) {
                Slider(
                    value = controller.isoValue.toFloat().coerceIn(
                        controller.isoRange.first.toFloat(),
                        controller.isoRange.last.toFloat()
                    ),
                    onValueChange = { controller.applyIso(it.roundToInt()) },
                    valueRange = controller.isoRange.first.toFloat()..
                        controller.isoRange.last.toFloat(),
                    modifier = Modifier.height(32.dp)
                )
            }

            // Shutter speed
            ProHeader(
                label = "SPEED",
                value = if (controller.shutterManual) {
                    shutterValueLabel(controller.shutterNs)
                } else {
                    "Auto"
                },
                auto = !controller.shutterManual,
                autoEnabled = controller.shutterSupported,
                onToggleAuto = { controller.setShutterAuto() }
            )
            if (controller.shutterSupported && controller.shutterRange.last > controller.shutterRange.first) {
                val minNs = controller.shutterRange.first.toDouble()
                val maxNs = controller.shutterRange.last.toDouble()
                val ratio = (maxNs / minNs).coerceAtLeast(1.0001)
                val fraction = (ln(
                    (controller.shutterNs.toDouble().coerceIn(minNs, maxNs)) / minNs
                ) / ln(ratio))
                    .toFloat()
                    .coerceIn(0f, 1f)
                Slider(
                    value = fraction,
                    onValueChange = { percent ->
                        val nanoseconds = minNs * ratio.pow(percent.toDouble())
                        controller.applyShutter(nanoseconds.toLong())
                    },
                    valueRange = 0f..1f,
                    modifier = Modifier.height(32.dp)
                )
            }

            // Exposure compensation
            ProHeader(
                label = "EV",
                value = if (controller.exposureIndex >= 0) {
                    "+${controller.exposureIndex}"
                } else {
                    controller.exposureIndex.toString()
                },
                auto = controller.exposureIndex == 0,
                autoEnabled = controller.exposureRange.last > controller.exposureRange.first,
                onToggleAuto = { controller.applyExposure(0) }
            )
            if (controller.exposureRange.last > controller.exposureRange.first) {
                Slider(
                    value = controller.exposureIndex.toFloat().coerceIn(
                        controller.exposureRange.first.toFloat(),
                        controller.exposureRange.last.toFloat()
                    ),
                    onValueChange = { controller.applyExposure(it.roundToInt()) },
                    valueRange = controller.exposureRange.first.toFloat()..
                        controller.exposureRange.last.toFloat(),
                    steps = (controller.exposureRange.last - controller.exposureRange.first - 1)
                        .coerceAtLeast(0),
                    modifier = Modifier.height(32.dp)
                )
            }

            if (!controller.manualExposureSupported) {
                Text(
                    text = "This camera does not expose manual ISO or shutter speed.",
                    color = Color.White.copy(alpha = 0.55f),
                    fontSize = 10.sp
                )
            }
        }
    }
}

@Composable
private fun ProHeader(
    label: String,
    value: String,
    auto: Boolean,
    autoEnabled: Boolean,
    onToggleAuto: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = Color.White.copy(alpha = 0.9f),
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.width(56.dp)
        )
        if (autoEnabled) {
            val autoBackground by animateColorAsState(
                targetValue = if (auto) Accent else Color.White.copy(alpha = 0.14f),
                animationSpec = tween(FADE_MS),
                label = "autoBackground"
            )
            Text(
                text = "AUTO",
                color = if (auto) Color.Black else Color.White.copy(alpha = 0.8f),
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(autoBackground)
                    .clickable(enabled = !auto, onClick = onToggleAuto)
                    .padding(horizontal = 8.dp, vertical = 2.dp)
            )
        }
        Spacer(modifier = Modifier.weight(1f))
        Crossfade(
            targetState = value,
            animationSpec = tween(FADE_MS),
            label = "proValue"
        ) {
            Text(text = it, color = Accent, fontSize = 12.sp)
        }
    }
}

@Composable
private fun ProChip(
    text: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val background by animateColorAsState(
        targetValue = if (selected) Color.White else Color.White.copy(alpha = 0.12f),
        animationSpec = tween(FADE_MS),
        label = "chipBackground"
    )
    val textColor by animateColorAsState(
        targetValue = when {
            !enabled -> Color.White.copy(alpha = 0.35f)
            selected -> Color.Black
            else -> Color.White.copy(alpha = 0.88f)
        },
        animationSpec = tween(FADE_MS),
        label = "chipText"
    )
    Text(
        text = text,
        color = textColor,
        fontSize = 11.sp,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(background)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp)
    )
}

@Composable
private fun ModeSelector(
    mode: CaptureMode,
    enabled: Boolean,
    onSelect: (CaptureMode) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(Color.Black.copy(alpha = 0.45f))
            .padding(4.dp)
    ) {
        ModeChip(
            text = "Photo",
            selected = mode == CaptureMode.PHOTO,
            enabled = enabled,
            onClick = { onSelect(CaptureMode.PHOTO) }
        )
        ModeChip(
            text = "Video",
            selected = mode == CaptureMode.VIDEO,
            enabled = enabled,
            onClick = { onSelect(CaptureMode.VIDEO) }
        )
    }
}

@Composable
private fun ModeChip(
    text: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val background by animateColorAsState(
        targetValue = if (selected) Color.White else Color.Transparent,
        animationSpec = tween(FADE_MS),
        label = "modeBackground"
    )
    val textColor by animateColorAsState(
        targetValue = when {
            !enabled -> Color.White.copy(alpha = 0.35f)
            selected -> Color.Black
            else -> Color.White.copy(alpha = 0.85f)
        },
        animationSpec = tween(FADE_MS),
        label = "modeText"
    )
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(background)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 22.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = textColor,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
        )
    }
}

@Composable
private fun BottomBar(
    controller: SnakeCameraController,
    mode: CaptureMode,
    onToggleCapture: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(96.dp)
            .padding(horizontal = 16.dp)
    ) {
        Thumbnail(
            thumbnail = controller.lastCaptureThumbnail,
            modifier = Modifier.align(Alignment.CenterStart)
        )

        ShutterButton(
            mode = mode,
            isRecording = controller.isRecording,
            enabled = !controller.isBusy,
            onClick = onToggleCapture,
            modifier = Modifier.align(Alignment.Center)
        )

        RoundIconButton(
            icon = Icons.Filled.Cameraswitch,
            contentDescription = "Switch camera",
            enabled = !controller.isRecording,
            onClick = { controller.flipCamera() },
            modifier = Modifier.align(Alignment.CenterEnd)
        )
    }
}

@Composable
private fun ShutterButton(
    mode: CaptureMode,
    isRecording: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val innerColor = when {
        mode == CaptureMode.VIDEO && isRecording -> Color.Red
        mode == CaptureMode.VIDEO -> Color(0xFFE5484D)
        else -> Color.White
    }
    val animatedInner by animateColorAsState(
        targetValue = innerColor,
        animationSpec = tween(FADE_MS),
        label = "shutterInner"
    )
    Box(
        modifier = modifier
            .size(84.dp)
            .clip(CircleShape)
            .border(4.dp, Color.White.copy(alpha = if (enabled) 1f else 0.5f), CircleShape)
            .padding(8.dp)
            .clip(CircleShape)
            .background(animatedInner.copy(alpha = if (enabled) 1f else 0.5f))
            .clickable(enabled = enabled, onClick = onClick)
    )
}

@Composable
private fun Thumbnail(
    thumbnail: android.graphics.Bitmap?,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .size(56.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White.copy(alpha = 0.15f))
            .border(1.dp, Color.White.copy(alpha = 0.6f), RoundedCornerShape(14.dp)),
        contentAlignment = Alignment.Center
    ) {
        if (thumbnail != null) {
            Image(
                bitmap = thumbnail.asImageBitmap(),
                contentDescription = "Last capture",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                imageVector = Icons.Filled.PhotoLibrary,
                contentDescription = "No captures yet",
                tint = Color.White.copy(alpha = 0.7f),
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@Composable
private fun RecordingTimer(seconds: Int) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(Color(0xFFE5484D))
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = String.format(Locale.US, "%02d:%02d", seconds / 60, seconds % 60),
            color = Color.White,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun RoundIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = Color.White,
    enabled: Boolean = true
) {
    Box(
        modifier = modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.4f))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (enabled) tint else tint.copy(alpha = 0.4f),
            modifier = Modifier.size(24.dp)
        )
    }
}
