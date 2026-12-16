package com.homelab.deskcam.music

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** A minimal blocking HTTP client on [HttpURLConnection]; call from Dispatchers.IO. */
internal object Http {
    /** Generic client name only: no personal details are sent to third parties. */
    const val USER_AGENT = "DeskCam/1.0"

    class Response(val code: Int, val body: String, private val headers: Map<String, List<String>>) {
        fun header(name: String): String? =
            headers.entries.firstOrNull { it.key?.equals(name, ignoreCase = true) == true }?.value?.firstOrNull()
    }

    fun form(vararg pairs: Pair<String, String>): String =
        pairs.joinToString("&") { (k, v) -> "${enc(k)}=${enc(v)}" }

    fun enc(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    @Throws(IOException::class)
    fun request(
        url: String,
        method: String = "GET",
        headers: Map<String, String> = emptyMap(),
        formBody: String? = null,
        timeoutMs: Int = 10_000,
    ): Response {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = method
            c.connectTimeout = timeoutMs
            c.readTimeout = timeoutMs
            c.setRequestProperty("User-Agent", USER_AGENT)
            c.setRequestProperty("Accept", "application/json")
            headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            if (formBody != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                c.outputStream.use { it.write(formBody.toByteArray()) }
            }
            val code = c.responseCode
            val stream = if (code >= 400) c.errorStream else c.inputStream
            val body = stream?.use { it.readBytes().toString(Charsets.UTF_8) } ?: ""
            return Response(code, body, c.headerFields.filterKeys { it != null })
        } finally {
            c.disconnect()
        }
    }

    @Throws(IOException::class)
    fun bytes(url: String, timeoutMs: Int = 10_000): ByteArray {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = timeoutMs
            c.readTimeout = timeoutMs
            c.setRequestProperty("User-Agent", USER_AGENT)
            if (c.responseCode != 200) throw IOException("HTTP ${c.responseCode}")
            return c.inputStream.use { it.readBytes() }
        } finally {
            c.disconnect()
        }
    }
}
