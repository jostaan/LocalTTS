package com.example.localtts.engine

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext

object WavExporter {
    suspend fun exportToCacheWav(
        context: Context,
        text: String,
        speakerId: Int,
        speed: Float,
        onProgress: (current: Int, total: Int) -> Unit
    ): File = withContext(Dispatchers.IO) {
        val sentences = SmartSentenceSplitter.split(text)
        if (sentences.isEmpty()) error("Không có nội dung văn bản hợp lệ để xuất âm thanh")

        val tts = TtsEngineManager.ensureLoaded(context)
            ?: error("Chưa nạp mô hình giọng nói")

        val shareDir = File(context.cacheDir, "shared_audio").apply { mkdirs() }
        // Clean old temp wavs (> 6 hours) to keep app cache lean
        val cutoff = System.currentTimeMillis() - 6 * 3600_000L
        shareDir.listFiles()?.forEach { old ->
            if (old.lastModified() < cutoff) old.delete()
        }

        val outFile = File(shareDir, "localtts_${System.currentTimeMillis()}.wav")
        val sampleRate = tts.sampleRate()
        val safeSid = speakerId.coerceIn(0, (tts.numSpeakers() - 1).coerceAtLeast(0))
        var totalPcmBytes = 0L

        FileOutputStream(outFile).use { fos ->
            // Write placeholder 44-byte WAV header
            fos.write(buildWavHeader(sampleRate = sampleRate, dataSize = 0))

            sentences.forEachIndexed { index, sentence ->
                coroutineContext.ensureActive()
                onProgress(index + 1, sentences.size)
                val audio = synchronized(TtsEngineManager.lock) {
                    tts.generate(sentence, safeSid, speed)
                }
                val pcm = audio.samples.toPcm16Le()
                fos.write(pcm)
                totalPcmBytes += pcm.size
            }
            fos.flush()
        }

        patchWavSizes(outFile, totalPcmBytes)
        outFile
    }

    suspend fun copyFileToUri(context: Context, source: File, destUri: Uri) = withContext(Dispatchers.IO) {
        context.contentResolver.openOutputStream(destUri)?.use { out ->
            source.inputStream().use { input ->
                input.copyTo(out, 64 * 1024)
            }
        } ?: error("Không thể ghi tệp vào vị trí đã chọn")
    }

    fun buildShareIntent(context: Context, wavFile: File, chooserTitle: String): Intent {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            wavFile
        )
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "audio/wav"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "LocalTTS Audio")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(sendIntent, chooserTitle)
    }

    private fun buildWavHeader(sampleRate: Int, dataSize: Long): ByteArray {
        val channels = 1
        val bitsPerSample = 16
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val blockAlign = (channels * bitsPerSample / 8).toShort()
        val chunkSize = (36L + dataSize).coerceAtMost(0xFFFFFFFFL).toInt()

        return ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(chunkSize)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16) // PCM subchunk size
            putShort(1) // PCM format
            putShort(channels.toShort())
            putInt(sampleRate)
            putInt(byteRate)
            putShort(blockAlign)
            putShort(bitsPerSample.toShort())
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataSize.coerceAtMost(0xFFFFFFFFL).toInt())
        }.array()
    }

    private fun patchWavSizes(file: File, dataSize: Long) {
        RandomAccessFile(file, "rw").use { raf ->
            val buf = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN)
            raf.seek(4)
            buf.putInt((36L + dataSize).coerceAtMost(0xFFFFFFFFL).toInt())
            raf.write(buf.array())

            buf.clear()
            raf.seek(40)
            buf.putInt(dataSize.coerceAtMost(0xFFFFFFFFL).toInt())
            raf.write(buf.array())
        }
    }
}
