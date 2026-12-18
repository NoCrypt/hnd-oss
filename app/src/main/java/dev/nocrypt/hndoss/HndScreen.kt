@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package dev.nocrypt.hndoss

import android.content.Intent
import android.graphics.Bitmap
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.FilterCenterFocus
import androidx.compose.material.icons.filled.Flip
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toPath
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.graphics.shapes.Morph
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

enum class HndConnectionState {
    SEARCHING,
    CONNECTED,
    DISCONNECTED,
}

data class HndUiState(
    val frame: Bitmap? = null,
    val angleDeg: Float = 0f,
    val status: String = "Looking for camera WiFi...",
    val connection: HndConnectionState = HndConnectionState.SEARCHING,
    val rotationOffsetDeg: Float = 90f,
    val autoRotate: Boolean = true,
    val mirror: Boolean = false,
    val zoom: Float = 1f,
    val recording: Boolean = false,
    val recordingStartedAt: Long? = null,
)

@Composable
fun HndScreen(
    state: HndUiState,
    isDarkTheme: Boolean,
    onToggleTheme: () -> Unit,
    onRotate: () -> Unit,
    onMirror: () -> Unit,
    onZoom: () -> Unit,
    onSnapshot: () -> Unit,
    onRecord: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    var showAbout by remember { mutableStateOf(false) }
    val versionName = remember {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: "0.1"
    }
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = colors.background,
        contentColor = colors.onBackground,
    ) { innerPadding ->
        val recordingStartedAt = state.recordingStartedAt
        val elapsedSeconds by produceState(initialValue = 0L, recordingStartedAt) {
            while (recordingStartedAt != null) {
                value = ((SystemClock.elapsedRealtime() - recordingStartedAt).coerceAtLeast(0)) / 1000
                delay(250)
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Spacer(modifier = Modifier.weight(1f))

                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    CameraCircle(
                        state = state,
                        modifier = Modifier.fillMaxWidth(0.92f),
                    )
                }

                Spacer(modifier = Modifier.height(20.dp))

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(32.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (state.recording) {
                            Text(
                                text = "● REC " + formatDuration(elapsedSeconds),
                                color = colors.error,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                textAlign = TextAlign.Center,
                            )
                        } else if (state.frame == null) {
                            Text(
                                text = state.status,
                                color = colors.onSurfaceVariant,
                                fontSize = 11.sp,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                            )
                        }
                    }
                    if (state.frame == null &&
                        !state.recording &&
                        state.connection == HndConnectionState.DISCONNECTED
                    ) {
                        Button(
                            onClick = {
                                runCatching {
                                    context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
                                }
                            },
                        ) {
                            Text("Open WiFi Settings")
                        }
                    }
                }

                Spacer(modifier = Modifier.weight(1f))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp)
                        .padding(bottom = 16.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.Top,
                ) {
                    ControlButton(
                        icon = Icons.Filled.Sync,
                        label = "Rotate",
                        active = state.autoRotate,
                        onClick = onRotate,
                    )
                    ControlButton(
                        icon = Icons.Filled.Flip,
                        label = "Mirror",
                        active = state.mirror,
                        onClick = onMirror,
                    )
                    ControlButton(
                        icon = Icons.Filled.FilterCenterFocus,
                        label = "Zoom ${state.zoom.roundToInt()}x",
                        active = state.zoom > 1f,
                        onClick = onZoom,
                    )
                    ControlButton(
                        icon = Icons.Filled.PhotoCamera,
                        label = "Snapshot",
                        onClick = onSnapshot,
                    )
                    ControlButton(
                        icon = if (state.recording) Icons.Filled.Stop else Icons.Filled.Videocam,
                        label = if (state.recording) "Stop" else "Record",
                        active = state.recording,
                        onClick = onRecord,
                    )
                }
            }

            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .padding(top = 2.dp, start = 16.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "HND-OSS",
                    color = colors.onBackground,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clickable { showAbout = true }
                        .padding(horizontal = 4.dp, vertical = 12.dp),
                )
                IconButton(onClick = onToggleTheme) {
                    Icon(
                        imageVector = if (isDarkTheme) Icons.Filled.LightMode else Icons.Filled.DarkMode,
                        contentDescription = if (isDarkTheme) "Switch to light mode" else "Switch to dark mode",
                        tint = colors.onBackground,
                    )
                }
            }
        }
    }

    if (showAbout) {
        AlertDialog(
            onDismissRequest = { showAbout = false },
            confirmButton = {
                TextButton(onClick = { showAbout = false }) {
                    Text("Close")
                }
            },
            title = { Text("HND-OSS") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Version: $versionName")
                    Text("Author: NoCrypt")
                    Text("Description: Open-source viewer, snapshot and recorder for HND/NE3 WiFi otoscope cameras.")
                }
            },
        )
    }
}

