@file:Suppress("DEPRECATION")

package com.example.hndecscope

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.nio.ByteBuffer

/**
 * JPEG-frame camera -> H.264/MP4 recorder. Frames are rendered into a reusable square
 * surface, converted to YUV420 and encoded with MediaCodec, then muxed with MediaMuxer.
 */
class VideoRecorder(
    private val context: Context,
    private val width: Int = 512,
    private val height: Int = 512,
    private val fps: Int = 15,
) {
    private companion object {
        const val TAG = "VideoRecorder"
    }

    private val lock = Any()

    private var codec: MediaCodec? = null
    private var muxer: MediaMuxer? = null
    private var trackIndex = -1
    private var muxerStarted = false
    private var tempFile: File? = null
    private var colorFormat = MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible
    private var active = false
    private var frameCount = 0
    private var startNs = 0L
    private var lastPtsUs = -1L
    private val bufferInfo = MediaCodec.BufferInfo()

    private var scratchBitmap: Bitmap? = null
    private var scratchCanvas: Canvas? = null
    private val scratchPaint: Paint = FrameRenderer.newPaint()

    private val pixels = IntArray(width * height)
    private val yBytes = ByteArray(width * height)
    private val uBytes = ByteArray((width / 2) * (height / 2))
    private val vBytes = ByteArray((width / 2) * (height / 2))

    val isActive: Boolean
        get() = synchronized(lock) { active }

    fun start(): Boolean = synchronized(lock) {
        if (active) return true
        try {
            val selected = selectEncoder()
                ?: error("No H.264 encoder supporting YUV420")
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, selected.second)
                setInteger(MediaFormat.KEY_BIT_RATE, 3_000_000)
                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }
            val file = File(context.cacheDir, "hnd_rec_${System.currentTimeMillis()}.mp4")
            if (file.exists()) file.delete()

            val enc = MediaCodec.createByCodecName(selected.first)
            enc.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            enc.start()
            val mux = MediaMuxer(file.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            codec = enc
            muxer = mux
            tempFile = file
            colorFormat = selected.second
            trackIndex = -1
            muxerStarted = false
            frameCount = 0
            startNs = System.nanoTime()
            lastPtsUs = -1L
            active = true
            true
        } catch (e: Exception) {
            Log.e(TAG, "start failed", e)
            releaseInternal()
            active = false
            false
        }
    }

    /**
     * Renders [source] with the current transform and encodes it. Safe to call from the
     * camera worker thread; encoding is synchronized with start/stop.
     */
    fun addFrame(source: Bitmap, rotationDeg: Float, mirror: Boolean, zoom: Float): Boolean =
        synchronized(lock) {
            if (!active) return false
            val enc = codec ?: return false
            val minDeltaUs = 1_000_000L / fps
            val elapsedUs = (System.nanoTime() - startNs) / 1000
            if (lastPtsUs >= 0 && elapsedUs - lastPtsUs < minDeltaUs) return true
            val ptsUs = maxOf(elapsedUs, lastPtsUs + 1)
            try {
                val inIndex = enc.dequeueInputBuffer(10_000)
                if (inIndex < 0) return false

                val scratch = scratchBitmap ?: Bitmap.createBitmap(
                    width,
                    height,
                    Bitmap.Config.ARGB_8888,
                ).also {
                    scratchBitmap = it
                    scratchCanvas = Canvas(it)
                }
                val canvas = scratchCanvas ?: Canvas(scratch)
                FrameRenderer.drawSquare(
                    canvas = canvas,
                    source = source,
                    rotationDeg = rotationDeg,
                    mirror = mirror,
                    zoom = zoom,
                    viewSize = width.toFloat(),
                    paint = scratchPaint,
                )
                bitmapToYuv(scratch)

                if (colorFormat == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible) {
                    val image = enc.getInputImage(inIndex) ?: run {
                        Log.w(TAG, "getInputImage returned null")
                        enc.queueInputBuffer(inIndex, 0, 0, ptsUs, 0)
                        drainEncoder(false)
                        return false
                    }
                    fillImage(image)
                    enc.queueInputBuffer(inIndex, 0, width * height * 3 / 2, ptsUs, 0)
                } else {
                    val buffer = enc.getInputBuffer(inIndex) ?: return false
                    fillByteBuffer(buffer)
                    enc.queueInputBuffer(inIndex, 0, yBytes.size + uBytes.size + vBytes.size, ptsUs, 0)
                }

                drainEncoder(false)
                lastPtsUs = ptsUs
                frameCount++
                true
            } catch (e: Exception) {
                Log.w(TAG, "addFrame failed", e)
                false
            }
        }

    /** Stops the recorder and returns the finished MP4, or null if nothing was recorded. */
    fun stop(): File? = synchronized(lock) {
        if (!active) return null
        active = false
        val enc = codec
        val file = tempFile
        if (enc != null) {
            try {
                val inIndex = enc.dequeueInputBuffer(50_000)
                if (inIndex >= 0) {
                    enc.queueInputBuffer(
                        inIndex,
                        0,
                        0,
                        maxOf(lastPtsUs + 1, 0),
                        MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                    )
                }
                drainEncoder(true)
            } catch (_: Exception) {
            }
        }

        var success = muxerStarted && frameCount > 0
        try {
            enc?.stop()
        } catch (_: Exception) {
        }
        try {
            enc?.release()
        } catch (_: Exception) {
        }
        try {
            if (muxerStarted) muxer?.stop()
        } catch (_: Exception) {
            success = false
        }
        try {
            muxer?.release()
        } catch (_: Exception) {
        }

        codec = null
        muxer = null
        muxerStarted = false
        tempFile = null
        trackIndex = -1
        frameCount = 0

        if (success && file != null && file.exists() && file.length() > 0) {
            file
        } else {
            file?.delete()
            null
        }
    }

    private fun releaseInternal() {
        try {
            codec?.stop()
        } catch (_: Exception) {
        }
        try {
            codec?.release()
        } catch (_: Exception) {
        }
        try {
            if (muxerStarted) muxer?.stop()
        } catch (_: Exception) {
        }
        try {
            muxer?.release()
        } catch (_: Exception) {
        }
        tempFile?.delete()
        codec = null
        muxer = null
        tempFile = null
        muxerStarted = false
    }

    private fun selectEncoder(): Pair<String, Int>? {
        val wanted = listOf(
            MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible,
            MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar,
            MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar,
        )
        val list = MediaCodecList(MediaCodecList.REGULAR_CODECS)
        for (info in list.codecInfos) {
            if (!info.isEncoder) continue
            if (!info.supportedTypes.any { it.equals(MediaFormat.MIMETYPE_VIDEO_AVC, true) }) continue
            val formats = info.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC).colorFormats.toSet()
            for (format in wanted) {
                if (formats.contains(format)) return info.name to format
            }
        }
        return null
    }

    private fun bitmapToYuv(bitmap: Bitmap) {
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        var yi = 0
        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                val p = pixels[row + x]
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                val yv = ((66 * r + 129 * g + 25 * b + 128) shr 8) + 16
                yBytes[yi++] = yv.coerceIn(0, 255).toByte()
            }
        }
        val cw = width / 2
        val ch = height / 2
        var ci = 0
        for (cy in 0 until ch) {
            val y0 = cy * 2
            for (cx in 0 until cw) {
                val x0 = cx * 2
                // Average the 2x2 block for chroma.
                val p00 = pixels[y0 * width + x0]
                val p01 = pixels[y0 * width + x0 + 1]
                val p10 = pixels[(y0 + 1) * width + x0]
                val p11 = pixels[(y0 + 1) * width + x0 + 1]
                val r = (((p00 shr 16) and 0xFF) + ((p01 shr 16) and 0xFF) +
                    ((p10 shr 16) and 0xFF) + ((p11 shr 16) and 0xFF)) / 4
                val g = (((p00 shr 8) and 0xFF) + ((p01 shr 8) and 0xFF) +
                    ((p10 shr 8) and 0xFF) + ((p11 shr 8) and 0xFF)) / 4
                val b = ((p00 and 0xFF) + (p01 and 0xFF) + (p10 and 0xFF) + (p11 and 0xFF)) / 4
                val uv = ((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128
                val vv = ((112 * r - 94 * g - 18 * b + 128) shr 8) + 128
                uBytes[ci] = uv.coerceIn(0, 255).toByte()
                vBytes[ci] = vv.coerceIn(0, 255).toByte()
                ci++
            }
        }
    }

    private fun fillImage(image: Image) {
        val planes = image.planes
        copyPlane(planes[0], yBytes, width, height)
        copyPlane(planes[1], uBytes, width / 2, height / 2)
        copyPlane(planes[2], vBytes, width / 2, height / 2)
    }

    private fun copyPlane(plane: Image.Plane, data: ByteArray, w: Int, h: Int) {
        val buffer = plane.buffer
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride
        for (row in 0 until h) {
            val rowOffset = row * rowStride
            val dataOffset = row * w
            for (col in 0 until w) {
                buffer.put(rowOffset + col * pixelStride, data[dataOffset + col])
            }
        }
    }

    private fun fillByteBuffer(buffer: ByteBuffer) {
        buffer.clear()
        when (colorFormat) {
            MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar -> {
                buffer.put(yBytes)
                buffer.put(uBytes)
                buffer.put(vBytes)
            }
            else -> {
                // NV12: Y plane followed by interleaved U/V.
                buffer.put(yBytes)
                for (i in uBytes.indices) {
                    buffer.put(uBytes[i])
                    buffer.put(vBytes[i])
                }
            }
        }
        buffer.flip()
    }

    private fun drainEncoder(endOfStream: Boolean) {
        val enc = codec ?: return
        val mux = muxer ?: return
        val deadline = SystemClock.elapsedRealtime() + 2_000
        while (true) {
            val outIndex = enc.dequeueOutputBuffer(bufferInfo, if (endOfStream) 10_000 else 0)
            when {
                outIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!endOfStream || SystemClock.elapsedRealtime() > deadline) break
                }
                outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    if (muxerStarted) error("Encoder output format changed twice")
                    trackIndex = mux.addTrack(enc.outputFormat)
                    mux.start()
                    muxerStarted = true
                }
                outIndex >= 0 -> {
                    val outBuf = enc.getOutputBuffer(outIndex)
                    if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
                        bufferInfo.size = 0
                    }
                    if (bufferInfo.size > 0 && muxerStarted && outBuf != null) {
                        outBuf.position(bufferInfo.offset)
                        outBuf.limit(bufferInfo.offset + bufferInfo.size)
                        mux.writeSampleData(trackIndex, outBuf, bufferInfo)
                    }
                    enc.releaseOutputBuffer(outIndex, false)
                    if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
        }
    }
}
