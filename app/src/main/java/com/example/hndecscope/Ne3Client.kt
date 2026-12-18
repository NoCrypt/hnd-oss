package com.example.hndecscope

import android.net.Network
import android.os.SystemClock
import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.atan2

/**
 * Port of haxko/NE3-Scope client.py + ne3.py (NE3 / "hndec-xxxx" WiFi otoscope).
 * Untested on real hardware by the author of this file: if the picture does not come up,
 * run with the desktop client in parallel and compare packets.
 *
 * [network] is the camera's WiFi Network; the socket is bound to it so the traffic does not
 * go out over mobile data. [onFrame] is called on the worker thread with a complete JPEG and
 * the tilt angle (degrees) from packet 0.
 */
class Ne3Client(
    private val network: Network?,
    private val onFrame: (jpeg: ByteArray, angleDeg: Float) -> Unit,
    private val onStatus: (String) -> Unit = {},
) {
    companion object {
        const val CAMERA_IP = "192.168.169.1"
        const val CMD_PORT = 8800
        const val KEEPALIVE_PORT = 1234
        const val LOCAL_PORT = 36000
        private const val HEADER_LEN = 56
        private const val CHUNK_LEN = 1024
        private val INIT = byteArrayOf(0xEF.toByte(), 0x00, 0x04, 0x00)
    }

    @Volatile private var running = false
    private var thread: Thread? = null
    private var socket: DatagramSocket? = null

    fun start() {
        if (running) return
        running = true
        thread = Thread({ runLoop() }, "ne3-client").apply { isDaemon = true; start() }
    }

    fun stop() {
        running = false
        socket?.close() // unblocks receive()
    }

    // ---------- packet builders ----------

    private fun le64(v: Long): ByteArray =
        ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(v).array()

    private fun le16(v: Int): ByteArray =
        ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN).putShort(v.toShort()).array()

    private fun msgAck(n: Long) = le64(n) + byteArrayOf(
        1, 0, 0, 0, 0x14, 0, 0, 0,
        0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(),
    )

    private fun msgReq(n: Long) = le64(n) + byteArrayOf(3, 0, 0, 0, 0x10, 0, 0, 0)

    /** EF 02 <len u16> 02 02 00 01 <count u64> <8x00> 0A 4B 14 2D 00 00 00 00 <msgs...> <8x00> */
    private fun bundle(msgs: List<ByteArray>): ByteArray {
        val body = ByteArrayOutputStream()
        body.write(byteArrayOf(2, 2, 0, 1))
        body.write(le64(msgs.size.toLong()))
        body.write(ByteArray(8))
        body.write(byteArrayOf(0x0A, 0x4B, 0x14, 0x2D, 0, 0, 0, 0))
        msgs.forEach { body.write(it) }
        body.write(ByteArray(8)) // appended once, after the loop (verified in client.py)
        val payload = body.toByteArray()
        return byteArrayOf(0xEF.toByte(), 0x02) + le16(payload.size + 4) + payload
    }

    // ---------- frame assembly ----------

    private class Frame(
        val imgNumber: Long,
        val packetCount: Int,
        val width: Int,
        val height: Int,
        val quality: Int,
    ) {
        val chunks = HashMap<Int, ByteArray>()
        var angle = 0f
        var delivered = false

        fun add(packetNumber: Int, payload: ByteArray) {
            if (packetNumber == 0 && payload.size > CHUNK_LEN) {
                // ASCII tilt record after the first 1024 bytes: "<x:5 chars><sep><y>"
                try {
                    val extra = String(payload, CHUNK_LEN, payload.size - CHUNK_LEN, Charsets.US_ASCII)
                    val x = extra.substring(0, 5).trim().toInt()
                    val y = extra.substring(6).trim().toInt()
                    angle = if (x == 0 && y == 1024) 90f
                    else Math.toDegrees(atan2(x.toDouble(), y.toDouble())).toFloat()
                } catch (_: Exception) {
                }
            }
            chunks[packetNumber] = payload.copyOfRange(0, minOf(CHUNK_LEN, payload.size))
        }

        fun complete(): Boolean =
            chunks.size == packetCount && (0 until packetCount).all { chunks.containsKey(it) }

        fun toJpeg(): ByteArray {
            val out = ByteArrayOutputStream()
            out.write(Ne3Jpeg.header(quality, width, height))
            for (i in 0 until packetCount) out.write(chunks.getValue(i))
            out.write(byteArrayOf(0xFF.toByte(), 0xD9.toByte()))
            return out.toByteArray()
        }
    }

    // ---------- main loop ----------

    private fun runLoop() {
        val cam = InetAddress.getByName(CAMERA_IP)
        val sock = DatagramSocket(null)
        try {
            sock.reuseAddress = true
            network?.bindSocket(sock)
            sock.bind(InetSocketAddress(LOCAL_PORT))
            sock.soTimeout = 25
            socket = sock
        } catch (e: Exception) {
            onStatus("Socket error: ${e.message}")
            running = false
            return
        }

        fun send(data: ByteArray, port: Int) {
            try {
                sock.send(DatagramPacket(data, data.size, cam, port))
            } catch (_: Exception) {
            }
        }

        val buf = ByteArray(2048)
        val pkt = DatagramPacket(buf, buf.size)
        var frame: Frame? = null
        var lastFull = 0L
        val t0 = SystemClock.elapsedRealtime()
        var lastMsg = t0
        var lastReqMore = t0
        var lastNull = t0

        send(ByteArray(0), KEEPALIVE_PORT)
        send(INIT, CMD_PORT)
        onStatus("Connecting to $CAMERA_IP ...")

        try {
            while (running) {
                val now = SystemClock.elapsedRealtime()
                if (now > lastNull + 5000) {
                    send(ByteArray(0), KEEPALIVE_PORT)
                    lastNull = now
                }

                try {
                    pkt.length = buf.size
                    sock.receive(pkt)
                } catch (e: SocketTimeoutException) {
                    val t = SystemClock.elapsedRealtime()
                    when {
                        t > lastMsg + 120_000 -> {
                            onStatus("Connection lost")
                            break
                        }
                        t > lastMsg + 500 -> {
                            send(INIT, CMD_PORT) // reconnect
                            frame = null
                            lastFull = 0
                        }
                        else -> {
                            val f = frame
                            if (lastFull > 0 && f != null && lastFull == f.imgNumber) {
                                send(bundle(listOf(msgAck(f.imgNumber), msgReq(f.imgNumber + 1))), CMD_PORT)
                            } else {
                                send(bundle(emptyList()), CMD_PORT)
                            }
                        }
                    }
                    continue
                }

                lastMsg = SystemClock.elapsedRealtime()
                val len = pkt.length
                if (len < HEADER_LEN) continue
                if (buf[0] != 0x93.toByte()) continue
                if (buf[1] != 0x01.toByte()) continue // 0x04 = control msg, ignored like the reference

                val bb = ByteBuffer.wrap(buf, 0, len).order(ByteOrder.LITTLE_ENDIAN)
                val imgNumber = bb.getLong(8)
                val packetNumber = bb.getInt(32)
                val packetCount = bb.getInt(36)
                val width = bb.getShort(44).toInt() and 0xFFFF
                val height = bb.getShort(46).toInt() and 0xFFFF
                val quality = buf[48].toInt() and 0xFF
                if (packetCount !in 1..4096 || packetNumber !in 0 until packetCount) continue

                var f: Frame = frame ?: Frame(imgNumber, packetCount, width, height, quality)
                if (imgNumber > f.imgNumber) {
                    f = Frame(imgNumber, packetCount, width, height, quality) // newer image: drop the partial one
                }
                frame = f
                if (imgNumber < f.imgNumber) continue // stale packet from an older image

                val nowMs = SystemClock.elapsedRealtime()
                if (f.delivered) {
                    // duplicate / retransmitted packet for a frame we already showed: re-ACK + request next
                    if (nowMs > lastReqMore + 25) {
                        send(bundle(listOf(msgAck(f.imgNumber), msgReq(f.imgNumber + 1))), CMD_PORT)
                        lastReqMore = nowMs
                    }
                    continue
                }

                f.add(packetNumber, buf.copyOfRange(HEADER_LEN, len))

                if (f.complete()) {
                    f.delivered = true
                    lastFull = f.imgNumber
                    try {
                        onFrame(f.toJpeg(), f.angle)
                    } catch (_: Exception) {
                    }
                    send(bundle(listOf(msgAck(f.imgNumber), msgReq(f.imgNumber + 1))), CMD_PORT)
                } else if (nowMs > lastReqMore + 25) {
                    send(bundle(emptyList()), CMD_PORT) // ask the camera to continue / resend
                    lastReqMore = nowMs
                }
            }
        } catch (e: Exception) {
            if (running) onStatus("Error: ${e.message}")
        } finally {
            sock.close()
            running = false
        }
    }
}

