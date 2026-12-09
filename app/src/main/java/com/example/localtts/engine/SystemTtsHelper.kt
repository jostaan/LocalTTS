package com.example.localtts.engine

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.speech.tts.TextToSpeech
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

object SystemTtsHelper {
    suspend fun isLocalTtsDefaultEngine(context: Context): Boolean {
        val secureDefault = runCatching {
            Settings.Secure.getString(context.contentResolver, "tts_default_synth")
        }.getOrNull()
        if (!secureDefault.isNullOrBlank()) {
            return secureDefault == context.packageName
        }

        return withContext(Dispatchers.Main.immediate) {
            withTimeoutOrNull(2500L) {
                suspendCancellableCoroutine { cont ->
                    var tts: TextToSpeech? = null
                    val mainHandler = Handler(Looper.getMainLooper())
                    try {
                        tts = TextToSpeech(context.applicationContext) { _ ->
                            val isDefault = runCatching { tts?.defaultEngine == context.packageName }
                                .getOrDefault(false)
                            mainHandler.post { runCatching { tts?.shutdown() } }
                            if (cont.isActive) cont.resume(isDefault)
                        }
                        cont.invokeOnCancellation {
                            mainHandler.post { runCatching { tts?.shutdown() } }
                        }
                    } catch (_: Throwable) {
                        if (cont.isActive) cont.resume(false)
                    }
                }
            } ?: false
        }
    }

    fun buildOpenTtsSettingsIntent(): Intent = Intent("com.android.settings.TTS_SETTINGS")
    fun buildFallbackAccessibilityIntent(): Intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
}