@Composable
private fun CameraCircle(
    state: HndUiState,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val bitmap = state.frame
    val imageBitmap: ImageBitmap? = remember(bitmap) { bitmap?.asImageBitmap() }

    val containerModifier = if (imageBitmap != null) {
        modifier
            .aspectRatio(1f)
            .clip(CircleShape)
            .background(Color.Black)
    } else {
        modifier.aspectRatio(1f)
    }

    Box(
        modifier = containerModifier,
        contentAlignment = Alignment.Center,
    ) {
        if (imageBitmap != null) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val rotation = if (state.autoRotate) state.angleDeg + state.rotationOffsetDeg else 0f
                val side = size.minDimension
                val baseScale = side / minOf(imageBitmap.width, imageBitmap.height).toFloat() * state.zoom
                val scaleX = if (state.mirror) -baseScale else baseScale
                withTransform({
                    translate(size.width / 2f, size.height / 2f)
                    rotate(rotation, pivot = Offset.Zero)
                    scale(scaleX, baseScale, pivot = Offset.Zero)
                    translate(-imageBitmap.width / 2f, -imageBitmap.height / 2f)
                }) {
                    drawImage(
                        image = imageBitmap,
                        filterQuality = FilterQuality.High,
                    )
                }
            }
        } else {
            LoadingShapePlaceholder(modifier = Modifier.fillMaxSize())
            if (state.connection == HndConnectionState.DISCONNECTED) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Filled.VideocamOff,
                        contentDescription = "Camera disconnected",
                        tint = colors.onSurfaceVariant,
                        modifier = Modifier.size(42.dp),
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Camera disconnected",
                        color = colors.onSurfaceVariant,
                        fontSize = 12.sp,
                    )
                }
            } else {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(34.dp),
                        color = colors.primary,
                        strokeWidth = 3.dp,
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Waiting for camera",
                        color = colors.onSurfaceVariant,
                        fontSize = 12.sp,
                    )
                }
            }
        }
    }
}

@Composable
private fun LoadingShapePlaceholder(modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val morphs = remember {
        val polygons = listOf(
            MaterialShapes.Circle,
            MaterialShapes.Sunny,
            MaterialShapes.Cookie9Sided,
            MaterialShapes.Clover4Leaf,
        ).map { it.normalized() }
        polygons.indices.map { index ->
            Morph(polygons[index], polygons[(index + 1) % polygons.size])
        }
    }
    val path = remember { Path() }
    val morphProgress = remember { Animatable(0f) }
    val globalRotation = remember { Animatable(0f) }
    var currentMorphIndex by remember { mutableIntStateOf(0) }
    var morphTargetAngle by remember { mutableFloatStateOf(0f) }
    val morphRotationStep = 30f

    LaunchedEffect(Unit) {
        launch {
            globalRotation.animateTo(
                targetValue = 360f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 12000, easing = LinearEasing),
                    repeatMode = RepeatMode.Restart,
                ),
            )
        }
        val morphSpec = spring<Float>(dampingRatio = 0.6f, stiffness = 200f)
        while (true) {
            val morphJob = async { morphProgress.animateTo(1f, morphSpec) }
            delay(3000)
            morphJob.await()
            currentMorphIndex = (currentMorphIndex + 1) % morphs.size
            morphProgress.snapTo(0f)
            morphTargetAngle = (morphTargetAngle + morphRotationStep) % 360f
        }
    }

    Canvas(modifier = modifier) {
        val progress = morphProgress.value
        val rotation = progress * morphRotationStep + morphTargetAngle + globalRotation.value
        morphs[currentMorphIndex].toPath(progress, path)

        val side = size.minDimension * 0.94f
        val center = Offset(size.width / 2f, size.height / 2f)
        withTransform({
            translate(center.x, center.y)
            rotate(rotation, pivot = Offset.Zero)
            translate(-side / 2f, -side / 2f)
            scale(side, side, pivot = Offset.Zero)
        }) {
            drawPath(
                path = path,
                color = colors.surfaceVariant,
            )
        }
    }
}

@Composable
private fun ControlButton(
    icon: ImageVector,
    label: String,
    active: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        FilledIconButton(
            onClick = onClick,
            shapes = IconButtonDefaults.shapes(),
            modifier = Modifier.size(54.dp),
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = if (active) colors.tertiary else colors.primary,
                contentColor = if (active) colors.onTertiary else colors.onPrimary,
            ),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                modifier = Modifier.size(25.dp),
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = label,
            color = colors.onBackground,
            fontSize = 11.sp,
            maxLines = 1,
            softWrap = false,
        )
    }
}

private fun formatDuration(seconds: Long): String {
    val mins = seconds / 60
    val secs = seconds % 60
    return "%02d:%02d".format(mins, secs)
}