/** Rebuilds the JPEG header the camera omits (4:4:4, standard Huffman tables). */
object Ne3Jpeg {
    private class T(val prefixHex: String, val pad: Int)

    // Standard quantisation tables scaled by libjpeg quality, zig-zag order. Tails are constant.
    private val LUMA = mapOf(
        5 to T("a06e788c7864a08c828cb4aaa0bef0fffff0dcdcf0", 0xFF),
        10 to T("50373c463c32504641465a55505f78c882786e6e78f5afb991c8", 0xFF),
        25 to T("2016181c1814201c1a1c24222026305034302c2c3062464a3a5074667a787266706e8090b89c8088ae8a6e70a0daa2aebec4ced0ce7c9ae2f2e0c8f0b8cacec6", 0xFF),
        50 to T("100b0c0e0c0a100e0d0e1211101318281a181616183123251d283a333d3c3933383740485c4e404457453738506d51575f626768673e4d71797064785c656763", 0xFF),
        75 to T("080606070605080707070909080a0c140d0c0b0b0c1912130f141d1a1f1e1d1a1c1c20242e2720222c231c1c2837292c30313434341f27393d38323c2e333432", 0xFF),
    )
    private val CHROMA = mapOf(
        5 to T("aab4b4f0d2f0", 0xFF),
        10 to T("555a5a786978eb8282eb", 0xFF),
        25 to T("222424302a305e34345ec6847084", 0xC6),
        50 to T("1112121815182f1a1a2f63423842", 0x63),
        75 to T("0909090c0b0c180d0d1832211c2132", 0x32),
    )

