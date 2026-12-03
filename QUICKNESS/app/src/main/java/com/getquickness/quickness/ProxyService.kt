package com.getquickness.quickness

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.URI
import java.nio.charset.StandardCharsets
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Runs the local HTTP CONNECT proxy as an Android foreground service. */
class ProxyService : Service() {
    private val running = AtomicBoolean(false)
    private val activeConnections = AtomicInteger(0)
    private val uploadedBytes = AtomicLong(0)
    private val downloadedBytes = AtomicLong(0)
    private val sockets = ConcurrentHashMap.newKeySet<Socket>()
    private val workers = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "quickness-tunnel").apply { isDaemon = true }
    }
    private val httpClient by lazy {
        OkHttpClient.Builder()
            .pingInterval(30, TimeUnit.SECONDS)
            .build()
    }

    @Volatile private var listener: ServerSocket? = null
    @Volatile private var workerUrl: String? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopProxy()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf(startId)
            return START_NOT_STICKY
        }

        startForegroundCompat()
        val suppliedUrl = intent?.getStringExtra(EXTRA_URL).orEmpty()
        if (suppliedUrl.isBlank()) {
            setPhase(ProxyPhase.ERROR)
            log("Worker URL is missing", error = true)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf(startId)
            return START_NOT_STICKY
        }
        startProxy(suppliedUrl)
        return START_NOT_STICKY
    }

    private fun startForegroundCompat() {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "QUICKNESS proxy", NotificationManager.IMPORTANCE_LOW)
            )
        }

        val contentIntent = PendingIntent.getActivity(
            this,
            10,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = PendingIntent.getService(
            this,
            11,
            Intent(this, ProxyService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_upload_done)
            .setContentTitle("QUICKNESS proxy is active")
            .setContentText("Listening on 127.0.0.1:1080")
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(0, "Stop", stopIntent)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun startProxy(rawUrl: String) {
        val normalizedUrl = try {
            normalizeWorkerUrl(rawUrl)
        } catch (error: IllegalArgumentException) {
            setWorkerUrl(rawUrl)
            setPhase(ProxyPhase.ERROR)
            log(error.message ?: "Invalid Worker URL", error = true)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        if (!running.compareAndSet(false, true)) return

        workerUrl = normalizedUrl
        setWorkerUrl(rawUrl)
        setPhase(ProxyPhase.STARTING)
        log("Starting local proxy at 127.0.0.1:1080")

        Thread({
            try {
                val server = ServerSocket()
                server.reuseAddress = true
                server.bind(InetSocketAddress(InetAddress.getByName(LOOPBACK), PORT))
                server.soTimeout = 750
                listener = server
                setPhase(ProxyPhase.LISTENING)
                log("Listening on 127.0.0.1:1080")
                startSpeedSampler()

                while (running.get()) {
                    try {
                        val client = server.accept()
                        client.tcpNoDelay = true
                        sockets.add(client)
                        workers.execute { handleClient(client, normalizedUrl) }
                    } catch (_: SocketTimeoutException) {
                        // Periodically re-check the service stop flag.
                    } catch (error: SocketException) {
                        if (running.get()) throw error
                    }
                }
            } catch (error: Exception) {
                if (running.get()) {
                    setPhase(ProxyPhase.ERROR)
                    log("Proxy listener failed: ${error.message ?: error.javaClass.simpleName}", error = true)
                    stopProxy()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        }, "quickness-listener").apply {
            isDaemon = true
            start()
        }
    }

    private fun startSpeedSampler() {
        Thread({
            var previousUp = uploadedBytes.get()
            var previousDown = downloadedBytes.get()
            while (running.get()) {
                try {
                    Thread.sleep(1_000)
                } catch (_: InterruptedException) {
                    return@Thread
                }
                val currentUp = uploadedBytes.get()
                val currentDown = downloadedBytes.get()
                updateState {
                    it.copy(
                        uploadBytesPerSecond = (currentUp - previousUp).coerceAtLeast(0),
                        downloadBytesPerSecond = (currentDown - previousDown).coerceAtLeast(0),
                        activeConnections = activeConnections.get(),
                    )
                }
                previousUp = currentUp
                previousDown = currentDown
            }
        }, "quickness-speed").apply {
            isDaemon = true
            start()
        }
    }

    private fun handleClient(client: Socket, websocketUrl: String) {
        activeConnections.incrementAndGet()
        updateState { it.copy(activeConnections = activeConnections.get()) }
        try {
            val input = client.getInputStream()
            val output = client.getOutputStream()
            val requestHeaders = readHeaders(input)
            if (requestHeaders.isBlank()) return
            val requestLine = requestHeaders.lineSequence().firstOrNull().orEmpty().trim()
            val parts = requestLine.split(Regex("\\s+"))
            if (parts.size < 2 || !parts[0].equals("CONNECT", ignoreCase = true)) {
                writeHttpError(output, 501, "CONNECT method required")
                log("Rejected non-CONNECT local request")
                return
            }

            val destination = try {
                parseDestination(parts[1])
            } catch (error: IllegalArgumentException) {
                writeHttpError(output, 400, "Invalid CONNECT target")
                log("Rejected invalid CONNECT target", error = true)
                return
            }

            val opened = CountDownLatch(1)
            val handshakeError = AtomicReference<String?>(null)
            val outputLock = Any()
            val request = try {
                Request.Builder().url(websocketUrl).build()
            } catch (error: IllegalArgumentException) {
                writeHttpError(output, 502, "Invalid Worker URL")
                log("Invalid Worker URL: ${error.message}", error = true)
                return
            }

            val webSocket = httpClient.newWebSocket(
                request,
                object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) {
                        opened.countDown()
                        log("Worker WebSocket open · ${destination.host}:${destination.port}")
                    }

                    override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                        val data = bytes.toByteArray()
                        try {
                            synchronized(outputLock) {
                                output.write(data)
                                output.flush()
                            }
                            downloadedBytes.addAndGet(data.size.toLong())
                        } catch (_: IOException) {
                            client.closeQuietly()
                            webSocket.cancel()
                        }
                    }

                    override fun onMessage(webSocket: WebSocket, text: String) {
                        log("Worker sent an unexpected text frame", error = true)
                    }

                    override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                        webSocket.close(code, reason)
                    }

                    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                        handshakeError.set(t.message ?: "Worker WebSocket failed")
                        opened.countDown()
                        if (running.get() && !client.isClosed) {
                            log("Worker connection failed: ${t.message ?: t.javaClass.simpleName}", error = true)
                        }
                        client.closeQuietly()
                    }
                },
            )

            val connected = try {
                opened.await(15, TimeUnit.SECONDS)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                false
            }
            if (!connected || handshakeError.get() != null) {
                webSocket.cancel()
                writeHttpError(output, 502, "Worker WebSocket unavailable")
                log("Worker handshake timed out or failed", error = true)
                return
            }

            output.write("HTTP/1.1 200 Connection Established\r\n\r\n".toByteArray(StandardCharsets.US_ASCII))
            output.flush()
            log("CONNECT tunnel · ${destination.host}:${destination.port}")

            val buffer = ByteArray(4_096)
            while (running.get() && !client.isClosed) {
                val count = input.read(buffer)
                if (count < 0) break
                if (count == 0) continue
                val postcard = PostcardProtocol.encode(
                    sni = destination.host,
                    connectPort = destination.port,
                    payload = buffer.copyOf(count),
                )
                if (!webSocket.send(postcard)) {
                    log("Could not send postcard frame to Worker", error = true)
                    break
                }
                uploadedBytes.addAndGet(count.toLong())
            }
            webSocket.close(1000, "local client closed")
        } catch (error: Exception) {
            if (running.get() && error !is SocketException) {
                log("Local proxy connection ended: ${error.message ?: error.javaClass.simpleName}", error = true)
            }
        } finally {
            sockets.remove(client)
            client.closeQuietly()
            val remaining = activeConnections.decrementAndGet().coerceAtLeast(0)
            updateState { it.copy(activeConnections = remaining) }
        }
    }

    private fun readHeaders(input: java.io.InputStream): String {
        val bytes = ByteArrayOutputStream()
        val ending = byteArrayOf('\r'.code.toByte(), '\n'.code.toByte(), '\r'.code.toByte(), '\n'.code.toByte())
        var matched = 0
        while (bytes.size() < MAX_HEADER_BYTES) {
            val value = input.read()
            if (value < 0) break
            bytes.write(value)
            if (value.toByte() == ending[matched]) {
                matched++
                if (matched == ending.size) break
            } else {
                matched = if (value.toByte() == ending[0]) 1 else 0
            }
        }
        if (bytes.size() >= MAX_HEADER_BYTES) throw IOException("HTTP headers exceed limit")
        return bytes.toByteArray().toString(StandardCharsets.ISO_8859_1)
    }

    private fun parseDestination(target: String): Destination {
        val host: String
        val portText: String
        if (target.startsWith("[")) {
            val end = target.indexOf(']')
            require(end > 1 && target.getOrNull(end + 1) == ':') { "Malformed IPv6 CONNECT target" }
            host = target.substring(1, end)
            portText = target.substring(end + 2)
        } else {
            val colon = target.lastIndexOf(':')
            require(colon > 0 && colon < target.lastIndex) { "CONNECT target must include a port" }
            host = target.substring(0, colon)
            portText = target.substring(colon + 1)
        }
        val port = portText.toIntOrNull()
        require(!host.isBlank() && port != null && port in 1..65_535) { "Invalid host or port" }
        return Destination(host, port)
    }

    private fun normalizeWorkerUrl(raw: String): String {
        val trimmed = raw.trim()
        require(trimmed.isNotEmpty()) { "Enter a Cloudflare Worker URL" }
        val normalized = when {
            trimmed.startsWith("wss://", ignoreCase = true) -> trimmed
            trimmed.startsWith("https://", ignoreCase = true) -> "wss://${trimmed.substringAfter("://")}"
            trimmed.startsWith("ws://", ignoreCase = true) || trimmed.startsWith("http://", ignoreCase = true) ->
                throw IllegalArgumentException("Use a secure https:// or wss:// Worker URL")
            "://" in trimmed -> throw IllegalArgumentException("Worker URL must use https:// or wss://")
            else -> "wss://$trimmed"
        }
        val parsed = try {
            URI(normalized)
        } catch (_: Exception) {
            throw IllegalArgumentException("Worker URL is not valid")
        }
        require(parsed.scheme.equals("wss", ignoreCase = true) && !parsed.host.isNullOrBlank()) {
            "Worker URL must include a hostname and use secure WebSockets"
        }
        require(parsed.userInfo == null) { "Worker URL must not contain credentials" }
        return normalized
    }

    private fun writeHttpError(output: java.io.OutputStream, code: Int, reason: String) {
        val body = "HTTP/1.1 $code $reason\r\nConnection: close\r\nContent-Length: 0\r\n\r\n"
        try {
            output.write(body.toByteArray(StandardCharsets.US_ASCII))
            output.flush()
        } catch (_: IOException) {
            // The local application has already disconnected.
        }
    }

    private fun stopProxy() {
        if (!running.getAndSet(false)) return
        listener?.closeQuietly()
        listener = null
        sockets.toList().forEach { it.closeQuietly() }
        sockets.clear()
        workers.shutdownNow()
        updateState {
            it.copy(
                phase = ProxyPhase.STOPPED,
                uploadBytesPerSecond = 0,
                downloadBytesPerSecond = 0,
                activeConnections = 0,
            )
        }
        log("Proxy stopped")
    }

    override fun onDestroy() {
        stopProxy()
        if (uiState.value.phase != ProxyPhase.ERROR) setPhase(ProxyPhase.STOPPED)
        super.onDestroy()
    }

    private fun setPhase(phase: ProxyPhase) = updateState { it.copy(phase = phase) }
    private fun setWorkerUrl(url: String) = updateState { it.copy(workerUrl = url) }

    private fun log(message: String, error: Boolean = false) {
        val timestamp = LocalTime.now().format(TIME_FORMAT)
        updateState {
            it.copy(logs = (it.logs + ProxyLogLine(timestamp, message, error)).takeLast(MAX_LOG_LINES))
        }
    }

    private fun Socket.closeQuietly() {
        try { close() } catch (_: IOException) { }
    }

    private fun ServerSocket.closeQuietly() {
        try { close() } catch (_: IOException) { }
    }

    private data class Destination(val host: String, val port: Int)

    companion object {
        const val EXTRA_URL = "com.getquickness.quickness.extra.WORKER_URL"
        private const val ACTION_START = "com.getquickness.quickness.action.START"
        private const val ACTION_STOP = "com.getquickness.quickness.action.STOP"
        private const val LOOPBACK = "127.0.0.1"
        private const val PORT = 1080
        private const val CHANNEL_ID = "quickness_proxy"
        private const val NOTIFICATION_ID = 1080
        private const val MAX_HEADER_BYTES = 65_536
        private const val MAX_LOG_LINES = 60
        private val TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")

        private val stateLock = Any()
        private val mutableUiState = MutableStateFlow(ProxyUiState())
        internal val uiState: StateFlow<ProxyUiState> = mutableUiState.asStateFlow()

        private fun updateState(transform: (ProxyUiState) -> ProxyUiState) {
            synchronized(stateLock) {
                mutableUiState.value = transform(mutableUiState.value)
            }
        }

        private fun Context.startServiceWithUrl(url: String) {
            val intent = Intent(this, ProxyService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_URL, url)
            ContextCompat.startForegroundService(this, intent)
        }

        fun start(context: Context, url: String) = context.startServiceWithUrl(url)

        fun stop(context: Context) {
            context.startService(Intent(context, ProxyService::class.java).setAction(ACTION_STOP))
        }
    }
}
