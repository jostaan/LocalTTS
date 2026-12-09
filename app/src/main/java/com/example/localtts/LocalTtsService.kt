package com.example.localtts

import android.media.AudioFormat
import android.speech.tts.SynthesisCallback
import android.speech.tts.SynthesisRequest
import android.speech.tts.TextToSpeech
import android.speech.tts.TextToSpeechService
import android.speech.tts.Voice
import com.example.localtts.data.AppDatabase
import com.example.localtts.data.PreferencesStore
import com.example.localtts.engine.SmartSentenceSplitter
import com.example.localtts.engine.TtsEngineManager
import com.example.localtts.engine.toPcm16Le
import kotlinx.coroutines.runBlocking
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

class LocalTtsService : TextToSpeechService() {
    private val stopped = AtomicBoolean(false)
    private val fallbackVoiceName = "vi-VN-local"

    override fun onCreate() {
        super.onCreate()
        Thread { TtsEngineManager.ensureLoaded(this) }.start()
    }

    private fun isVi(lang: String?): Boolean =
        lang.equals("vie", true) || lang.equals("vi", true)

    override fun onIsLanguageAvailable(lang: String?, country: String?, variant: String?): Int = when {
        !isVi(lang) -> TextToSpeech.LANG_NOT_SUPPORTED
        country.equals("VNM", true) || country.equals("VN", true) -> TextToSpeech.LANG_COUNTRY_AVAILABLE
        else -> TextToSpeech.LANG_AVAILABLE
    }

    override fun onLoadLanguage(lang: String?, country: String?, variant: String?): Int =
        onIsLanguageAvailable(lang, country, variant)

    override fun onGetLanguage(): Array<String> = arrayOf("vie", "VNM", "")

    override fun onGetVoices(): List<Voice> {
        val locale = Locale.Builder().setLanguage("vi").setRegion("VN").build()
        val profiles = runCatching {
            runBlocking { AppDatabase.get(applicationContext).modelProfileDao().getAll() }
        }.getOrDefault(emptyList())

        if (profiles.isEmpty()) {
            return listOf(
                Voice(
                    fallbackVoiceName,
                    locale,
                    Voice.QUALITY_HIGH,
                    Voice.LATENCY_NORMAL,
                    false,
                    emptySet()
                )
            )
        }

        return profiles.flatMap { profile ->
            val maxSpeakers = profile.speakerCount.coerceIn(1, 32)
            (0 until maxSpeakers).map { sid ->
                Voice(
                    encodeVoiceName(profile.id, sid),
                    locale,
                    Voice.QUALITY_HIGH,
                    Voice.LATENCY_NORMAL,
                    false,
                    emptySet()
                )
            }
        }
    }

    override fun onIsValidVoiceName(name: String?): Int {
        if (name == null) return TextToSpeech.ERROR
        if (name == fallbackVoiceName) return TextToSpeech.SUCCESS
        val parsed = decodeVoiceName(name) ?: return TextToSpeech.ERROR
        val profile = runBlocking {
            AppDatabase.get(applicationContext).modelProfileDao().getById(parsed.first)
        } ?: return TextToSpeech.ERROR
        return if (parsed.second in 0 until profile.speakerCount) {
            TextToSpeech.SUCCESS
        } else {
            TextToSpeech.ERROR
        }
    }

    override fun onLoadVoice(name: String?): Int = onIsValidVoiceName(name)

    override fun onStop() {
        stopped.set(true)
    }

    override fun onSynthesizeText(request: SynthesisRequest, callback: SynthesisCallback) {
        stopped.set(false)
        val prefs = PreferencesStore(applicationContext)
        val parsedVoice = decodeVoiceName(request.voiceName)
        val requestedModelId = parsedVoice?.first
        val speakerId = parsedVoice?.second ?: prefs.getSyncSpeakerId()

        val tts = TtsEngineManager.ensureLoaded(applicationContext, requestedModelId)
        if (tts == null) {
            callback.error()
            return
        }

        val safeSid = speakerId.coerceIn(0, (tts.numSpeakers() - 1).coerceAtLeast(0))
        val baseSpeed = prefs.getSyncSpeed()
        val speed = (baseSpeed * request.speechRate / 100f).coerceIn(0.3f, 3f)

        if (callback.start(tts.sampleRate(), AudioFormat.ENCODING_PCM_16BIT, 1) != TextToSpeech.SUCCESS) {
            callback.error()
            return
        }
        val maxBuf = callback.maxBufferSize.coerceAtLeast(1024)

        try {
            val sentences = SmartSentenceSplitter.split(request.charSequenceText?.toString().orEmpty())
            for (sentence in sentences) {
                if (stopped.get()) return
                synchronized(TtsEngineManager.lock) {
                    tts.generateWithCallback(sentence, safeSid, speed) { samples ->
                        if (stopped.get()) return@generateWithCallback 0
                        val pcm = samples.toPcm16Le()
                        var off = 0
                        while (off < pcm.size) {
                            val n = minOf(maxBuf, pcm.size - off)
                            if (callback.audioAvailable(pcm, off, n) != TextToSpeech.SUCCESS) {
                                stopped.set(true)
                                return@generateWithCallback 0
                            }
                            off += n
                        }
                        1
                    }
                }
            }
            if (!stopped.get()) callback.done()
        } catch (_: Throwable) {
            callback.error()
        }
    }

    companion object {
        private const val VOICE_PREFIX = "localtts:"

        fun encodeVoiceName(modelId: String, sid: Int): String = "$VOICE_PREFIX$modelId:$sid"

        fun decodeVoiceName(name: String?): Pair<String, Int>? {
            if (name == null || !name.startsWith(VOICE_PREFIX)) return null
            val parts = name.removePrefix(VOICE_PREFIX).split(":")
            if (parts.size != 2) return null
            val sid = parts[1].toIntOrNull() ?: return null
            return parts[0] to sid
        }
    }
}
