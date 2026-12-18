package dev.nocrypt.hndoss

import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Bundle
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.nocrypt.hndoss.ui.theme.HndTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    private var uiState by mutableStateOf(HndUiState())
    private var darkTheme by mutableStateOf(false)

    private var client: Ne3Client? = null
    private var callback: ConnectivityManager.NetworkCallback? = null

    @Volatile private var recorder: VideoRecorder? = null
    @Volatile private var rotationOffsetDeg = 90f
    @Volatile private var autoRotate = true
    @Volatile private var mirror = false
    @Volatile private var zoom = 1f

    override fun onCreate(savedInstanceState: Bundle?) {
        val prefs = applicationContext.getSharedPreferences("hnd_prefs", MODE_PRIVATE)
        val systemDark = applicationContext.resources.configuration.uiMode and
            Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        darkTheme = prefs.getBoolean("dark_mode", systemDark)
        setTheme(if (darkTheme) R.style.Theme_HndOss_Dark else R.style.Theme_HndOss_Light)

        super.onCreate(savedInstanceState)
        val transparent = android.graphics.Color.TRANSPARENT
        enableEdgeToEdge(
            statusBarStyle = if (darkTheme) {
                SystemBarStyle.dark(transparent)
            } else {
                SystemBarStyle.light(transparent, transparent)
            },
            navigationBarStyle = if (darkTheme) {
                SystemBarStyle.dark(transparent)
            } else {
                SystemBarStyle.light(transparent, transparent)
            },
        )

        setContent {
            HndTheme(darkTheme = darkTheme) {
                HndScreen(
                    state = uiState,
                    isDarkTheme = darkTheme,
                    onToggleTheme = {
                        darkTheme = !darkTheme
                        prefs.edit().putBoolean("dark_mode", darkTheme).apply()
                    },
                    onRotate = {
                        autoRotate = !autoRotate
                        uiState = uiState.copy(autoRotate = autoRotate)
                    },
                    onMirror = {
                        mirror = !mirror
                        uiState = uiState.copy(mirror = mirror)
                    },
                    onZoom = {
                        zoom = when {
                            zoom < 1.5f -> 2f
                            zoom < 2.5f -> 3f
                            else -> 1f
                        }
                        uiState = uiState.copy(zoom = zoom)
                    },
                    onSnapshot = ::takeSnapshot,
                    onRecord = ::toggleRecording,
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        findCameraNetwork()
    }

    override fun onStop() {
        super.onStop()
        stopRecording(notify = false)
        stopClient()
        uiState = uiState.copy(
            frame = null,
            angleDeg = 0f,
            connection = HndConnectionState.SEARCHING,
            status = "Looking for camera WiFi...",
        )
        callback?.let {
            runCatching { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(it) }
        }
        callback = null
    }

    /** Finds the WiFi network whose address is 192.168.169.x and binds the client to it. */
    private fun findCameraNetwork() {
        val cm = getSystemService(ConnectivityManager::class.java)
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .build()
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onLinkPropertiesChanged(network: Network, lp: LinkProperties) {
                val onCamera = lp.linkAddresses.any {
                    it.address.hostAddress?.startsWith("192.168.169.") == true
                }
                runOnUiThread {
                    if (onCamera) {
                        if (client == null) startClient(network)
                    } else {
                        handleDisconnected("Connect to camera WiFi")
                    }
                }
            }

            override fun onLost(network: Network) {
                runOnUiThread {
                    handleDisconnected("WiFi lost")
                }
            }
        }
        callback = cb
        cm.requestNetwork(request, cb)
        uiState = uiState.copy(
            frame = null,
            angleDeg = 0f,
            connection = HndConnectionState.SEARCHING,
            status = "Looking for camera WiFi...",
        )
    }

    private fun startClient(network: Network) {
        if (client != null) return
        uiState = uiState.copy(
            frame = null,
            angleDeg = 0f,
            connection = HndConnectionState.SEARCHING,
            status = "Connecting...",
        )
        client = Ne3Client(network, ::onFrame, ::setStatus).also { it.start() }
    }

    private fun stopClient() {
        client?.stop()
        client = null
    }

    /** Main thread only. Drops the stale frame, stops any recording and shows disconnected state. */
    private fun handleDisconnected(status: String) {
        stopRecording(notify = true)
        stopClient()
        uiState = uiState.copy(
            frame = null,
            angleDeg = 0f,
            connection = HndConnectionState.DISCONNECTED,
            status = status,
        )
    }

    private fun setStatus(s: String) {
        val disconnected = s.startsWith("Connection lost") ||
            s.startsWith("Error:") ||
            s.startsWith("Socket error:")
        runOnUiThread {
            if (disconnected) {
                handleDisconnected(s)
            } else {
                uiState = uiState.copy(status = s)
            }
        }
    }

    // Called on the client's worker thread.
    private fun onFrame(jpeg: ByteArray, angle: Float) {
        val bmp = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size) ?: return
        val rec = recorder
        if (rec != null) {
            val recRotation = if (autoRotate) angle + rotationOffsetDeg else 0f
            rec.addFrame(bmp, recRotation, mirror, zoom)
        }
        runOnUiThread {
            uiState = uiState.copy(
                frame = bmp,
                angleDeg = angle,
                connection = HndConnectionState.CONNECTED,
                status = "${bmp.width}x${bmp.height}  tilt ${"%.0f".format(angle)}°",
            )
        }
    }

    private fun takeSnapshot() {
        val state = uiState
        val bmp = state.frame
        if (bmp == null) {
            Toast.makeText(this, "No frame yet", Toast.LENGTH_SHORT).show()
            return
        }
        val rotation = if (state.autoRotate) state.angleDeg + state.rotationOffsetDeg else 0f
        val mirrorState = state.mirror
        val zoomState = state.zoom
        val appContext = applicationContext
        val name = "HND_${timestamp()}"
        Toast.makeText(this, "Saving snapshot…", Toast.LENGTH_SHORT).show()
        Thread {
            val result = runCatching {
                val side = minOf(bmp.width, bmp.height).coerceAtLeast(1)
                val rendered = FrameRenderer.renderSquareBitmap(
                    source = bmp,
                    rotationDeg = rotation,
                    mirror = mirrorState,
                    zoom = zoomState,
                    size = side,
                )
                try {
                    MediaSaver.saveJpeg(appContext, rendered, name)
                } finally {
                    rendered.recycle()
                }
            }
            runOnUiThread {
                result.fold(
                    onSuccess = {
                        Toast.makeText(this, "Snapshot saved: $it", Toast.LENGTH_LONG).show()
                    },
                    onFailure = {
                        Toast.makeText(this, "Snapshot failed: ${it.message}", Toast.LENGTH_LONG).show()
                    },
                )
            }
        }.start()
    }

    private fun toggleRecording() {
        if (uiState.recording) {
            stopRecording(notify = true)
            return
        }
        if (uiState.frame == null) {
            Toast.makeText(this, "No camera frame to record", Toast.LENGTH_SHORT).show()
            return
        }
        val rec = VideoRecorder(applicationContext)
        if (rec.start()) {
            recorder = rec
            uiState = uiState.copy(
                recording = true,
                recordingStartedAt = SystemClock.elapsedRealtime(),
            )
            Toast.makeText(this, "Recording started", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(this, "Could not start recorder", Toast.LENGTH_SHORT).show()
        }
    }

    private fun stopRecording(notify: Boolean) {
        val rec = recorder ?: return
        recorder = null
        uiState = uiState.copy(recording = false, recordingStartedAt = null)
        val appContext = applicationContext
        val name = "HND_${timestamp()}"
        Thread {
            val file = rec.stop()
            if (file != null && file.exists() && file.length() > 0) {
                val result = runCatching { MediaSaver.saveVideo(appContext, file, name) }
                file.delete()
                if (notify) {
                    runOnUiThread {
                        result.fold(
                            onSuccess = {
                                Toast.makeText(this, "Recording saved: $it", Toast.LENGTH_LONG).show()
                            },
                            onFailure = {
                                Toast.makeText(this, "Could not save recording: ${it.message}", Toast.LENGTH_LONG).show()
                            },
                        )
                    }
                }
            } else if (notify) {
                runOnUiThread {
                    Toast.makeText(this, "Recording failed", Toast.LENGTH_SHORT).show()
                }
            }
        }.start()
    }

    private fun timestamp(): String =
        SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
}
