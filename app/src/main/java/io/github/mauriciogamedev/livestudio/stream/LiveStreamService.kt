package io.github.mauriciogamedev.livestudio.stream

import android.app.Notification
import android.app.PendingIntent
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import com.pedro.common.ConnectChecker
import com.pedro.common.StreamingStatsReport
import com.pedro.encoder.input.sources.audio.AudioSource
import com.pedro.encoder.input.sources.audio.MicrophoneSource
import com.pedro.encoder.input.sources.audio.NoAudioSource
import com.pedro.encoder.input.sources.audio.MixAudioSource
import com.pedro.encoder.input.sources.video.NoVideoSource
import io.github.mauriciogamedev.livestudio.data.SceneSnapshotCodec
import com.pedro.library.generic.GenericStream

/**
 * Owns one user-consented screen-capture session and the RTMP publisher.
 * The stream key is never written to logs or broadcast messages.
 */
class LiveStreamService : Service(), ConnectChecker {
    private var stream: GenericStream? = null
    private var mediaProjection: MediaProjection? = null
    private var projectionCallback: MediaProjection.Callback? = null
    private var sceneCompositor: SceneCompositor? = null
    private var privacyScreenEnabled = false
    private var microphoneEnabled = true
    private var bitrateController: StableBitrateController? = null
    private var activeStreamConfig: StreamConfig? = null
    private var lastReportedDroppedVideoFrames = 0L
    private var lastReportedDroppedAudioFrames = 0L
    private var lastReportedSentVideoFrames = 0L
    private var reconnectAttempts = 0
    private var finished = false
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> startSession(intent)
            ACTION_STOP -> finishSession(STATUS_IDLE, "Transmissão parada.", stopProjection = true)
            ACTION_TOGGLE_PRIVACY -> togglePrivacyScreen()
            ACTION_SET_PRIVACY_IMAGE -> updatePrivacyScreenImage(intent)
            else -> stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun startSession(intent: Intent) {
        if (stream != null) return
        finished = false
        privacyScreenEnabled = false
        microphoneEnabled = intent.getBooleanExtra(EXTRA_MICROPHONE_ENABLED, true)
        bitrateController = null
        activeStreamConfig = null
        lastReportedDroppedVideoFrames = 0L
        lastReportedDroppedAudioFrames = 0L
        lastReportedSentVideoFrames = 0L
        reconnectAttempts = 0
        getSharedPreferences(DIAGNOSTICS_PREFERENCES, MODE_PRIVATE).edit().clear().apply()
        try {
            startForegroundForCapture()
            val credentials = StreamCredentialStore(this).load()
                ?: throw IllegalStateException("Configure servidor RTMP e chave antes de iniciar.")
            val requestedConfig = StreamConfig(credentials.serverUrl, credentials.streamKey)
            val endpoint = requestedConfig.buildEndpoint()
            val scene = SceneSnapshotCodec.decode(intent.getStringExtra(EXTRA_SCENE_JSON))
                ?: throw IllegalStateException("Não foi possível carregar a cena selecionada para a transmissão.")

            val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
            val projectionData = getProjectionIntent(intent)
                ?: throw IllegalStateException("A autorização de captura não foi recebida.")
            val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val projection = manager.getMediaProjection(resultCode, projectionData)
                ?: throw IllegalStateException("O Android não iniciou a captura de tela.")
            mediaProjection = projection

            val callback = object : MediaProjection.Callback() {
                override fun onStop() {
                    mainHandler.post {
                        finishSession(STATUS_IDLE, "A captura foi encerrada pelo Android.", stopProjection = false)
                    }
                }
            }
            projectionCallback = callback
            projection.registerCallback(callback, mainHandler)

            val audioSource = createAudioSource(projection)
            val publisher = GenericStream(this, this, NoVideoSource(), audioSource)
            // Keep the instance owned by the service before preparation so every
            // failure path releases codecs, sources and GL resources.
            stream = publisher
            var config = requestedConfig
            publisher.getGlInterface().setForceRender(true, config.framesPerSecond)
            publishStatus(STATUS_PREPARING, "Preparando codificação 720p60…")

            fun prepareVideo(candidate: StreamConfig): Boolean = runCatching {
                publisher.prepareVideo(
                    candidate.width,
                    candidate.height,
                    candidate.videoBitrateBps,
                    candidate.framesPerSecond,
                    iFrameInterval = candidate.keyFrameIntervalSeconds,
                    rotation = 0
                )
            }.getOrDefault(false)

            var videoReady = prepareVideo(config)
            if (!videoReady && config.framesPerSecond > 30) {
                // Some hardware encoders reject 60 FPS at this portrait size. Retry with
                // a fresh 30 FPS MediaCodec configuration instead of failing the entire live.
                config = config.copy(
                    framesPerSecond = 30,
                    videoBitrateBps = 2_800_000,
                    minimumVideoBitrateBps = 1_000_000,
                    maximumVideoBitrateBps = 3_500_000
                )
                publisher.getGlInterface().setForceRender(true, config.framesPerSecond)
                videoReady = prepareVideo(config)
                if (videoReady) {
                    publishStatus(STATUS_PREPARING, "Encoder sem suporte estável a 60 FPS; usando 30 FPS.")
                }
            }
            if (!videoReady) throw IllegalStateException("O codificador não aceitou 720p60 nem o fallback 720p30.")

            val audioReady = publisher.prepareAudio(
                44_100,
                true,
                config.audioBitrateBps,
                echoCanceler = true,
                noiseSuppressor = true
            )
            if (!audioReady) throw IllegalStateException("Não foi possível preparar a captura de áudio.")

            activeStreamConfig = config
            bitrateController = StableBitrateController(
                minimumVideoBitrateBps = config.minimumVideoBitrateBps,
                maximumVideoBitrateBps = config.maximumVideoBitrateBps,
                initialVideoBitrateBps = config.videoBitrateBps
            )
            publisher.getStreamClient().setReTries(3)
            getSharedPreferences(DIAGNOSTICS_PREFERENCES, MODE_PRIVATE).edit()
                .putInt(KEY_DIAG_TARGET_FPS, config.framesPerSecond)
                .putInt(KEY_DIAG_QUEUE_CAPACITY, publisher.getStreamClient().getCacheSize())
                .putInt(KEY_DIAG_TARGET_VIDEO_BPS, config.videoBitrateBps)
                .apply()

            // The scene is already portrait at the encoder input. Prevent RootEncoder's
            // camera-oriented default transform from rotating this software-rendered frame.
            publisher.getGlInterface().setCameraOrientation(0)
            publisher.getGlInterface().setIsPortrait(true)
            publishStatus(STATUS_CONNECTING, "Conectando ao servidor RTMP…")
            publisher.startStream(endpoint)
            val defaultCanvasWidth = if (scene.portrait) config.width else config.height
            val defaultCanvasHeight = if (scene.portrait) config.height else config.width
            val compositor = SceneCompositor(
                applicationContext,
                projection,
                publisher.getSurfaceTexture(),
                scene,
                config,
                intent.getIntExtra(EXTRA_CANVAS_WIDTH, defaultCanvasWidth),
                intent.getIntExtra(EXTRA_CANVAS_HEIGHT, defaultCanvasHeight),
                PrivacyScreenImageStore(this).load()
            )
            sceneCompositor = compositor
            compositor.start()
        } catch (error: Exception) {
            finishSession(
                STATUS_ERROR,
                error.message?.takeIf { it.isNotBlank() } ?: "Não foi possível iniciar a transmissão.",
                stopProjection = true
            )
        }
    }

