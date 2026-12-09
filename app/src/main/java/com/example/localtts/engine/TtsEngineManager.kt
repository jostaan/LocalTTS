package com.example.localtts.engine

import android.content.Context
import com.example.localtts.data.AppDatabase
import com.example.localtts.data.ModelProfile
import com.example.localtts.data.PreferencesStore
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File

data class EngineRuntimeState(
    val activeProfile: ModelProfile? = null,
    val isLoaded: Boolean = false,
    val lastError: String? = null
)

object TtsEngineManager {
    val lock = Any()
    private val json = Json { ignoreUnknownKeys = true }

    @Volatile private var tts: OfflineTts? = null
    @Volatile private var loadedModelId: String? = null

    private val _state = MutableStateFlow(EngineRuntimeState())
    val state: StateFlow<EngineRuntimeState> = _state.asStateFlow()

    fun modelsRootDir(context: Context): File =
        File(context.applicationContext.filesDir, "tts_models").apply { mkdirs() }

    fun getLoadedTts(): OfflineTts? = synchronized(lock) { tts }

    fun ensureLoaded(
        context: Context,
        requestedModelId: String? = null
    ): OfflineTts? = synchronized(lock) {
        val appContext = context.applicationContext
        val db = AppDatabase.get(appContext)
        val dao = db.modelProfileDao()
        val prefs = PreferencesStore(appContext)

        runBlocking {
            migrateLegacyModelIfNeeded(appContext)

            val targetId = requestedModelId ?: prefs.getSyncModelId()
            var profile = targetId?.let { dao.getById(it) }
            if (profile == null) {
                profile = dao.getAll().firstOrNull()
                if (profile != null) {
                    prefs.setActiveModel(profile.id, 0)
                }
            }

            if (profile == null) {
                releaseInternal()
                _state.value = EngineRuntimeState(activeProfile = null, isLoaded = false, lastError = null)
                return@runBlocking null
            }

            if (tts != null && loadedModelId == profile.id) {
                return@runBlocking tts
            }

            loadProfileLocked(profile)
        }
    }

    fun activateProfile(context: Context, profile: ModelProfile): OfflineTts? = synchronized(lock) {
        val appContext = context.applicationContext
        val prefs = PreferencesStore(appContext)
        runBlocking {
            val safeSid = prefs.getSyncSpeakerId().coerceIn(0, (profile.speakerCount - 1).coerceAtLeast(0))
            prefs.setActiveModel(profile.id, safeSid)
        }
        loadProfileLocked(profile)
    }

    fun unloadIfActive(modelId: String) = synchronized(lock) {
        if (loadedModelId == modelId) {
            releaseInternal()
            _state.value = EngineRuntimeState(activeProfile = null, isLoaded = false, lastError = null)
        }
    }

    fun inspectAndVerifyDirectory(
        dir: File,
        modelId: String,
        displayName: String,
        sourceUrl: String
    ): ModelProfile {
        val files = dir.walkTopDown().filter { it.isFile }.toList()
        val onnxFile = files.firstOrNull { it.extension.equals("onnx", ignoreCase = true) }
            ?: error("Không tìm thấy tệp mô hình *.onnx trong gói")
        val tokensFile = files.firstOrNull { it.name == "tokens.txt" }
            ?: error("Không tìm thấy tokens.txt (bắt buộc cho sherpa-onnx)")

        val espeakDir = dir.walkTopDown().firstOrNull { it.isDirectory && it.name == "espeak-ng-data" }
        val lexiconFile = files.firstOrNull {
            it.name.startsWith("lexicon", ignoreCase = true) && it.extension.equals("txt", ignoreCase = true)
        }

        if (espeakDir == null && lexiconFile == null) {
            error("Thiếu thư mục espeak-ng-data/ hoặc tệp lexicon*.txt trong gói model")
        }

        val ruleFsts = files
            .filter { it.extension.equals("fst", ignoreCase = true) }
            .sortedBy { it.name }

        // Normalize into dir root references via relative paths
        val basePath = dir.absolutePath.trimEnd('/') + "/"
        val onnxRel = onnxFile.absolutePath.removePrefix(basePath)
        val tokensRel = tokensFile.absolutePath.removePrefix(basePath)
        val espeakRel = espeakDir?.absolutePath?.removePrefix(basePath)
        val lexiconRel = lexiconFile?.absolutePath?.removePrefix(basePath)
        val fstRels = ruleFsts.joinToString(",") { it.absolutePath.removePrefix(basePath) }

        // Parse optional Piper JSON config for speaker names & metadata
        val jsonConfigFile = files.firstOrNull {
            it.name == "${onnxFile.name}.json" || it.name == "config.json"
        }
        val speakerLabels = parseSpeakerLabels(jsonConfigFile)

        // Ensure tokens.txt is directly accessible if onnx/tokens were nested inside a subfolder
        val vitsConfig = OfflineTtsVitsModelConfig(
            model = File(dir, onnxRel).absolutePath,
            lexicon = lexiconRel?.let { File(dir, it).absolutePath }.orEmpty(),
            tokens = File(dir, tokensRel).absolutePath,
            dataDir = espeakRel?.let { File(dir, it).absolutePath }.orEmpty()
        )
        val modelConfig = OfflineTtsModelConfig(
            vits = vitsConfig,
            numThreads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4),
            provider = "cpu"
        )
        val ttsConfig = OfflineTtsConfig(
            model = modelConfig,
            ruleFsts = ruleFsts.joinToString(",") { it.absolutePath }
        )

