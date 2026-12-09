package com.example.localtts.service

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class PlaybackStatus {
    IDLE,
    BUFFERING,
    PLAYING,
    PAUSED
}

data class PlaybackState(
    val status: PlaybackStatus = PlaybackStatus.IDLE,
    val currentSentenceIndex: Int = 0,
    val totalSentences: Int = 0,
    val currentSentenceText: String = "",
    val activeModelName: String = "",
    val activeSpeakerId: Int = 0,
    val errorMessage: String? = null
) {
    val isActive: Boolean get() = status != PlaybackStatus.IDLE
}

object PlaybackController {
    private val _state = MutableStateFlow(PlaybackState())
    val state: StateFlow<PlaybackState> = _state.asStateFlow()

    internal fun update(transform: (PlaybackState) -> PlaybackState) {
        _state.value = transform(_state.value)
    }

    fun consumeError() {
        _state.value = _state.value.copy(errorMessage = null)
    }

    fun startReading(
        context: Context,
        text: String,
        speakerId: Int,
        speed: Float,
        modelName: String
    ) {
        val intent = Intent(context, TtsPlaybackService::class.java).apply {
            action = TtsPlaybackService.ACTION_START
            putExtra(TtsPlaybackService.EXTRA_TEXT, text)
            putExtra(TtsPlaybackService.EXTRA_SPEAKER_ID, speakerId)
            putExtra(TtsPlaybackService.EXTRA_SPEED, speed)
            putExtra(TtsPlaybackService.EXTRA_MODEL_NAME, modelName)
        }
        runCatching {
            ContextCompat.startForegroundService(context, intent)
        }.onFailure { err ->
            _state.value = PlaybackState(
                status = PlaybackStatus.IDLE,
                errorMessage = err.message ?: "Không thể khởi động trình phát âm thanh"
            )
        }
    }

    fun pause(context: Context) {
        sendAction(context, TtsPlaybackService.ACTION_PAUSE)
    }

    fun resume(context: Context) {
        sendAction(context, TtsPlaybackService.ACTION_RESUME)
    }

    fun previousSentence(context: Context) {
        sendAction(context, TtsPlaybackService.ACTION_PREV)
    }

    fun nextSentence(context: Context) {
        sendAction(context, TtsPlaybackService.ACTION_NEXT)
    }

    fun stop(context: Context) {
        sendAction(context, TtsPlaybackService.ACTION_STOP)
    }

    private fun sendAction(context: Context, action: String) {
        if (_state.value.status == PlaybackStatus.IDLE) return
        val intent = Intent(context, TtsPlaybackService::class.java).apply {
            this.action = action
        }
        runCatching {
            context.startService(intent)
        }.onFailure {
            _state.value = PlaybackState(status = PlaybackStatus.IDLE)
        }
    }
}
