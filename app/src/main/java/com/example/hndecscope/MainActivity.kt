package com.example.hndecscope

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Bundle
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Minimal test UI. Join the camera's WiFi (hndec-xxxx) in system settings first, keep it
 * connected when Android says "no internet", then open this app.
 */
class MainActivity : Activity() {
    private lateinit var image: ImageView
    private lateinit var statusView: TextView
    private var client: Ne3Client? = null
    private var callback: ConnectivityManager.NetworkCallback? = null

    // Tilt handling. Derived from client.py (cv2 rotates by -angle-90 counter-clockwise =
    // angle+90 clockwise). If the picture tilts the wrong way, use the two buttons below.
    @Volatile private var autoRotate = true
    @Volatile private var sign = 1f
    @Volatile private var offset = 90f

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        statusView = TextView(this).apply {
            setTextColor(Color.WHITE)
            setPadding(24, 24, 24, 24)
            text = "Starting..."
        }
        image = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f)
        }

        val rotateBtn = Button(this).apply { text = "Auto-rotate: on" }
        rotateBtn.setOnClickListener {
            autoRotate = !autoRotate
            rotateBtn.text = "Auto-rotate: " + if (autoRotate) "on" else "off"
        }
        val signBtn = Button(this).apply { text = "Sign: +" }
        signBtn.setOnClickListener {
            sign = -sign
            signBtn.text = "Sign: " + if (sign > 0) "+" else "-"
        }
        val offsetBtn = Button(this).apply { text = "Offset: 90" }
        offsetBtn.setOnClickListener {
            offset = (offset + 90f) % 360f
            offsetBtn.text = "Offset: ${offset.toInt()}"
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(rotateBtn, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(signBtn, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(offsetBtn, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        }

        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            addView(statusView, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(image)
            addView(row, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        })
    }

    override fun onStart() {
        super.onStart()
        findCameraNetwork()
    }

    override fun onStop() {
        super.onStop()
        stopClient()
        callback?.let { runCatching { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(it) } }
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
                if (onCamera) {
                    if (client == null) startClient(network)
                } else {
                    stopClient()
                    setStatus("Connect to the camera's WiFi (hndec-...) in Settings first")
                }
            }

            override fun onLost(network: Network) {
                stopClient()
                setStatus("WiFi lost")
            }
        }
        callback = cb
        cm.requestNetwork(request, cb)
        setStatus("Looking for the camera's WiFi ...")
    }

    private fun startClient(network: Network) {
        client = Ne3Client(network, ::onFrame, ::setStatus).also { it.start() }
    }

    private fun stopClient() {
        client?.stop()
        client = null
    }

    private fun setStatus(s: String) = runOnUiThread { statusView.text = s }

    // Called on the client's worker thread.
    private fun onFrame(jpeg: ByteArray, angle: Float) {
        val bmp = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size) ?: return
        val shown: Bitmap = if (autoRotate) {
            val m = Matrix().apply { postRotate(sign * angle + offset) }
            Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
        } else bmp
        runOnUiThread {
            image.setImageBitmap(shown)
            statusView.text = "${bmp.width}x${bmp.height}  tilt ${"%.0f".format(angle)} deg"
        }
    }
}
