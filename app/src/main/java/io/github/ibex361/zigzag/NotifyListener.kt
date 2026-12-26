package io.github.ibex361.zigzag

import android.util.Log
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import kotlin.concurrent.thread

/**
 * Receives alert notifications from the engine (engine-overlay/notify.js) on a loopback port and shows them as real
 * Android notifications. A random per-start token is required so other apps on the phone cannot post alerts.
 * Deliberately tiny: it understands exactly one request, POST /notify with a small JSON body.
 */
class NotifyListener(private val token: String, private val onAlert: (title: String, text: String) -> Unit) {
    private val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
    val port: Int get() = server.localPort

    fun start() {
        thread(name = "notify-listener", isDaemon = true) {
            while (!server.isClosed) {
                try {
                    val s = server.accept()
                    thread(name = "notify-conn", isDaemon = true) { handle(s) }
                } catch (_: IOException) {
                    // closed
                }
            }
        }
    }

    fun stop() = try { server.close() } catch (_: IOException) {}

    private fun handle(s: Socket) {
        s.use {
            try {
                s.soTimeout = 5000
                val input = s.getInputStream()
                val head = readHead(input) ?: return reply(s, 400, "bad request")
                val lines = head.split("\r\n")
                val (method, path) = lines[0].split(" ").let { (it.getOrNull(0) ?: "") to (it.getOrNull(1) ?: "") }
                val headers = lines.drop(1).mapNotNull { l -> l.indexOf(':').takeIf { it > 0 }?.let { l.substring(0, it).trim().lowercase() to l.substring(it + 1).trim() } }.toMap()
                if (method != "POST" || path != "/notify") return reply(s, 404, "not found")
                val auth = headers["authorization"].orEmpty()
                if (!MessageDigest.isEqual(auth.toByteArray(), "Bearer $token".toByteArray())) return reply(s, 401, "unauthorized")
                val len = headers["content-length"]?.toIntOrNull() ?: return reply(s, 411, "length required")
                if (len < 0 || len > MAX_BODY) return reply(s, 413, "too large")
                val body = ByteArray(len)
                var got = 0
                while (got < len) {
                    val n = input.read(body, got, len - got)
                    if (n < 0) return reply(s, 400, "short body")
                    got += n
                }
                val json = JSONObject(String(body, Charsets.UTF_8))
                val title = json.optString("title", "Price alert").take(80)
                val text = json.optString("text", "").take(500)
                onAlert(title, text)
                reply(s, 200, "ok")
            } catch (e: Exception) {
                Log.w(TAG, "notify request failed: ${e.message}")
            }
        }
    }

    /** The request head up to the blank line, or null if it is missing or too long. */
    private fun readHead(input: InputStream): String? {
        val buf = ByteArrayOutputStream()
        var tail = 0
        while (buf.size() < MAX_HEAD) {
            val b = input.read()
            if (b < 0) return null
            buf.write(b)
            tail = when {
                b == '\r'.code && (tail == 0 || tail == 2) -> tail + 1
                b == '\n'.code && (tail == 1 || tail == 3) -> tail + 1
                else -> 0
            }
            if (tail == 4) return String(buf.toByteArray(), Charsets.ISO_8859_1).removeSuffix("\r\n\r\n")
        }
        return null
    }

    private fun reply(s: Socket, code: Int, text: String) {
        val reason = if (code == 200) "OK" else "Error"
        val body = text.toByteArray()
        s.getOutputStream().apply {
            write("HTTP/1.1 $code $reason\r\nContent-Type: text/plain\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray())
            write(body)
            flush()
        }
    }

    private companion object {
        const val TAG = "FxNotify"
        const val MAX_HEAD = 8192
        const val MAX_BODY = 16384
    }
}