        var probe: OfflineTts? = null
        val sampleRate: Int
        val speakerCount: Int
        try {
            probe = OfflineTts(config = ttsConfig)
            sampleRate = probe.sampleRate()
            speakerCount = probe.numSpeakers().coerceAtLeast(1)
        } catch (t: Throwable) {
            throw IllegalStateException(
                "Không thể khởi tạo sherpa-onnx (model cần có metadata nhúng cho sherpa-onnx): ${t.message ?: t.javaClass.simpleName}",
                t
            )
        } finally {
            runCatching { probe?.release() }
        }

        // If onnx/tokens were nested, keep relative paths stored cleanly in ruleFstNames & onnxFileName
        val totalBytes = files.sumOf { it.length() }
        return ModelProfile(
            id = modelId,
            displayName = displayName.ifBlank { onnxFile.nameWithoutExtension },
            sourceUrl = sourceUrl,
            directoryPath = dir.absolutePath,
            onnxFileName = onnxRel,
            hasEspeakData = espeakRel != null,
            lexiconFileName = lexiconRel,
            ruleFstNames = fstRels,
            sampleRate = sampleRate,
            speakerCount = speakerCount,
            speakerLabelsJson = json.encodeToString(speakerLabels),
            sizeBytes = totalBytes,
            installedAt = System.currentTimeMillis()
        )
    }

    fun parseSpeakerMap(profile: ModelProfile?): Map<Int, String> {
        if (profile == null) return emptyMap()
        return runCatching {
            json.decodeFromString<Map<Int, String>>(profile.speakerLabelsJson)
        }.getOrDefault(emptyMap())
    }

    private fun parseSpeakerLabels(configFile: File?): Map<Int, String> {
        if (configFile == null || !configFile.isFile) return emptyMap()
        return runCatching {
            val root = json.parseToJsonElement(configFile.readText()).jsonObject
            val idMap = root["speaker_id_map"]?.jsonObject ?: return emptyMap()
            buildMap {
                for ((name, value) in idMap) {
                    val id = value.jsonPrimitive.intOrNull ?: continue
                    put(id, name)
                }
            }
        }.getOrDefault(emptyMap())
    }

    private fun loadProfileLocked(profile: ModelProfile): OfflineTts? {
        val dir = File(profile.directoryPath)
        val onnxFile = File(dir, profile.onnxFileName)
        val tokensFile = findTokensFile(dir, onnxFile.parentFile)
        if (!dir.isDirectory || !onnxFile.isFile || tokensFile == null) {
            releaseInternal()
            val msg = "Tệp của mô hình '${profile.displayName}' không còn tồn tại trên máy"
            _state.value = EngineRuntimeState(activeProfile = profile, isLoaded = false, lastError = msg)
            return null
        }

        val espeakDir = if (profile.hasEspeakData) {
            dir.walkTopDown().firstOrNull { it.isDirectory && it.name == "espeak-ng-data" }
        } else null
        val lexiconFile = profile.lexiconFileName?.let { File(dir, it) }?.takeIf { it.isFile }
        val fstPaths = profile.ruleFstNames
            .split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { File(dir, it) }
            .filter { it.isFile }
            .joinToString(",") { it.absolutePath }

        return try {
            releaseInternal()
            val vits = OfflineTtsVitsModelConfig(
                model = onnxFile.absolutePath,
                lexicon = lexiconFile?.absolutePath.orEmpty(),
                tokens = tokensFile.absolutePath,
                dataDir = espeakDir?.absolutePath.orEmpty()
            )
            val cfg = OfflineTtsConfig(
                model = OfflineTtsModelConfig(
                    vits = vits,
                    numThreads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4),
                    provider = "cpu"
                ),
                ruleFsts = fstPaths
            )
            val created = OfflineTts(config = cfg)
            tts = created
            loadedModelId = profile.id
            _state.value = EngineRuntimeState(
                activeProfile = profile.copy(
                    sampleRate = created.sampleRate(),
                    speakerCount = created.numSpeakers().coerceAtLeast(1)
                ),
                isLoaded = true,
                lastError = null
            )
            created
        } catch (t: Throwable) {
            releaseInternal()
            val err = t.message ?: t.javaClass.simpleName
            _state.value = EngineRuntimeState(activeProfile = profile, isLoaded = false, lastError = err)
            null
        }
    }

    private fun findTokensFile(root: File, preferredParent: File?): File? {
        preferredParent?.let { parent ->
            File(parent, "tokens.txt").takeIf { it.isFile }?.let { return it }
        }
        return root.walkTopDown().firstOrNull { it.isFile && it.name == "tokens.txt" }
    }

    private suspend fun migrateLegacyModelIfNeeded(context: Context) {
        val legacyDir = File(context.filesDir, "tts_model")
        if (!legacyDir.isDirectory) return
        val hasOnnx = legacyDir.listFiles { f -> f.isFile && f.extension == "onnx" }?.isNotEmpty() == true
        val hasTokens = File(legacyDir, "tokens.txt").isFile
        if (!hasOnnx || !hasTokens) {
            legacyDir.deleteRecursively()
            return
        }
        val targetDir = File(modelsRootDir(context), "legacy_local")
        if (!targetDir.exists()) {
            if (!legacyDir.renameTo(targetDir)) {
                legacyDir.copyRecursively(targetDir, overwrite = true)
                legacyDir.deleteRecursively()
            }
        }
        val dao = AppDatabase.get(context).modelProfileDao()
        if (dao.getById("legacy_local") == null) {
            runCatching {
                val profile = inspectAndVerifyDirectory(
                    dir = targetDir,
                    modelId = "legacy_local",
                    displayName = "Model nội bộ đã cài",
                    sourceUrl = "local://migrated"
                )
                dao.upsert(profile)
                PreferencesStore(context).setActiveModel(profile.id, 0)
            }
        }
    }

    private fun releaseInternal() {
        runCatching { tts?.release() }
        tts = null
        loadedModelId = null
    }
}