    private fun updatePrivacyScreenImage(intent: Intent) {
        val compositor = sceneCompositor ?: return
        val uri = intent.getStringExtra(EXTRA_PRIVACY_IMAGE_URI)?.takeIf { it.isNotBlank() }
        compositor.setPrivacyImageUri(uri)
    }

    private fun togglePrivacyScreen() {
        val publisher = stream ?: return
        val compositor = sceneCompositor ?: return
        val projection = mediaProjection ?: return
        if (!publisher.isStreaming) return

        if (!privacyScreenEnabled) {
            // Hide the outgoing picture first. On Android 10+, replace the mixed
            // microphone/game source with internal playback only, so game/music audio
            // continues while the physical microphone is no longer captured.
            privacyScreenEnabled = true
            compositor.setPrivacyScreenEnabled(true)
            val audioSourceChanged = runCatching {
                publisher.changeAudioSource(createPrivacyAudioSource(projection))
            }.isSuccess
            publishStatus(
                STATUS_STREAMING,
                if (audioSourceChanged && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    "Tela segura ativa • microfone silenciado; áudio interno mantido."
                } else if (audioSourceChanged) {
                    "Tela segura ativa • microfone silenciado; áudio interno indisponível nesta versão do Android."
                } else {
                    "Tela segura visual ativa, mas não foi possível bloquear o microfone. Pare a live se precisar de privacidade."
                }
            )
        } else {
            val audioRestored = runCatching {
                publisher.changeAudioSource(createAudioSource(projection))
            }.isSuccess
            if (!audioRestored) {
                publishStatus(
                    STATUS_STREAMING,
                    "A tela segura continua ativa. Não foi possível restaurar o áudio."
                )
                return
            }
            privacyScreenEnabled = false
            compositor.setPrivacyScreenEnabled(false)
            publishStatus(STATUS_STREAMING, "Cena restaurada • áudio conforme a configuração do microfone.")
        }
    }

