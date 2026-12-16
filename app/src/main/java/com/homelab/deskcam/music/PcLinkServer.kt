package com.homelab.deskcam.music

import android.content.Context
import android.net.wifi.WifiManager
import android.util.Log
import com.google.gson.JsonParser
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Base64
import kotlin.concurrent.thread

/** One update from the PC script: what Windows reports as playing. */
data class PcUpdate(
    val track: NowPlaying?, // null = nothing playing on the PC
    val art: ByteArray?, // album art, sent only when the phone asks for it
    val app: String,
)

object PcParse {
    /**
     * Parses the script's JSON:
     * `{"title","artist","album","durationMs","positionMs","playing","app","art"(base64, optional)}`.
     */
    fun update(json: String, receivedAtMs: Long): PcUpdate {
        val o = JsonParser.parseString(json).asJsonObject
        fun s(n: String) = o.get(n)?.takeIf { it.isJsonPrimitive }?.asString?.trim() ?: ""
        fun l(n: String) = o.get(n)?.takeIf { it.isJsonPrimitive }?.asNumber?.toLong() ?: 0L
        val title = s("title")
        val artist = s("artist")
        val album = s("album")
        val art = o.get("art")?.takeIf { it.isJsonPrimitive }?.asString
            ?.let { runCatching { Base64.getDecoder().decode(it) }.getOrNull() }
        val track = if (title.isEmpty()) null else NowPlaying(
            id = "pc:$title|$artist|$album",
            title = title,
            artists = artist,
            album = album,
            artUrl = null,
            durationMs = l("durationMs").coerceAtLeast(0),
            progressMs = l("positionMs").coerceAtLeast(0),
            isPlaying = o.get("playing")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: false,
            isEpisode = false,
            receivedAtMs = receivedAtMs,
        )
        return PcUpdate(track, art, s("app"))
    }
}

/**
 * A tiny HTTP receiver for the PC script (`pc/deskcam-nowplaying.ps1`).
 *
 * - `GET /ping` answers `{"ok":true}`, so the script can check that it can reach the phone.
 * - `POST /nowplaying` with header `X-DeskCam-Key` posts an update. [onUpdate] returns whether the
 *   phone still needs album art for this track, which is sent back as `{"needArt":…}`.
 *
 * Requests without the right key are refused, so other devices on the network can't change what
 * the clock shows.
 */
