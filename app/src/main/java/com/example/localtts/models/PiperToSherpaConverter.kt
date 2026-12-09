package com.example.localtts.models

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile

object PiperToSherpaConverter {
    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Ensures a directory containing a Piper *.onnx + *.onnx.json pair has:
     * 1) `tokens.txt` generated from `phoneme_id_map` if missing.
     * 2) sherpa-onnx `metadata_props` appended to the `*.onnx` ModelProto if missing.
     */
    fun convertIfNeeded(dir: File): Boolean {
        val files = dir.walkTopDown().filter { it.isFile }.toList()
        val onnxFile = files.firstOrNull { it.extension.equals("onnx", ignoreCase = true) }
            ?: return false

        val onnxParent = onnxFile.parentFile ?: dir
        val jsonFile = files.firstOrNull {
            it.name.equals("${onnxFile.name}.json", ignoreCase = true) ||
                it.name.equals("config.json", ignoreCase = true)
        } ?: return false

        val root = runCatching {
            json.parseToJsonElement(jsonFile.readText(Charsets.UTF_8)).jsonObject
        }.getOrNull() ?: return false

        var modified = false

        // 1. Generate tokens.txt from phoneme_id_map if missing
        val existingTokens = files.firstOrNull { it.name == "tokens.txt" }
        if (existingTokens == null) {
            val phonemeMap = root["phoneme_id_map"]?.jsonObject
                ?: error("Tệp cấu hình ${jsonFile.name} thiếu phoneme_id_map để tạo tokens.txt")
            val entries = ArrayList<Pair<String, Int>>(phonemeMap.size)
            for ((token, value) in phonemeMap) {
                val arr = value as? JsonArray ?: continue
                val id = arr.firstOrNull()?.jsonPrimitive?.intOrNull ?: continue
                entries.add(token to id)
            }
            if (entries.isEmpty()) {
                error("phoneme_id_map rỗng trong ${jsonFile.name}")
            }
            entries.sortBy { it.second }
            val tokensOut = File(onnxParent, "tokens.txt")
            tokensOut.bufferedWriter(Charsets.UTF_8).use { writer ->
                for ((token, id) in entries) {
                    writer.write("$token $id\n")
                }
            }
            modified = true
        }

        // 2. Append sherpa-onnx metadata_props (Protobuf field 14) to *.onnx if missing
        if (!hasMetadataProps(onnxFile)) {
            val meta = extractMetadataFromPiperJson(root)
            appendMetadataProps(onnxFile, meta)
            modified = true
        }

        return modified
    }

    private fun extractMetadataFromPiperJson(root: JsonObject): Map<String, String> {
        val audio = root["audio"]?.jsonObject
        val sampleRate = audio?.get("sample_rate")?.jsonPrimitive?.intOrNull ?: 22050

        val espeak = root["espeak"]?.jsonObject
        val voice = espeak?.get("voice")?.jsonPrimitive?.content?.takeIf { it.isNotBlank() } ?: "vi"

        val explicitSpeakers = root["num_speakers"]?.jsonPrimitive?.intOrNull
        val speakerIdMapSize = root["speaker_id_map"]?.jsonObject?.size
        val nSpeakers = (explicitSpeakers ?: speakerIdMapSize ?: 1).coerceAtLeast(1)

        val language = when {
            voice.startsWith("vi", ignoreCase = true) -> "Vietnamese"
            voice.startsWith("en", ignoreCase = true) -> "English"
            else -> voice
        }

        return linkedMapOf(
            "model_type" to "vits",
            "comment" to "piper",
            "language" to language,
            "voice" to voice,
            "has_espeak" to "1",
            "n_speakers" to nSpeakers.toString(),
            "sample_rate" to sampleRate.toString()
        )
    }

    private fun hasMetadataProps(onnxFile: File): Boolean {
        val len = onnxFile.length()
        if (len <= 0L) return false
        val tailSize = minOf(len, 4096L).toInt()
        val buf = ByteArray(tailSize)
        RandomAccessFile(onnxFile, "r").use { raf ->
            raf.seek(len - tailSize)
            raf.readFully(buf)
        }
        val tailStr = String(buf, Charsets.ISO_8859_1)
        return tailStr.contains("model_type") && tailStr.contains("sample_rate")
    }

    private fun appendMetadataProps(onnxFile: File, metadata: Map<String, String>) {
        val payload = ByteArrayOutputStream()
        for ((k, v) in metadata) {
            payload.write(encodeMetadataEntry(k, v))
        }
        FileOutputStream(onnxFile, true).use { fos ->
            fos.write(payload.toByteArray())
            fos.flush()
        }
    }

    private fun encodeMetadataEntry(key: String, value: String): ByteArray {
        val keyBytes = key.toByteArray(Charsets.UTF_8)
        val valBytes = value.toByteArray(Charsets.UTF_8)

        val entry = ByteArrayOutputStream()
        entry.write(0x0A) // StringStringEntryProto field 1 (key), wire type 2
        writeVarint(entry, keyBytes.size)
        entry.write(keyBytes)

        entry.write(0x12) // StringStringEntryProto field 2 (value), wire type 2
        writeVarint(entry, valBytes.size)
        entry.write(valBytes)

        val entryBytes = entry.toByteArray()
        val outer = ByteArrayOutputStream()
        outer.write(0x72) // ModelProto field 14 (metadata_props), wire type 2: (14 << 3) | 2 = 0x72
        writeVarint(outer, entryBytes.size)
        outer.write(entryBytes)
        return outer.toByteArray()
    }

    private fun writeVarint(out: ByteArrayOutputStream, value: Int) {
        var v = value
        while ((v and 0x7F.inv()) != 0) {
            out.write((v and 0x7F) or 0x80)
            v = v ushr 7
        }
        out.write(v)
    }
}
