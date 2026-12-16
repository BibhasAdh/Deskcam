package com.homelab.deskcam.stream

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.BufferedOutputStream
import java.io.IOException
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Collections

/**
 * A minimal HTTP server for MJPEG streaming. It uses only java.net, so it runs in JVM unit tests.
 *
 *  - `/`             a small HTML page that shows the stream and setup tips
 *  - `/stream`       multipart/x-mixed-replace MJPEG stream (use this URL in OBS, VLC or a browser)
 *  - `/snapshot.jpg` one JPEG frame
 *
 * Every client collects [frames] (a StateFlow, so it is conflated): a slow client skips frames
 * instead of building up a backlog.
 */
class MjpegServer(
    private val frames: StateFlow<ByteArray?>,
    private val port: Int,
) {
    private var serverSocket: ServerSocket? = null
    private var scope: CoroutineScope? = null
    private val sockets = Collections.synchronizedSet(mutableSetOf<Socket>())

    private val _viewers = MutableStateFlow(0)

    /** Number of open /stream connections plus snapshot requests in progress. */
    val viewers: StateFlow<Int> = _viewers.asStateFlow()

    /** The port actually bound (useful when started with port 0). */
    val boundPort: Int get() = serverSocket?.localPort ?: -1

    @Throws(IOException::class)
    fun start() {
        check(serverSocket == null) { "already started" }
        val ss = ServerSocket()
        ss.reuseAddress = true
        ss.bind(InetSocketAddress(port))
        serverSocket = ss
        val sc = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope = sc
        sc.launch {
            while (isActive) {
                val client = try {
                    ss.accept()
                } catch (e: IOException) {
                    break // socket closed by stop()
                }
                sockets += client
                sc.launch {
                    try {
                        handle(client)
                    } catch (_: Exception) {
                        // The client went away or sent garbage; nothing to do.
                    } finally {
                        sockets -= client
                        runCatching { client.close() }
                    }
                }
            }
        }
    }

    fun stop() {
        runCatching { serverSocket?.close() }
        serverSocket = null
        synchronized(sockets) {
            sockets.forEach { runCatching { it.close() } }
            sockets.clear()
        }
        scope?.cancel()
        scope = null
        _viewers.value = 0
    }

    private suspend fun handle(socket: Socket) {
        socket.tcpNoDelay = true
        socket.soTimeout = 10_000
        val input = socket.getInputStream().bufferedReader(Charsets.ISO_8859_1)
        val requestLine = input.readLine() ?: return
        // Skip the headers; nothing in them is needed.
        while (true) {
            val line = input.readLine() ?: break
            if (line.isEmpty()) break
        }
        val parts = requestLine.split(' ')
        val method = parts.getOrNull(0) ?: ""
        val path = parts.getOrNull(1)?.substringBefore('?') ?: "/"
        val out = BufferedOutputStream(socket.getOutputStream(), 64 * 1024)

        if (method != "GET" && method != "HEAD") {
            writeSimple(out, "405 Method Not Allowed", "text/plain", "Method not allowed".toByteArray())
            return
        }
        when (path) {
            "/", "/index.html" -> writeSimple(out, "200 OK", "text/html; charset=utf-8", indexHtml().toByteArray())
            "/obs" -> writeSimple(out, "200 OK", "text/html; charset=utf-8", OBS_HTML.toByteArray())
            "/stream", "/video", "/stream.mjpg", "/stream.mjpeg", "/mjpeg" -> stream(socket, out)
            "/snapshot.jpg", "/shot.jpg", "/snapshot" -> snapshot(out)
            "/favicon.ico" -> writeSimple(out, "204 No Content", "text/plain", ByteArray(0))
            else -> writeSimple(out, "404 Not Found", "text/plain", "Not found".toByteArray())
        }
    }

    private suspend fun stream(socket: Socket, out: OutputStream) {
        socket.soTimeout = 0
        out.write(
            ("HTTP/1.1 200 OK\r\n" +
                "Content-Type: multipart/x-mixed-replace; boundary=$BOUNDARY\r\n" +
                "Cache-Control: no-cache, no-store, must-revalidate\r\n" +
                "Pragma: no-cache\r\n" +
                "Expires: 0\r\n" +
                "Access-Control-Allow-Origin: *\r\n" +
                "Connection: close\r\n\r\n").toByteArray(Charsets.ISO_8859_1)
        )
        out.flush()
        _viewers.update { it + 1 }
        try {
            frames.filterNotNull().collect { jpeg ->
                out.write(
                    ("--$BOUNDARY\r\n" +
                        "Content-Type: image/jpeg\r\n" +
                        "Content-Length: ${jpeg.size}\r\n\r\n").toByteArray(Charsets.ISO_8859_1)
                )
                out.write(jpeg)
                out.write(CRLF)
                out.flush()
            }
        } finally {
            _viewers.update { (it - 1).coerceAtLeast(0) }
        }
    }

    private suspend fun snapshot(out: OutputStream) {
        val previous = frames.value
        _viewers.update { it + 1 } // tells the camera to produce frames
        val jpeg = try {
            withTimeoutOrNull(3_000) { frames.first { it != null && it !== previous } } ?: previous
        } finally {
            _viewers.update { (it - 1).coerceAtLeast(0) }
        }
        if (jpeg == null) {
            writeSimple(out, "503 Service Unavailable", "text/plain", "No frame yet".toByteArray())
        } else {
            writeSimple(out, "200 OK", "image/jpeg", jpeg)
        }
    }

    private fun writeSimple(out: OutputStream, status: String, contentType: String, body: ByteArray) {
        out.write(
            ("HTTP/1.1 $status\r\n" +
                "Content-Type: $contentType\r\n" +
                "Content-Length: ${body.size}\r\n" +
                "Cache-Control: no-cache\r\n" +
                "Access-Control-Allow-Origin: *\r\n" +
                "Connection: close\r\n\r\n").toByteArray(Charsets.ISO_8859_1)
        )
        out.write(body)
        out.flush()
    }

    private fun indexHtml(): String = """
        <!DOCTYPE html>
        <html lang="en"><head><meta charset="utf-8">
        <meta name="viewport" content="width=device-width,initial-scale=1">
        <title>DeskCam</title>
        <style>
          body{margin:0;background:#0e1116;color:#e6e6e6;font:15px system-ui,sans-serif;display:flex;flex-direction:column;align-items:center}
          img{max-width:100vw;max-height:80vh;margin-top:16px;border-radius:8px;background:#000}
          code{background:#1c2129;padding:2px 6px;border-radius:4px}
          .tips{max-width:720px;padding:8px 16px;line-height:1.6}
        </style></head>
        <body>
          <img src="/stream" alt="DeskCam live stream">
          <div class="tips">
            <p><b>Stream URL:</b> <code id="u"></code> · <a href="/snapshot.jpg" style="color:#4fc3f7">snapshot</a></p>
            <p><b>Use it as a webcam (OBS):</b> Sources → + → <i>Browser</i> → URL: <code id="o"></code>,
            width/height = the stream resolution (e.g. 1280 × 720). Then click <i>Start Virtual Camera</i> and pick
            “OBS Virtual Camera” in Zoom, Teams, Meet or Discord. (Avoid <i>Media Source</i>: it buffers MJPEG and lags.)</p>
          </div>
          <script>
            document.getElementById('u').textContent = location.origin + '/stream';
            document.getElementById('o').textContent = location.origin + '/obs';
          </script>
        </body></html>
    """.trimIndent()

    companion object {
        const val BOUNDARY = "deskcamframe"

        /**
         * A page with only the video, for an OBS Browser source. Chromium shows each MJPEG frame as it
         * arrives. OBS's Media Source (FFmpeg) instead buffers the stream and plays it at an assumed
         * fixed frame rate, which adds growing lag.
         * If the stream drops (for example the phone switches camera), the image reconnects automatically.
         */
        private val OBS_HTML = """
            <!DOCTYPE html>
            <html><head><meta charset="utf-8"><title>DeskCam OBS</title>
            <style>
              html,body{margin:0;width:100%;height:100%;overflow:hidden;background:#000}
              img{width:100%;height:100%;object-fit:contain;display:block}
            </style></head>
            <body><img id="v" alt="">
            <script>
              const v = document.getElementById('v');
              const connect = () => { v.src = '/stream?t=' + Date.now(); };
              v.onerror = () => setTimeout(connect, 1000);
              connect();
            </script></body></html>
        """.trimIndent()
        private val CRLF = "\r\n".toByteArray()
    }
}
