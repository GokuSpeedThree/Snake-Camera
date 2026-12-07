package com.gokuspeedthree.snakecamera.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.camera.core.ImageCapture
import androidx.camera.view.PreviewView
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.gokuspeedthree.snakecamera.camera.CaptureMode
import com.gokuspeedthree.snakecamera.camera.SnakeCameraController
import java.util.Locale

private val Accent = Color(0xFF7BE495)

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
            controller.errorMessage = null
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
                    scaleType = PreviewView.ScaleType.FILL_CENTER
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
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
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
                .padding(bottom = 20.dp)
        ) {
            ModeSelector(
                mode = mode,
                enabled = !controller.isRecording,
                onSelect = { mode = it },
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )
            Spacer(modifier = Modifier.height(16.dp))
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
        val flashIcon = when (controller.flashMode) {
            ImageCapture.FLASH_MODE_ON -> Icons.Filled.FlashOn
            ImageCapture.FLASH_MODE_AUTO -> Icons.Filled.FlashAuto
            else -> Icons.Filled.FlashOff
        }
        RoundIconButton(
            icon = flashIcon,
            contentDescription = "Toggle flash",
            tint = if (controller.flashMode == ImageCapture.FLASH_MODE_OFF) Color.White else Accent,
            onClick = { controller.cycleFlash() }
        )

        if (controller.isRecording) {
            RecordingTimer(seconds = controller.recordingSeconds)
        } else {
            Text(
                text = if (controller.lensFacing == androidx.camera.core.CameraSelector.LENS_FACING_FRONT) "Front" else "Back",
                color = Color.White.copy(alpha = 0.85f),
                fontSize = 13.sp
            )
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
                        value = controller.exposureIndex.toFloat(),
                        onValueChange = { controller.applyExposure(it.toInt()) },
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
                valueLabel = String.format(Locale.US, "%.1fx", controller.zoomRatio)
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
        Text(text = valueLabel, color = Accent, fontSize = 13.sp)
    }
    content()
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
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) Color.White else Color.Transparent)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 22.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = when {
                !enabled -> Color.White.copy(alpha = 0.35f)
                selected -> Color.Black
                else -> Color.White.copy(alpha = 0.85f)
            },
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
            .padding(horizontal = 28.dp)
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
    Box(
        modifier = modifier
            .size(84.dp)
            .clip(CircleShape)
            .border(4.dp, Color.White.copy(alpha = if (enabled) 1f else 0.5f), CircleShape)
            .padding(8.dp)
            .clip(CircleShape)
            .background(innerColor.copy(alpha = if (enabled) 1f else 0.5f))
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
