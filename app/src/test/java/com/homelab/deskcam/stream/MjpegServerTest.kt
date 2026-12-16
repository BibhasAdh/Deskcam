package com.homelab.deskcam.stream

import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.Socket

class MjpegServerTest {
    private val frame = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2, 3, 0xFF.toByte(), 0xD9.toByte())
    private val frames = MutableStateFlow<ByteArray?>(frame)
    private lateinit var server: MjpegServer

    @Before
    fun setUp() {
        server = MjpegServer(frames, 0)
        server.start()
    }

    @After
    fun tearDown() = server.stop()

    private fun request(path: String): Socket {
        val s = Socket("127.0.0.1", server.boundPort)
        s.soTimeout = 5_000
        s.getOutputStream().write("GET $path HTTP/1.1\r\nHost: test\r\n\r\n".toByteArray())
        s.getOutputStream().flush()
        return s
    }

    /** Reads until [marker] has been seen [times] times, or the stream ends. */
    private fun readUntil(input: InputStream, marker: String, times: Int = 1): String {
        val buf = ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b < 0) break
            buf.write(b)
            val text = buf.toString(Charsets.ISO_8859_1.name())
            if (text.windowed(marker.length).count { it == marker } >= times) break
        }
        return buf.toString(Charsets.ISO_8859_1.name())
    }

    @Test
    fun streamSendsMultipartHeadersAndFrames() {
        request("/stream").use { s ->
            val text = readUntil(s.getInputStream(), "Content-Length: ${frame.size}\r\n\r\n")
            assertTrue(text, text.startsWith("HTTP/1.1 200 OK\r\n"))
            assertTrue(text, text.contains("Content-Type: multipart/x-mixed-replace; boundary=${MjpegServer.BOUNDARY}\r\n"))
            assertTrue(text, text.contains("--${MjpegServer.BOUNDARY}\r\nContent-Type: image/jpeg\r\n"))

            // The JPEG bytes follow the part headers.
            val body = ByteArray(frame.size)
            var read = 0
            while (read < body.size) read += s.getInputStream().read(body, read, body.size - read)
            assertTrue(body.contentEquals(frame))

            // A new frame is pushed to the client.
            frames.value = byteArrayOf(9, 9)
            val next = readUntil(s.getInputStream(), "Content-Length: 2\r\n\r\n")
            assertTrue(next, next.contains("--${MjpegServer.BOUNDARY}"))
        }
    }

    @Test
    fun viewerCountTracksStreamClients() {
        request("/stream").use { s ->
            readUntil(s.getInputStream(), "Content-Length:")
            waitFor { server.viewers.value == 1 }
        }
        // A disconnect is detected on the next write, so keep producing frames like the camera does.
        var i = 0
        waitFor {
            frames.value = byteArrayOf((i++).toByte())
            server.viewers.value == 0
        }
    }

    @Test
    fun snapshotReturnsJpeg() {
        request("/snapshot.jpg").use { s ->
            val all = s.getInputStream().readBytes()
            val text = String(all, Charsets.ISO_8859_1)
            assertTrue(text, text.startsWith("HTTP/1.1 200 OK"))
            assertTrue(text, text.contains("Content-Type: image/jpeg"))
            val body = all.copyOfRange(all.size - frame.size, all.size)
            assertTrue(body.contentEquals(frame))
        }
    }

    @Test
    fun indexAndNotFound() {
        request("/").use { s ->
            val text = String(s.getInputStream().readBytes(), Charsets.UTF_8)
            assertTrue(text.startsWith("HTTP/1.1 200 OK"))
            assertTrue(text.contains("<img src=\"/stream\""))
        }
        request("/obs").use { s ->
            val text = String(s.getInputStream().readBytes(), Charsets.UTF_8)
            assertTrue(text.startsWith("HTTP/1.1 200 OK"))
            assertTrue(text.contains("'/stream?t='"))
        }
        request("/nope").use { s ->
            val text = String(s.getInputStream().readBytes(), Charsets.UTF_8)
            assertTrue(text.startsWith("HTTP/1.1 404"))
        }
    }

    private fun waitFor(cond: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 5_000
        while (!cond()) {
            if (System.currentTimeMillis() > deadline) throw AssertionError("condition not met")
            Thread.sleep(20)
        }
    }
}
