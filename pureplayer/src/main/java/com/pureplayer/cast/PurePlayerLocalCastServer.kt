package com.pureplayer.cast

import android.content.Context
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.PowerManager
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Lightweight HTTP Range-capable server to stream local `file://` or `content://` videos
 * to Google Cast devices on the local LAN.
 */
class PurePlayerLocalCastServer(
    private val context: Context,
    private val transcoder: CastTranscoder? = null,
) {

    private var serverSocket: ServerSocket? = null
    private var executor: ExecutorService? = null
    @Volatile
    private var running = false
    @Volatile
    private var currentUri: Uri? = null
    @Volatile
    private var currentHeaders: Map<String, String> = emptyMap()
    @Volatile
    private var activeBaseUrl: String = ""
    @Volatile
    private var currentStartMs: Long = 0L
    @Volatile
    private var useTranscode: Boolean = false
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectionPool(ConnectionPool(8, 2, TimeUnit.MINUTES))
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .build()
    }

    private fun acquireLocks() {
        runCatching {
            val pm = context.applicationContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
            if (wakeLock == null && pm != null) {
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PurePlayer:CastProxy").apply {
                    setReferenceCounted(false)
                    acquire(4 * 60 * 60 * 1000L)
                }
            }
            val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            if (wifiLock == null && wm != null) {
                val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                } else {
                    @Suppress("DEPRECATION")
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF
                }
                wifiLock = wm.createWifiLock(mode, "PurePlayer:CastWifi").apply {
                    setReferenceCounted(false)
                    acquire()
                }
            }
        }
    }

    private fun releaseLocks() {
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        runCatching { if (wifiLock?.isHeld == true) wifiLock?.release() }
        wakeLock = null
        wifiLock = null
    }

    fun start(uri: Uri, headers: Map<String, String> = emptyMap(), startMs: Long = 0L): String? {
        stop(keepService = true)
        currentUri = uri
        currentHeaders = headers
        currentStartMs = startMs.coerceAtLeast(0L)
        useTranscode = transcoder?.needsTranscode(uri.toString(), guessMimeType(uri.toString())) == true
        return try {
            acquireLocks()
            CastKeepAliveService.start(context)
            val socket = ServerSocket(0)
            serverSocket = socket
            running = true
            val pool = Executors.newCachedThreadPool()
            executor = pool
            pool.execute { acceptLoop(socket) }
            val host = getLocalIpAddress(context) ?: "127.0.0.1"
            activeBaseUrl = "http://$host:${socket.localPort}"
            val lower = uri.toString().substringBefore('?').substringBefore('#').lowercase()
            val pathSuffix = when {
                useTranscode -> "video.mp4"
                lower.endsWith(".m3u8") -> "video.m3u8"
                lower.endsWith(".mkv") -> "video.mkv"
                lower.endsWith(".webm") -> "video.webm"
                else -> "video.mp4"
            }
            "$activeBaseUrl/$pathSuffix"
        } catch (_: Exception) {
            stop()
            null
        }
    }

    fun stop(keepService: Boolean = false) {
        running = false
        if (!keepService) {
            releaseLocks()
            CastKeepAliveService.stop(context)
        }
        runCatching { transcoder?.stop() }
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
                executor?.execute {
                    try {
                        handleClient(client)
                    } catch (_: IOException) {
                        // Normal when Cast receiver closes a Range probe socket early (Broken pipe)
                    } catch (t: Throwable) {
                        android.util.Log.w("PurePlayerLocalCastServer", "Client handler error: ${t.message}")
                    }
                }
            } catch (_: IOException) {
                if (!running) break
            }
        }
    }

    private fun handleClient(client: Socket) {
        client.use { socket ->
            runCatching {
                socket.tcpNoDelay = true
                socket.soTimeout = 30_000
                socket.sendBufferSize = 256 * 1024
            }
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
            if (requestLine.startsWith("OPTIONS", ignoreCase = true)) {
                val out = socket.getOutputStream()
                val preflight = "HTTP/1.1 204 No Content\r\n" +
                    "Access-Control-Allow-Origin: *\r\n" +
                    "Access-Control-Allow-Methods: GET, HEAD, OPTIONS\r\n" +
                    "Access-Control-Allow-Headers: Range, Content-Type\r\n" +
                    "Access-Control-Expose-Headers: Content-Range, Content-Length, Accept-Ranges\r\n" +
                    "Connection: close\r\n\r\n"
                out.write(preflight.toByteArray(Charsets.UTF_8))
                out.flush()
                return
            }
            val isHead = requestLine.startsWith("HEAD", ignoreCase = true)
            if (useTranscode && transcoder != null) {
                serveTranscoded(socket, uri.toString(), currentHeaders, currentStartMs, isHead)
                return
            }
            val mimeType = if (uri.scheme == "http" || uri.scheme == "https") {
                guessMimeType(uri.toString())
            } else {
                context.contentResolver.getType(uri) ?: guessMimeType(uri.toString())
            }

            if (uri.scheme == "http" || uri.scheme == "https") {
                val reqTarget = requestLine.split(" ").getOrNull(1).orEmpty()
                val targetUrl = if (reqTarget.startsWith("/proxy?u=")) {
                    URLDecoder.decode(reqTarget.removePrefix("/proxy?u="), "UTF-8")
                } else {
                    uri.toString()
                }
                android.util.Log.d("PurePlayerLocalCastServer", "REQ $requestLine -> $targetUrl")
                serveRemoteHttp(socket, targetUrl, currentHeaders, guessMimeType(targetUrl), rangeHeader, isHead)
                return
            }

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

    private fun serveTranscoded(
        socket: Socket,
        inputUri: String,
        headers: Map<String, String>,
        startMs: Long,
        isHead: Boolean,
    ) {
        val out = socket.getOutputStream()
        val resp = "HTTP/1.1 200 OK\r\n" +
            "Content-Type: video/mp4\r\n" +
            "Accept-Ranges: none\r\n" +
            "Access-Control-Allow-Origin: *\r\n" +
            "Connection: close\r\n\r\n"
        out.write(resp.toByteArray(Charsets.UTF_8))
        if (isHead) {
            out.flush()
            return
        }
        val stream = transcoder?.startStream(inputUri, headers, startMs) ?: return
        stream.use { input ->
            val buf = ByteArray(128 * 1024)
            var read = input.read(buf)
            while (read != -1 && running) {
                out.write(buf, 0, read)
                read = input.read(buf)
            }
        }
        out.flush()
    }

    private fun serveRemoteHttp(
        socket: Socket,
        remoteUrl: String,
        reqHeaders: Map<String, String>,
        fallbackMimeType: String,
        rangeHeader: String?,
        isHead: Boolean,
    ) {
        val reqBuilder = Request.Builder().url(remoteUrl)
        if (isHead) reqBuilder.head() else reqBuilder.get()
        reqHeaders.forEach { (k, v) -> reqBuilder.header(k, v) }
        if (!rangeHeader.isNullOrBlank()) {
            reqBuilder.header("Range", rangeHeader)
        }
        val call = httpClient.newCall(reqBuilder.build())
        try {
            call.execute().use { response ->
                val code = response.code
                if (!response.isSuccessful) {
                    android.util.Log.w("PurePlayerLocalCastServer", "Upstream HTTP $code for $remoteUrl")
                }
                val body = response.body
                val rawCt = response.header("Content-Type")?.substringBefore(';')?.trim().orEmpty()
                val cleanRemote = remoteUrl.substringBefore('?').substringBefore('#').lowercase()
                val isPlaylist = rawCt.contains("mpegurl", ignoreCase = true) || cleanRemote.endsWith(".m3u8")
                val isSubtitle = cleanRemote.endsWith(".vtt") || cleanRemote.endsWith(".srt") ||
                    rawCt.equals("text/vtt", ignoreCase = true)
                val isFmp4Segment = cleanRemote.contains(".m4s") || cleanRemote.contains("init.mp4")
                val isDisguisedCt = !isSubtitle && (
                    rawCt.startsWith("image/", ignoreCase = true) ||
                    rawCt.startsWith("text/", ignoreCase = true) ||
                    rawCt.startsWith("font/", ignoreCase = true) ||
                    rawCt.contains("javascript", ignoreCase = true) ||
                    rawCt.contains("ecmascript", ignoreCase = true) ||
                    rawCt == "application/octet-stream" ||
                    rawCt.isBlank()
                )
                val contentType = when {
                    isPlaylist -> "application/vnd.apple.mpegurl"
                    cleanRemote.endsWith(".vtt") || rawCt.equals("text/vtt", ignoreCase = true) -> "text/vtt"
                    cleanRemote.endsWith(".srt") -> "application/x-subrip"
                    isDisguisedCt -> when {
                        isFmp4Segment && cleanRemote.contains("audio") -> "audio/mp4"
                        isFmp4Segment -> "video/mp4"
                        fallbackMimeType != "video/mp4" -> fallbackMimeType
                        else -> "video/mp2t"
                    }
                    else -> rawCt
                }
                val contentLen = response.header("Content-Length")
                val contentRange = response.header("Content-Range")
                val acceptRanges = response.header("Accept-Ranges") ?: "bytes"

                if (!isHead && response.isSuccessful && isPlaylist && body != null) {
                    val rawPlaylist = body.string()
                    val baseUri = URI(remoteUrl)
                    val rewritten = rawPlaylist.lines().joinToString("\n") { line ->
                        val trimmed = line.trim()
                        when {
                            trimmed.isEmpty() -> line
                            trimmed.startsWith("#") -> {
                                Regex("""URI="([^"]+)"""").replace(line) { m ->
                                    val resolved = runCatching { baseUri.resolve(m.groupValues[1]).toString() }.getOrDefault(m.groupValues[1])
                                    """URI="$activeBaseUrl/proxy?u=${URLEncoder.encode(resolved, "UTF-8")}""""
                                }
                            }
                            else -> {
                                val resolved = runCatching { baseUri.resolve(trimmed).toString() }.getOrDefault(trimmed)
                                "$activeBaseUrl/proxy?u=${URLEncoder.encode(resolved, "UTF-8")}"
                            }
                        }
                    }
                    val bytes = rewritten.toByteArray(Charsets.UTF_8)
                    val out = socket.getOutputStream()
                    val respHeaders = buildString {
                        append("HTTP/1.1 200 OK\r\n")
                        append("Content-Type: application/vnd.apple.mpegurl\r\n")
                        append("Content-Length: ${bytes.size}\r\n")
                        append("Access-Control-Allow-Origin: *\r\n")
                        append("Connection: close\r\n\r\n")
                    }
                    out.write(respHeaders.toByteArray(Charsets.UTF_8))
                    out.write(bytes)
                    out.flush()
                    return
                }

                val out = socket.getOutputStream()
                val respHeaders = buildString {
                    append("HTTP/1.1 $code ${response.message.ifBlank { "OK" }}\r\n")
                    append("Content-Type: $contentType\r\n")
                    append("Accept-Ranges: $acceptRanges\r\n")
                    if (!contentLen.isNullOrBlank()) append("Content-Length: $contentLen\r\n")
                    if (!contentRange.isNullOrBlank()) append("Content-Range: $contentRange\r\n")
                    append("Access-Control-Allow-Origin: *\r\n")
                    append("Access-Control-Expose-Headers: Content-Range, Content-Length, Accept-Ranges\r\n")
                    append("Connection: close\r\n\r\n")
                }
                out.write(respHeaders.toByteArray(Charsets.UTF_8))

                if (!isHead && response.isSuccessful && body != null) {
                    body.byteStream().use { input ->
                        val buf = ByteArray(128 * 1024)
                        var read = input.read(buf)
                        while (read != -1 && running) {
                            out.write(buf, 0, read)
                            read = input.read(buf)
                        }
                    }
                }
                out.flush()
            }
        } catch (e: IOException) {
            call.cancel()
            throw e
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
        val lower = path.substringBefore('?').substringBefore('#').lowercase()
        return when {
            lower.endsWith(".mkv") -> "video/x-matroska"
            lower.endsWith(".webm") -> "video/webm"
            lower.endsWith(".m3u8") -> "application/x-mpegURL"
            lower.endsWith(".mpd") -> "application/dash+xml"
            lower.endsWith(".vtt") -> "text/vtt"
            lower.endsWith(".srt") -> "application/x-subrip"
            else -> "video/mp4"
        }
    }

    @Suppress("DEPRECATION")
    private fun getLocalIpAddress(context: Context): String? {
        // Prefer Wi-Fi IP first so cellular (rmnet) or VPN (tun0) interfaces aren't picked over LAN
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val ipInt = wifi?.connectionInfo?.ipAddress ?: 0
        if (ipInt != 0) {
            return "${ipInt and 0xff}.${ipInt shr 8 and 0xff}.${ipInt shr 16 and 0xff}.${ipInt shr 24 and 0xff}"
        }
        try {
            val all = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            val ordered = all.sortedByDescending { it.name.startsWith("wlan", ignoreCase = true) }
            for (intf in ordered) {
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
        return null
    }
}