    private const val DHT_DC_LUMA = "ffc4001f0000010501010101010100000000000000000102030405060708090a0b"
    private const val DHT_AC_LUMA = "ffc400b5100002010303020403050504040000017d01020300041105122131410613516107227114328191a1082342b1c11552d1f02433627282090a161718191a25262728292a3435363738393a434445464748494a535455565758595a636465666768696a737475767778797a838485868788898a92939495969798999aa2a3a4a5a6a7a8a9aab2b3b4b5b6b7b8b9bac2c3c4c5c6c7c8c9cad2d3d4d5d6d7d8d9dae1e2e3e4e5e6e7e8e9eaf1f2f3f4f5f6f7f8f9fa"
    private const val DHT_DC_CHROMA = "ffc4001f0100030101010101010101010000000000000102030405060708090a0b"
    private const val DHT_AC_CHROMA = "ffc400b51100020102040403040705040400010277000102031104052131061241510761711322328108144291a1b1c109233352f0156272d10a162434e125f11718191a262728292a35363738393a434445464748494a535455565758595a636465666768696a737475767778797a82838485868788898a92939495969798999aa2a3a4a5a6a7a8a9aab2b3b4b5b6b7b8b9bac2c3c4c5c6c7c8c9cad2d3d4d5d6d7d8d9dae2e3e4e5e6e7e8e9eaf2f3f4f5f6f7f8f9fa"
    private const val SOF_TAIL = "03011100021101031101"
    private const val SOS = "ffda000c03010002110311003f00"

    private val cache = HashMap<Long, ByteArray>()

    fun header(quality: Int, width: Int, height: Int): ByteArray = synchronized(cache) {
        val key = (quality.toLong() shl 40) or (width.toLong() shl 20) or height.toLong()
        cache.getOrPut(key) { build(quality, width, height) }
    }

    private fun hex(s: String): ByteArray =
        ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    private fun dqt(id: Int, t: T?): ByteArray {
        val table = ByteArray(64) { 1 } // quality 100 (or unknown): all ones
        if (t != null) {
            val p = hex(t.prefixHex)
            for (i in 0 until 64) table[i] = if (i < p.size) p[i] else t.pad.toByte()
        }
        return byteArrayOf(0xFF.toByte(), 0xDB.toByte(), 0x00, 0x43, id.toByte()) + table
    }

    private fun build(q: Int, w: Int, h: Int): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0xFF.toByte(), 0xD8.toByte()))
        out.write(dqt(0, LUMA[q]))
        out.write(dqt(1, CHROMA[q]))
        out.write(hex("ffc0001108"))
        out.write(byteArrayOf((h shr 8).toByte(), h.toByte(), (w shr 8).toByte(), w.toByte())) // height first
        out.write(hex(SOF_TAIL))
        out.write(hex(DHT_DC_LUMA))
        out.write(hex(DHT_AC_LUMA))
        out.write(hex(DHT_DC_CHROMA))
        out.write(hex(DHT_AC_CHROMA))
        out.write(hex(SOS))
        return out.toByteArray()
    }
}
