package com.example.localtts.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.IBinder
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.media.app.NotificationCompat.MediaStyle
import com.example.localtts.MainActivity
import com.example.localtts.R
import com.example.localtts.engine.SmartSentenceSplitter
import com.example.localtts.engine.TtsEngineManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class TtsPlaybackService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var mediaSession: MediaSessionCompat
    private lateinit var audioManager: AudioManager
    private lateinit var notificationManager: NotificationManager

    private var audioFocusRequest: AudioFocusRequest? = null
    @Volatile private var playbackJob: Job? = null

    @Volatile private var activeTrack: AudioTrack? = null
    @Volatile private var sentences: List<String> = emptyList()
    @Volatile private var currentSpeakerId: Int = 0
    @Volatile private var currentSpeed: Float = 1.0f
    @Volatile private var currentModelName: String = ""

    private val playbackGeneration = AtomicLong(0L)
    private val currentIndex = AtomicInteger(0)
    private val isPaused = AtomicBoolean(false)
    private val interruptSentence = AtomicBoolean(false)
    private val stopRequested = AtomicBoolean(false)
    private val pauseLock = Object()

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> pauseInternal()
        }
    }

    override fun onCreate() {
        super.onCreate()
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        ensureNotificationChannel()

        mediaSession = MediaSessionCompat(this, "LocalTtsMediaSession").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() = resumeInternal()
                override fun onPause() = pauseInternal()
                override fun onStop() = stopAllAndShutdown()
                override fun onSkipToNext() = jumpSentence(+1)
                override fun onSkipToPrevious() = jumpSentence(-1)
            })
            isActive = true
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val rawText = intent.getStringExtra(EXTRA_TEXT).orEmpty()
                val speakerId = intent.getIntExtra(EXTRA_SPEAKER_ID, 0)
                val speed = intent.getFloatExtra(EXTRA_SPEED, 1.0f)
                val modelName = intent.getStringExtra(EXTRA_MODEL_NAME).orEmpty()

                startForegroundSafe(
                    buildNotification(
                        isPlaying = true,
                        title = getString(R.string.notif_title_playing),
                        content = modelName.ifBlank { getString(R.string.app_name) }
                    )
                )
                beginPlayback(rawText, speakerId, speed, modelName)
            }
            ACTION_PAUSE -> pauseInternal()
            ACTION_RESUME -> resumeInternal()
            ACTION_PREV -> jumpSentence(-1)
            ACTION_NEXT -> jumpSentence(+1)
            ACTION_STOP -> stopAllAndShutdown()
        }
        return START_NOT_STICKY
    }

    private fun startForegroundSafe(notification: Notification) {
        val fgType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        } else {
            0
        }
        runCatching {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgType)
        }
    }

    private fun beginPlayback(rawText: String, speakerId: Int, speed: Float, modelName: String) {
        val myGen = playbackGeneration.incrementAndGet()
        val previousJob = playbackJob

        stopRequested.set(true)
        interruptSentence.set(true)
        synchronized(pauseLock) {
            isPaused.set(false)
            pauseLock.notifyAll()
        }
        runCatching {
            activeTrack?.pause()
            activeTrack?.flush()
        }

        val split = SmartSentenceSplitter.split(rawText)
        if (split.isEmpty()) {
            serviceScope.launch {
                runCatching { previousJob?.cancelAndJoin() }
                if (playbackGeneration.get() == myGen) {
                    PlaybackController.update {
                        PlaybackState(
                            status = PlaybackStatus.IDLE,
                            errorMessage = getString(R.string.error_empty_text)
                        )
                    }
                    stopForegroundCompat()
                    stopSelf()
                }
            }
            return
        }

        PlaybackController.update {
            PlaybackState(
                status = PlaybackStatus.BUFFERING,
                currentSentenceIndex = 0,
                totalSentences = split.size,
                currentSentenceText = split.first(),
                activeModelName = modelName,
                activeSpeakerId = speakerId
            )
        }

        playbackJob = serviceScope.launch {
            runCatching { previousJob?.cancelAndJoin() }
            if (playbackGeneration.get() != myGen) return@launch

            sentences = split
            currentSpeakerId = speakerId
            currentSpeed = speed
            currentModelName = modelName
            currentIndex.set(0)
            isPaused.set(false)
            interruptSentence.set(false)
            stopRequested.set(false)

            runPlaybackLoop(myGen)
        }
    }

    private fun runPlaybackLoop(myGen: Long) {
        val tts = TtsEngineManager.ensureLoaded(applicationContext)
        if (tts == null) {
            val diagnostic = TtsEngineManager.state.value.lastError
            if (playbackGeneration.get() == myGen) {
                PlaybackController.update {
                    PlaybackState(
                        status = PlaybackStatus.IDLE,
                        errorMessage = diagnostic ?: getString(R.string.error_no_model)
                    )
                }
                stopForegroundCompat()
                stopSelf()
            }
            return
        }

        // Best-effort audio focus; do not abort playback if system delays/denies focus
        requestAudioFocus()

        val sr = tts.sampleRate().coerceAtLeast(8000)
        val minBuf = AudioTrack.getMinBufferSize(
            sr,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuf <= 0) {
            abandonAudioFocus()
            if (playbackGeneration.get() == myGen) {
                PlaybackController.update {
                    PlaybackState(
                        status = PlaybackStatus.IDLE,
                        errorMessage = "Thiết bị không hỗ trợ tần số lấy mẫu $sr Hz"
                    )
                }
                stopForegroundCompat()
                stopSelf()
            }
            return
        }

        val bufferBytes = maxOf(minBuf * 4, sr * 2)
        val track = try {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(sr)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .build()
                )
                .setBufferSizeInBytes(bufferBytes)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        } catch (t: Throwable) {
            null
        }

        if (track == null || track.state != AudioTrack.STATE_INITIALIZED) {
            runCatching { track?.release() }
            abandonAudioFocus()
            if (playbackGeneration.get() == myGen) {
                PlaybackController.update {
                    PlaybackState(
                        status = PlaybackStatus.IDLE,
                        errorMessage = "Không thể khởi tạo bộ phát âm thanh (AudioTrack)"
                    )
                }
                stopForegroundCompat()
                stopSelf()
            }
            return
        }

        activeTrack = track
        runCatching { track.play() }
        val safeSid = currentSpeakerId.coerceIn(0, (tts.numSpeakers() - 1).coerceAtLeast(0))
        var loopError: String? = null

        try {
            while (!stopRequested.get() && playbackGeneration.get() == myGen) {
                synchronized(pauseLock) {
                    while (isPaused.get() && !stopRequested.get() && playbackGeneration.get() == myGen) {
                        pauseLock.wait()
                    }
                }
                if (stopRequested.get() || playbackGeneration.get() != myGen) break

                val idx = currentIndex.get()
                val list = sentences
                if (idx !in list.indices) break

                val sentence = list[idx]
                interruptSentence.set(false)

                PlaybackController.update {
                    it.copy(
                        status = PlaybackStatus.PLAYING,
                        currentSentenceIndex = idx,
                        totalSentences = list.size,
                        currentSentenceText = sentence,
                        activeModelName = currentModelName,
                        activeSpeakerId = safeSid
                    )
                }
                updateMediaSessionAndNotification(
                    isPlaying = true,
                    idx = idx,
                    total = list.size,
                    sentence = sentence
                )

                synchronized(TtsEngineManager.lock) {
                    tts.generateWithCallback(sentence, safeSid, currentSpeed) { samples ->
                        if (stopRequested.get() || interruptSentence.get() || isPaused.get() || playbackGeneration.get() != myGen) {
                            0
                        } else {
                            val pcm16 = ShortArray(samples.size) { i ->
                                (samples[i].coerceIn(-1f, 1f) * 32767f).toInt().toShort()
                            }
                            var offset = 0
                            var continueGen = 1
                            while (offset < pcm16.size) {
                                if (stopRequested.get() || interruptSentence.get() || isPaused.get() || playbackGeneration.get() != myGen) {
                                    continueGen = 0
                                    break
                                }
                                val written = track.write(
                                    pcm16,
                                    offset,
                                    pcm16.size - offset,
                                    AudioTrack.WRITE_BLOCKING
                                )
                                if (written <= 0) {
                                    continueGen = 0
                                    break
                                }
                                offset += written
                            }
                            continueGen
                        }
                    }
                }

                if (stopRequested.get() || playbackGeneration.get() != myGen) break
                if (isPaused.get()) continue
                if (interruptSentence.get()) continue

                if (!currentIndex.compareAndSet(idx, idx + 1)) {
                    continue
                }
                if (idx + 1 >= list.size) break
            }
        } catch (t: Throwable) {
            if (t !is kotlinx.coroutines.CancellationException && !stopRequested.get()) {
                loopError = t.message ?: "Lỗi tổng hợp giọng nói"
            }
        } finally {
            runCatching {
                if (stopRequested.get()) {
                    track.pause()
                    track.flush()
                } else {
                    track.stop()
                }
                track.release()
            }
            if (activeTrack === track) {
                activeTrack = null
            }
            abandonAudioFocus()
            if (playbackGeneration.get() == myGen) {
                PlaybackController.update {
                    PlaybackState(
                        status = PlaybackStatus.IDLE,
                        errorMessage = loopError
                    )
                }
                updateSessionPlaybackState(PlaybackStateCompat.STATE_STOPPED)
                stopForegroundCompat()
                stopSelf()
            }
        }
    }

    private fun pauseInternal() {
        if (stopRequested.get() || isPaused.get()) return
        isPaused.set(true)
        interruptSentence.set(true)
        runCatching {
            activeTrack?.pause()
            activeTrack?.flush()
        }
        val idx = currentIndex.get().coerceIn(0, (sentences.size - 1).coerceAtLeast(0))
        val sentence = sentences.getOrElse(idx) { "" }
        PlaybackController.update {
            it.copy(status = PlaybackStatus.PAUSED, currentSentenceIndex = idx, currentSentenceText = sentence)
        }
        updateMediaSessionAndNotification(isPlaying = false, idx = idx, total = sentences.size, sentence = sentence)
    }

    private fun resumeInternal() {
        if (stopRequested.get() || !isPaused.get()) return
        runCatching { activeTrack?.play() }
        synchronized(pauseLock) {
            isPaused.set(false)
            interruptSentence.set(false)
            pauseLock.notifyAll()
        }
        val idx = currentIndex.get().coerceIn(0, (sentences.size - 1).coerceAtLeast(0))
        val sentence = sentences.getOrElse(idx) { "" }
        PlaybackController.update {
            it.copy(status = PlaybackStatus.PLAYING, currentSentenceIndex = idx, currentSentenceText = sentence)
        }
        updateMediaSessionAndNotification(isPlaying = true, idx = idx, total = sentences.size, sentence = sentence)
    }

    private fun jumpSentence(delta: Int) {
        val list = sentences
        if (list.isEmpty()) return
        val next = (currentIndex.get() + delta).coerceIn(0, list.lastIndex)
        currentIndex.set(next)
        interruptSentence.set(true)
        runCatching {
            activeTrack?.pause()
            activeTrack?.flush()
            if (!isPaused.get()) activeTrack?.play()
        }
        val sentence = list[next]
        PlaybackController.update {
            it.copy(currentSentenceIndex = next, currentSentenceText = sentence)
        }
        updateMediaSessionAndNotification(isPlaying = !isPaused.get(), idx = next, total = list.size, sentence = sentence)
    }

    private fun stopAllAndShutdown() {
        stopRequested.set(true)
        interruptSentence.set(true)
        synchronized(pauseLock) {
            isPaused.set(false)
            pauseLock.notifyAll()
        }
        runCatching {
            activeTrack?.pause()
            activeTrack?.flush()
        }
        // If playback hasn't entered the loop yet, reset immediately
        if (playbackJob == null || playbackJob?.isActive != true) {
            PlaybackController.update { PlaybackState(status = PlaybackStatus.IDLE) }
            updateSessionPlaybackState(PlaybackStateCompat.STATE_STOPPED)
            stopForegroundCompat()
            stopSelf()
        }
    }

    private fun updateMediaSessionAndNotification(
        isPlaying: Boolean,
        idx: Int,
        total: Int,
        sentence: String
    ) {
        val title = if (isPlaying) getString(R.string.notif_title_playing) else getString(R.string.notif_title_paused)
        val subtitle = if (total > 0) {
            "${getString(R.string.playback_sentence_progress, idx + 1, total)} • $sentence"
        } else {
            sentence
        }

        runCatching {
            mediaSession.setMetadata(
                MediaMetadataCompat.Builder()
                    .putString(MediaMetadataCompat.METADATA_KEY_TITLE, title)
                    .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, currentModelName.ifBlank { getString(R.string.app_name) })
                    .putString(MediaMetadataCompat.METADATA_KEY_DISPLAY_SUBTITLE, sentence)
                    .build()
            )
            updateSessionPlaybackState(
                if (isPlaying) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED
            )
            notificationManager.notify(NOTIFICATION_ID, buildNotification(isPlaying, title, subtitle))
        }
    }

    private fun updateSessionPlaybackState(state: Int) {
        val actions = PlaybackStateCompat.ACTION_PLAY or
            PlaybackStateCompat.ACTION_PAUSE or
            PlaybackStateCompat.ACTION_PLAY_PAUSE or
            PlaybackStateCompat.ACTION_STOP or
            PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
            PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS
        runCatching {
            mediaSession.setPlaybackState(
                PlaybackStateCompat.Builder()
                    .setActions(actions)
                    .setState(state, PlaybackStateCompat.PLAYBACK_POSITION_UNKNOWN, currentSpeed)
                    .build()
            )
        }
    }

    private fun buildNotification(isPlaying: Boolean, title: String, content: String): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_SINGLE_TOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val prevPending = servicePendingIntent(ACTION_PREV, 1)
        val playPausePending = servicePendingIntent(if (isPlaying) ACTION_PAUSE else ACTION_RESUME, 2)
        val nextPending = servicePendingIntent(ACTION_NEXT, 3)
        val stopPending = servicePendingIntent(ACTION_STOP, 4)

        val playPauseIcon = if (isPlaying) R.drawable.ic_notif_pause else R.drawable.ic_notif_play
        val playPauseTitle = getString(if (isPlaying) R.string.notif_action_pause else R.string.notif_action_play)

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_tts)
            .setContentTitle(title)
            .setContentText(content)
            .setContentIntent(openAppIntent)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(isPlaying)
            .setSilent(true)
            .addAction(R.drawable.ic_notif_prev, getString(R.string.notif_action_prev), prevPending)
            .addAction(playPauseIcon, playPauseTitle, playPausePending)
            .addAction(R.drawable.ic_notif_next, getString(R.string.notif_action_next), nextPending)
            .addAction(R.drawable.ic_notif_stop, getString(R.string.notif_action_stop), stopPending)
            .setStyle(
                MediaStyle()
                    .setMediaSession(mediaSession.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2)
            )
            .build()
    }

    private fun servicePendingIntent(action: String, reqCode: Int): PendingIntent {
        val intent = Intent(this, TtsPlaybackService::class.java).apply { this.action = action }
        return PendingIntent.getService(
            this,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notif_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notif_channel_desc)
            }
            notificationManager.createNotificationChannel(channel)
        }
    }

    private fun requestAudioFocus(): Boolean {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .setOnAudioFocusChangeListener(focusListener)
                    .build()
                audioFocusRequest = req
                audioManager.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            } else {
                @Suppress("DEPRECATION")
                audioManager.requestAudioFocus(
                    focusListener,
                    AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
                ) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            }
        }.getOrDefault(false)
    }

    private fun abandonAudioFocus() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                audioFocusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
                audioFocusRequest = null
            } else {
                @Suppress("DEPRECATION")
                audioManager.abandonAudioFocus(focusListener)
            }
        }
    }

    private fun stopForegroundCompat() {
        runCatching {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        }
    }

    override fun onDestroy() {
        stopRequested.set(true)
        interruptSentence.set(true)
        synchronized(pauseLock) {
            isPaused.set(false)
            pauseLock.notifyAll()
        }
        runCatching {
            activeTrack?.pause()
            activeTrack?.flush()
        }
        runCatching { mediaSession.release() }
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "localtts_media_playback"
        private const val NOTIFICATION_ID = 4102

        const val ACTION_START = "com.example.localtts.action.START"
        const val ACTION_PAUSE = "com.example.localtts.action.PAUSE"
        const val ACTION_RESUME = "com.example.localtts.action.RESUME"
        const val ACTION_PREV = "com.example.localtts.action.PREV"
        const val ACTION_NEXT = "com.example.localtts.action.NEXT"
        const val ACTION_STOP = "com.example.localtts.action.STOP"

        const val EXTRA_TEXT = "extra_text"
        const val EXTRA_SPEAKER_ID = "extra_speaker_id"
        const val EXTRA_SPEED = "extra_speed"
        const val EXTRA_MODEL_NAME = "extra_model_name"
    }
}
