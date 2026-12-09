package com.example.localtts.engine

import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.speech.tts.TextToSpeech
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

object SystemTtsHelper {
    suspend fun isLocalTtsDefaultEngine(context: Context): Boolean {
        val secureDefault = runCatching {
            Settings.Secure.getString(context.contentResolver, "tts_default_synth")
        }.getOrNull()
        if (!secureDefault.isNullOrBlank()) {
            return secureDefault == context.packageName
        }

        return suspendCancellableCoroutine { cont ->
            var tts: TextToSpeech? = null
            tts = TextToSpeech(context.applicationContext) { _ ->
                val isDefault = runCatching { tts?.defaultEngine == context.packageName }.getOrDefault(false)
                runCatching { tts?.shutdown() }
                if (cont.isActive) cont.resume(isDefault)
            }
            cont.invokeOnCancellation {
                runCatching { tts?.shutdown() }
            }
        }
    }

    fun buildOpenTtsSettingsIntent(): Intent = Intent("com.android.settings.TTS_SETTINGS")
    fun buildFallbackAccessibilityIntent(): Intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
}