class PcLinkServer(
    private val port: Int,
    private val key: () -> String,
    private val onUpdate: (PcUpdate) -> Boolean,
    private val context: Context? = null,
) {
    // Many phones' Wi-Fi drops broadcast packets unless an app holds this lock. It is held only
    // while the server runs, i.e. while DeskCam is on screen with the PC source selected.
    private var multicastLock: WifiManager.MulticastLock? = null
    @Volatile
    private var server: ServerSocket? = null

    val boundPort: Int get() = server?.localPort ?: -1

    fun start() {
        if (server != null) return
        val ss = ServerSocket().apply {
            reuseAddress = true
            bind(InetSocketAddress(port))
        }
        server = ss
        startFinder(ss.localPort)
        thread(name = "PcLinkServer", isDaemon = true) {
            while (!ss.isClosed) {
                val socket = runCatching { ss.accept() }.getOrNull() ?: break
                thread(name = "PcLinkClient", isDaemon = true) { socket.use { runCatching { handle(it) } } }
            }
        }
    }

    fun stop() {
        runCatching { server?.close() }
        server = null
        runCatching { finder?.close() }
        finder = null
        runCatching { multicastLock?.takeIf { it.isHeld }?.release() }
        multicastLock = null
    }

    @Volatile
    private var finder: DatagramSocket? = null

    /**
     * Answers the script's Wi‑Fi broadcast "DESKCAM-FIND <key>" on UDP [port], so the PC finds the
     * phone by itself and its IP address doesn't matter. Only a script with the right key learns
     * the port; a wrong key gets "DESKCAM-WRONGKEY" so the script can say so.
     */
    private fun startFinder(tcpPort: Int) {
        val udpPort = port // inside apply{}, `port` would be DatagramSocket.getPort()
        val ds = runCatching {
            DatagramSocket(null).apply {
                reuseAddress = true
                broadcast = true
                bind(InetSocketAddress(udpPort))
            }
        }.getOrElse {
            Log.w("PcLink", "Can't listen for PC discovery on UDP $udpPort: ${it.message}")
            return
        }
        finder = ds
        multicastLock = runCatching {
            (context?.getSystemService(Context.WIFI_SERVICE) as? WifiManager)
                ?.createMulticastLock("DeskCam PC discovery")
                ?.apply { setReferenceCounted(false); acquire() }
        }.onFailure { Log.w("PcLink", "No multicast lock: ${it.message}") }.getOrNull()
        thread(name = "PcLinkFinder", isDaemon = true) {
            val buf = ByteArray(512)
            while (!ds.isClosed) {
                val packet = DatagramPacket(buf, buf.size)
                if (runCatching { ds.receive(packet) }.isFailure) break
                val text = String(packet.data, packet.offset, packet.length, Charsets.UTF_8).trim()
                if (!text.startsWith(FIND)) continue
                val answer = if (text.removePrefix(FIND).trim().equals(key(), ignoreCase = true)) "$HERE $tcpPort" else WRONG_KEY
                val bytes = answer.toByteArray()
                runCatching { ds.send(DatagramPacket(bytes, bytes.size, packet.socketAddress)) }
            }
        }
    }

    private fun handle(socket: Socket) {
        socket.soTimeout = 10_000
        val input = socket.getInputStream()
        val out = socket.getOutputStream()
        val requestLine = readLine(input) ?: return
        val headers = HashMap<String, String>()
        while (true) {
            val line = readLine(input) ?: return
            if (line.isEmpty()) break
            val i = line.indexOf(':')
            if (i > 0) headers[line.substring(0, i).trim().lowercase()] = line.substring(i + 1).trim()
        }
        val parts = requestLine.split(' ')
        val method = parts.getOrNull(0) ?: ""
        val path = parts.getOrNull(1)?.substringBefore('?') ?: ""
        when {
            method == "GET" && path == "/ping" -> reply(out, 200, """{"ok":true,"app":"DeskCam"}""")
            method == "POST" && path == "/nowplaying" -> {
                if (headers["x-deskcam-key"]?.equals(key(), ignoreCase = true) != true) {
                    reply(out, 403, """{"error":"wrong key"}""")
                    return
                }
                val length = headers["content-length"]?.toIntOrNull() ?: 0
                if (length !in 0..8_000_000) {
                    reply(out, 413, """{"error":"too large"}""")
                    return
                }
                val body = readExactly(input, length).toString(Charsets.UTF_8)
                val update = runCatching { PcParse.update(body, System.currentTimeMillis()) }.getOrElse {
                    reply(out, 400, """{"error":"bad json"}""")
                    return
                }
                val needArt = onUpdate(update)
                reply(out, 200, """{"ok":true,"needArt":$needArt}""")
            }
            else -> reply(out, 404, """{"error":"not found"}""")
        }
    }

    private fun reply(out: OutputStream, code: Int, json: String) {
        val body = json.toByteArray()
        val status = when (code) {
            200 -> "OK"; 400 -> "Bad Request"; 403 -> "Forbidden"; 404 -> "Not Found"; else -> "Error"
        }
        out.write(
            ("HTTP/1.1 $code $status\r\nContent-Type: application/json\r\nContent-Length: ${body.size}\r\n" +
                "Connection: close\r\n\r\n").toByteArray()
        )
        out.write(body)
        out.flush()
    }

    /** Reads one CRLF- or LF-terminated header line as bytes (so the body that follows isn't consumed). */
    private fun readLine(input: InputStream): String? {
        val buf = ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b == -1) return if (buf.size() == 0) null else buf.toString("UTF-8")
            if (b == '\n'.code) return buf.toString("UTF-8").trimEnd('\r')
            buf.write(b)
            if (buf.size() > 16_384) return null
        }
    }

    private fun readExactly(input: InputStream, n: Int): ByteArray {
        val data = ByteArray(n)
        var off = 0
        while (off < n) {
            val r = input.read(data, off, n - off)
            if (r == -1) break
            off += r
        }
        return if (off == n) data else data.copyOf(off)
    }

    companion object {
        const val DEFAULT_PORT = 8765
        private const val FIND = "DESKCAM-FIND"
        private const val HERE = "DESKCAM-HERE"
        private const val WRONG_KEY = "DESKCAM-WRONGKEY"
    }
}