    private fun createPrivacyAudioSource(projection: MediaProjection): AudioSource {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            InternalPlaybackAudioSource(projection)
        } else {
            // Before Android 10 there is no supported internal-playback capture path.
            // Keep privacy deterministic by sending no audio rather than reopening the mic.
            NoAudioSource()
        }
    }

    private fun createAudioSource(projection: MediaProjection): AudioSource {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            if (microphoneEnabled) {
                MixAudioSource(projection)
            } else {
                InternalPlaybackAudioSource(projection)
            }
        } else {
            if (microphoneEnabled) MicrophoneSource() else NoAudioSource()
        }
    }

    @Suppress("DEPRECATION")
    private fun getProjectionIntent(intent: Intent): Intent? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(EXTRA_PROJECTION_DATA, Intent::class.java)
        } else {
            intent.getParcelableExtra(EXTRA_PROJECTION_DATA)
        }
    }

    private fun startForegroundForCapture() {
        createNotificationChannel()
        val notification = buildNotification("Preparando captura de tela…")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION or
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Live Studio • transmissão", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    private fun buildNotification(message: String): Notification {
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        val privacyIntent = Intent(this, LiveStreamService::class.java).setAction(ACTION_TOGGLE_PRIVACY)
        val privacyPendingIntent = PendingIntent.getService(
            this,
            PRIVACY_ACTION_REQUEST_CODE,
            privacyIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return builder
            .setSmallIcon(android.R.drawable.presence_video_online)
            .setContentTitle("Live Studio")
            .setContentText(message)
            .setOngoing(true)
            .addAction(
                android.R.drawable.ic_lock_lock,
                if (privacyScreenEnabled) "Mostrar cena" else "Tela segura",
                privacyPendingIntent
            )
            .build()
    }

    private fun finishSession(status: String, message: String, stopProjection: Boolean) {
        if (finished) return
        finished = true
        privacyScreenEnabled = false
        sceneCompositor?.release()
        sceneCompositor = null

        bitrateController = null
        activeStreamConfig = null
        val publisher = stream
        stream = null
        runCatching {
            if (publisher?.isStreaming == true) publisher.stopStream()
        }
        runCatching { publisher?.release() }

        val projection = mediaProjection
        mediaProjection = null
        projectionCallback?.let { callback -> runCatching { projection?.unregisterCallback(callback) } }
        projectionCallback = null
        if (stopProjection) runCatching { projection?.stop() }

        publishStatus(status, message)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
        stopSelf()
    }

    private fun publishStatus(status: String, message: String) {
        getSharedPreferences(STATUS_PREFERENCES, MODE_PRIVATE).edit()
            .putString(KEY_STATUS, status)
            .putString(KEY_MESSAGE, message)
            .putBoolean(KEY_PRIVACY_SCREEN, privacyScreenEnabled)
            .apply()
        sendBroadcast(
            Intent(ACTION_STATUS)
                .setPackage(packageName)
                .putExtra(EXTRA_STATUS, status)
                .putExtra(EXTRA_MESSAGE, message)
        )
        if (status == STATUS_CONNECTING || status == STATUS_STREAMING) {
            getSystemService(NotificationManager::class.java)
                .notify(NOTIFICATION_ID, buildNotification(message))
        }
    }

    override fun onConnectionStarted(url: String) {
        publishStatus(STATUS_CONNECTING, "Conectando ao servidor RTMP…")
    }

    override fun onConnectionSuccess() {
        publishStatus(STATUS_STREAMING, "Ao vivo • transmissão conectada.")
    }

    override fun onNewBitrate(bitrate: Long) {
        if (!finished) {
            val mbps = bitrate / 1_000_000f
            publishStatus(STATUS_STREAMING, "Ao vivo • envio " + String.format("%.1f Mbps", mbps))
        }
    }

    override fun onStreamingStats(report: StreamingStatsReport?) {
        if (finished || report == null) return

        val publisher = stream ?: return
        val sender = publisher.getStreamClient()
        val renderer = sceneCompositor?.getRendererStats()
        val measuredBitrate = report.smoothedBitrate.coerceAtLeast(0L)
        val queuedDelayMs = if (measuredBitrate > 0L) {
            (report.queueBytesOut * 8_000L / measuredBitrate).coerceAtLeast(0L)
        } else {
            -1L
        }

        val droppedVideo = sender.getDroppedVideoFrames()
        val droppedAudio = sender.getDroppedAudioFrames()
        val newDrops = (droppedVideo - lastReportedDroppedVideoFrames).coerceAtLeast(0L) +
            (droppedAudio - lastReportedDroppedAudioFrames).coerceAtLeast(0L)
        lastReportedDroppedVideoFrames = droppedVideo
        lastReportedDroppedAudioFrames = droppedAudio

        val targetBitrate = bitrateController?.onStats(report, newDrops)
        if (targetBitrate != null && !finished && publisher.isStreaming) {
            runCatching { publisher.setVideoBitrateOnFly(targetBitrate) }
        }

        val sentVideoFrames = sender.getSentVideoFrames()
        val sentFps = (sentVideoFrames - lastReportedSentVideoFrames).coerceAtLeast(0L).toInt()
        lastReportedSentVideoFrames = sentVideoFrames
        val config = activeStreamConfig
        val thermalStatus = currentThermalStatusName()
        getSharedPreferences(DIAGNOSTICS_PREFERENCES, MODE_PRIVATE).edit()
            .putLong(KEY_DIAG_SEND_BITRATE_BPS, measuredBitrate)
            .putInt(KEY_DIAG_QUEUE_ITEMS, sender.getItemsInCache())
            .putInt(KEY_DIAG_QUEUE_CAPACITY, sender.getCacheSize())
            .putLong(KEY_DIAG_QUEUE_BYTES, report.queueBytesOut)
            .putLong(KEY_DIAG_QUEUE_DELAY_MS, queuedDelayMs)
            .putFloat(KEY_DIAG_QUEUE_PERCENT, report.queueCongestionPercent)
            .putString(KEY_DIAG_THROUGHPUT, report.throughput.name)
            .putLong(KEY_DIAG_DROPPED_VIDEO_FRAMES, droppedVideo)
            .putLong(KEY_DIAG_DROPPED_AUDIO_FRAMES, droppedAudio)
            .putInt(KEY_DIAG_RENDER_FPS, renderer?.fps ?: 0)
            .putInt(KEY_DIAG_SENDER_FPS, sentFps)
            .putLong(KEY_DIAG_RENDER_FRAME_MS, renderer?.lastFrameDurationMs ?: 0L)
            .putLong(KEY_DIAG_RENDER_MISSED, renderer?.missedFrameDeadlines ?: 0L)
            .putInt(KEY_DIAG_TARGET_FPS, config?.framesPerSecond ?: 0)
            .putInt(KEY_DIAG_TARGET_VIDEO_BPS, bitrateController?.targetVideoBitrateBps ?: 0)
            .putString(KEY_DIAG_THERMAL_STATUS, thermalStatus)
            .apply()

        sendBroadcast(Intent(ACTION_DIAGNOSTICS).setPackage(packageName))
    }

    private fun currentThermalStatusName(): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return "UNAVAILABLE"
        val powerManager = getSystemService(POWER_SERVICE) as PowerManager
        return when (powerManager.currentThermalStatus) {
            PowerManager.THERMAL_STATUS_NONE -> "NORMAL"
            PowerManager.THERMAL_STATUS_LIGHT -> "LIGHT"
            PowerManager.THERMAL_STATUS_MODERATE -> "MODERATE"
            PowerManager.THERMAL_STATUS_SEVERE -> "SEVERE"
            PowerManager.THERMAL_STATUS_CRITICAL -> "CRITICAL"
            PowerManager.THERMAL_STATUS_EMERGENCY -> "EMERGENCY"
            PowerManager.THERMAL_STATUS_SHUTDOWN -> "SHUTDOWN"
            else -> "UNKNOWN"
        }
    }

    override fun onConnectionFailed(reason: String) {
        val retryScheduled = runCatching {
            stream?.getStreamClient()?.reTry(2_000L, reason, null) == true
        }.getOrDefault(false)
        if (retryScheduled) {
            reconnectAttempts++
            mainHandler.post {
                publishStatus(
                    STATUS_CONNECTING,
                    "Conexão instável • tentando reconectar ($reconnectAttempts/3)…"
                )
            }
            return
        }
        mainHandler.post {
            finishSession(STATUS_ERROR, "Falha na conexão após as tentativas automáticas. Confira o servidor e a rede.", stopProjection = true)
        }
    }

    override fun onDisconnect() {
        if (!finished) {
            mainHandler.post {
                finishSession(STATUS_IDLE, "Transmissão desconectada.", stopProjection = true)
            }
        }
    }

    override fun onAuthError() {
        mainHandler.post {
            finishSession(STATUS_ERROR, "Falha de autenticação. Confira a chave de transmissão.", stopProjection = true)
        }
    }

    override fun onAuthSuccess() {
        publishStatus(STATUS_CONNECTING, "Autenticação aceita • aguardando vídeo.")
    }

    override fun onDestroy() {
        if (!finished) finishSession(STATUS_IDLE, "Transmissão encerrada.", stopProjection = true)
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "io.github.mauriciogamedev.livestudio.stream.START"
        const val ACTION_STOP = "io.github.mauriciogamedev.livestudio.stream.STOP"
        const val ACTION_STATUS = "io.github.mauriciogamedev.livestudio.stream.STATUS"
        const val ACTION_DIAGNOSTICS = "io.github.mauriciogamedev.livestudio.stream.DIAGNOSTICS"
        const val ACTION_TOGGLE_PRIVACY = "io.github.mauriciogamedev.livestudio.stream.TOGGLE_PRIVACY"
        const val ACTION_SET_PRIVACY_IMAGE = "io.github.mauriciogamedev.livestudio.stream.SET_PRIVACY_IMAGE"
        const val EXTRA_RESULT_CODE = "projection_result_code"
        const val EXTRA_PROJECTION_DATA = "projection_result_data"
        const val EXTRA_SCENE_JSON = "scene_snapshot_json"
        const val EXTRA_CANVAS_WIDTH = "editor_canvas_width_px"
        const val EXTRA_CANVAS_HEIGHT = "editor_canvas_height_px"
        const val EXTRA_PRIVACY_IMAGE_URI = "privacy_image_uri"
        const val EXTRA_MICROPHONE_ENABLED = "microphone_enabled"
        const val EXTRA_STATUS = "status"
        const val EXTRA_MESSAGE = "message"

        const val STATUS_PREFERENCES = "live_studio_stream_status"
        const val DIAGNOSTICS_PREFERENCES = "live_studio_stream_diagnostics"
        const val KEY_DIAG_SEND_BITRATE_BPS = "send_bitrate_bps"
        const val KEY_DIAG_SENDER_FPS = "sender_fps"
        const val KEY_DIAG_TARGET_FPS = "target_fps"
        const val KEY_DIAG_TARGET_VIDEO_BPS = "target_video_bps"
        const val KEY_DIAG_THERMAL_STATUS = "thermal_status"
        const val KEY_DIAG_QUEUE_CAPACITY = "queue_capacity"
        const val KEY_DIAG_QUEUE_ITEMS = "queue_items"
        const val KEY_DIAG_QUEUE_BYTES = "queue_bytes"
        const val KEY_DIAG_QUEUE_DELAY_MS = "queue_delay_ms"
        const val KEY_DIAG_QUEUE_PERCENT = "queue_percent"
        const val KEY_DIAG_THROUGHPUT = "throughput"
        const val KEY_DIAG_DROPPED_VIDEO_FRAMES = "dropped_video_frames"
        const val KEY_DIAG_DROPPED_AUDIO_FRAMES = "dropped_audio_frames"
        const val KEY_DIAG_RENDER_FPS = "render_fps"
        const val KEY_DIAG_RENDER_FRAME_MS = "render_frame_ms"
        const val KEY_DIAG_RENDER_MISSED = "render_missed_deadlines"
        const val KEY_STATUS = "status"
        const val KEY_MESSAGE = "message"
        const val KEY_PRIVACY_SCREEN = "privacy_screen_enabled"
        const val STATUS_IDLE = "IDLE"
        const val STATUS_PREPARING = "PREPARING"
        const val STATUS_CONNECTING = "CONNECTING"
        const val STATUS_STREAMING = "STREAMING"
        const val STATUS_ERROR = "ERROR"

        private const val CHANNEL_ID = "live_studio_stream"
        private const val NOTIFICATION_ID = 7312
        private const val PRIVACY_ACTION_REQUEST_CODE = 7313
    }
}
