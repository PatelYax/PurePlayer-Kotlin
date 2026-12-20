package com.pureplayer.cast

import android.content.Context
import android.net.Uri
import android.net.wifi.WifiManager
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Lightweight HTTP Range-capable server to stream local `file://` or `content://` videos
 * to Google Cast devices on the local LAN.
 */
class PurePlayerLocalCastServer(private val context: Context) {

    private var serverSocket: ServerSocket? = null
    private var executor: ExecutorService? = null
    @Volatile
    private var running = false
    @Volatile
    private var currentUri: Uri? = null

    fun start(uri: Uri): String? {
        stop()
        currentUri = uri
        return try {
            val socket = ServerSocket(0)
            serverSocket = socket
            running = true
            val pool = Executors.newCachedThreadPool()
            executor = pool
            pool.execute { acceptLoop(socket) }
            val host = getLocalIpAddress(context) ?: "127.0.0.1"
            "http://$host:${socket.localPort}/video"
        } catch (_: Exception) {
            stop()
            null
        }
    }

    fun stop() {
        running = false
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
        serverSocket = null
        executor?.shutdownNow()
        executor = null
    }

    private fun acceptLoop(server: ServerSocket) {
        while (running && !server.isClosed) {
            try {
                val client = server.accept()
                executor?.execute { handleClient(client) }
            } catch (_: IOException) {
                if (!running) break
            }
        }
    }

    private fun handleClient(client: Socket) {
        client.use { socket ->
            val input = socket.getInputStream().bufferedReader()
            val requestLine = input.readLine() ?: return
            var rangeHeader: String? = null
            var line = input.readLine()
            while (!line.isNullOrEmpty()) {
                if (line.startsWith("Range:", ignoreCase = true)) {
                    rangeHeader = line.substringAfter(":").trim()
                }
                line = input.readLine()
            }

            val uri = currentUri ?: return
            val isHead = requestLine.startsWith("HEAD", ignoreCase = true)
            val mimeType = context.contentResolver.getType(uri) ?: guessMimeType(uri.toString())

            val file = if (uri.scheme == "file" || uri.scheme == null) {
                uri.path?.let { File(it) }
            } else {
                null
            }

            if (file != null && file.exists()) {
                serveFile(socket, file, mimeType, rangeHeader, isHead)
            } else {
                serveContentUri(socket, uri, mimeType, isHead)
            }
        }
    }

    private fun serveFile(
        socket: Socket,
        file: File,
        mimeType: String,
        rangeHeader: String?,
        isHead: Boolean,
    ) {
        val totalLen = file.length()
        var start = 0L
        var end = totalLen - 1
        var isPartial = false

        if (rangeHeader != null && rangeHeader.startsWith("bytes=")) {
            val spec = rangeHeader.removePrefix("bytes=").split("-")
            start = spec.getOrNull(0)?.toLongOrNull() ?: 0L
            end = spec.getOrNull(1)?.takeIf { it.isNotEmpty() }?.toLongOrNull() ?: (totalLen - 1)
            end = end.coerceAtMost(totalLen - 1)
            if (start <= end && start < totalLen) {
                isPartial = true
            }
        }

        val contentLen = (end - start + 1).coerceAtLeast(0L)
        val out = socket.getOutputStream()
        val headers = buildString {
            append(if (isPartial) "HTTP/1.1 206 Partial Content\r\n" else "HTTP/1.1 200 OK\r\n")
            append("Content-Type: $mimeType\r\n")
            append("Accept-Ranges: bytes\r\n")
            append("Content-Length: $contentLen\r\n")
            if (isPartial) {
                append("Content-Range: bytes $start-$end/$totalLen\r\n")
            }
            append("Access-Control-Allow-Origin: *\r\n")
            append("Connection: close\r\n\r\n")
        }
        out.write(headers.toByteArray(Charsets.UTF_8))

        if (!isHead && contentLen > 0) {
            RandomAccessFile(file, "r").use { raf ->
                raf.seek(start)
                val buf = ByteArray(64 * 1024)
                var remaining = contentLen
                while (remaining > 0) {
                    val read = raf.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
                    if (read == -1) break
                    out.write(buf, 0, read)
                    remaining -= read
                }
            }
        }
        out.flush()
    }

    private fun serveContentUri(socket: Socket, uri: Uri, mimeType: String, isHead: Boolean) {
        val out = socket.getOutputStream()
        val afd = context.contentResolver.openAssetFileDescriptor(uri, "r") ?: return
        afd.use { descriptor ->
            val len = descriptor.length
            val headers = buildString {
                append("HTTP/1.1 200 OK\r\n")
                append("Content-Type: $mimeType\r\n")
                if (len > 0) append("Content-Length: $len\r\n")
                append("Access-Control-Allow-Origin: *\r\n")
                append("Connection: close\r\n\r\n")
            }
            out.write(headers.toByteArray(Charsets.UTF_8))
            if (!isHead) {
                FileInputStream(descriptor.fileDescriptor).use { fis ->
                    val buf = ByteArray(64 * 1024)
                    var read = fis.read(buf)
                    while (read != -1) {
                        out.write(buf, 0, read)
                        read = fis.read(buf)
                    }
                }
            }
            out.flush()
        }
    }

    private fun guessMimeType(path: String): String {
        val lower = path.lowercase()
        return when {
            lower.endsWith(".mkv") -> "video/x-matroska"
            lower.endsWith(".webm") -> "video/webm"
            lower.endsWith(".m3u8") -> "application/x-mpegURL"
            lower.endsWith(".mpd") -> "application/dash+xml"
            else -> "video/mp4"
        }
    }

    @Suppress("DEPRECATION")
    private fun getLocalIpAddress(context: Context): String? {
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val intf = interfaces.nextElement()
                if (!intf.isUp || intf.isLoopback) continue
                val addrs = intf.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        return addr.hostAddress
                    }
                }
            }
        } catch (_: Exception) {
        }
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val ipInt = wifi?.connectionInfo?.ipAddress ?: 0
        if (ipInt != 0) {
            return "${ipInt and 0xff}.${ipInt shr 8 and 0xff}.${ipInt shr 16 and 0xff}.${ipInt shr 24 and 0xff}"
        }
        return null
    }
}
