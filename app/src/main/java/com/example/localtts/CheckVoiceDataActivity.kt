package com.example.localtts

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.speech.tts.TextToSpeech
import com.example.localtts.data.AppDatabase
import kotlinx.coroutines.runBlocking

/** Ứng dụng khác (hoặc hệ thống) hỏi engine có dữ liệu giọng không (ACTION_CHECK_TTS_DATA). */
class CheckVoiceDataActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val hasModel = runCatching {
            runBlocking { AppDatabase.get(applicationContext).modelProfileDao().getAll().isNotEmpty() }
        }.getOrDefault(false)

        val data = Intent().apply {
            putStringArrayListExtra(
                TextToSpeech.Engine.EXTRA_AVAILABLE_VOICES,
                if (hasModel) arrayListOf("vie-VNM") else arrayListOf()
            )
            putStringArrayListExtra(
                TextToSpeech.Engine.EXTRA_UNAVAILABLE_VOICES,
                if (hasModel) arrayListOf() else arrayListOf("vie-VNM")
            )
        }
        setResult(
            if (hasModel) TextToSpeech.Engine.CHECK_VOICE_DATA_PASS else TextToSpeech.Engine.CHECK_VOICE_DATA_FAIL,
            data
        )
        finish()
    }
}
