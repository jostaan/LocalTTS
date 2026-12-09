package com.example.localtts.models

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import com.example.localtts.data.AppDatabase
import com.example.localtts.data.ModelProfile
import com.example.localtts.data.PreferencesStore
import com.example.localtts.engine.TtsEngineManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

sealed interface ModelInstallState {
    data object Idle : ModelInstallState
    data class Resolving(val sourceLabel: String) : ModelInstallState
    data class Downloading(
        val label: String,
        val progressPercent: Int?,
        val bytesDownloaded: Long,
        val totalBytes: Long
    ) : ModelInstallState
    data class Extracting(val label: String) : ModelInstallState
    data class Validating(val label: String) : ModelInstallState
    data class Completed(val profile: ModelProfile) : ModelInstallState
    data class Failed(val errorMessage: String) : ModelInstallState
}

class ModelPackageInstaller(context: Context) {
    private val appContext = context.applicationContext
    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val resolver = RepoUrlResolver(client)

    private val _installState = MutableStateFlow<ModelInstallState>(ModelInstallState.Idle)
    val installState: StateFlow<ModelInstallState> = _installState.asStateFlow()

    fun resetState() {
        _installState.value = ModelInstallState.Idle
    }

    suspend fun installFromUrl(url: String, customDisplayName: String? = null): ModelProfile =
        withContext(Dispatchers.IO) {
            val modelId = "model_${UUID.randomUUID().toString().take(8)}"
            val stagingDir = File(appContext.cacheDir, "staging_$modelId").apply {
                deleteRecursively()
                mkdirs()
            }
            val finalDir = File(TtsEngineManager.modelsRootDir(appContext), modelId)

            try {
                _installState.value = ModelInstallState.Resolving(url)
                val resolved = resolver.resolve(url)
                val label = customDisplayName?.takeIf { it.isNotBlank() } ?: resolved.suggestedName

                when (resolved) {
                    is ResolvedModelPackage.DirectArchive -> {
                        val archiveFile = File(stagingDir, resolved.archiveName)
                        downloadSingleFile(
                            url = resolved.url,
                            outFile = archiveFile,
                            label = label,
                            accumulatedBefore = 0L,
                            grandTotalBytes = -1L
                        )
                        coroutineContext.ensureActive()
                        _installState.value = ModelInstallState.Extracting(label)
                        val extractDir = File(stagingDir, "extracted")
                        archiveFile.inputStream().use { input ->
                            ArchiveExtractor.extract(input, resolved.archiveName, extractDir)
                        }
                        archiveFile.delete()
                        promoteStagingToModel(extractDir, finalDir, modelId, label, url)
                    }

                    is ResolvedModelPackage.MultiFileList -> {
                        val totalSize = resolved.files.sumOf { it.sizeBytes.coerceAtLeast(0L) }
                        var downloadedSoFar = 0L
                        val filesRoot = File(stagingDir, "files").apply { mkdirs() }
                        for (remoteFile in resolved.files) {
                            coroutineContext.ensureActive()
                            val target = File(filesRoot, remoteFile.relativePath)
                            target.parentFile?.mkdirs()
                            downloadSingleFile(
                                url = remoteFile.downloadUrl,
                                outFile = target,
                                label = "$label (${remoteFile.relativePath.substringAfterLast('/')})",
                                accumulatedBefore = downloadedSoFar,
                                grandTotalBytes = totalSize
                            )
                            downloadedSoFar += target.length()
                        }
                        promoteStagingToModel(filesRoot, finalDir, modelId, label, url)
                    }
                }
            } catch (t: Throwable) {
                finalDir.deleteRecursively()
                val msg = t.message ?: t.javaClass.simpleName
                _installState.value = ModelInstallState.Failed(msg)
                throw t
            } finally {
                stagingDir.deleteRecursively()
            }
        }

    suspend fun importFromSafFolder(treeUri: Uri): ModelProfile = withContext(Dispatchers.IO) {
        val modelId = "local_${UUID.randomUUID().toString().take(8)}"
        val stagingDir = File(appContext.cacheDir, "staging_$modelId").apply {
            deleteRecursively()
            mkdirs()
        }
        val finalDir = File(TtsEngineManager.modelsRootDir(appContext), modelId)

        try {
            val src = DocumentFile.fromTreeUri(appContext, treeUri)
                ?: error("Không mở được thư mục đã chọn")
            val label = src.name ?: "Model từ máy"
            var count = 0
            _installState.value = ModelInstallState.Downloading("$label (0 tệp)", null, 0L, -1L)

            val root = findDirWithMatch(src, 0) {
                it.isFile && it.name?.endsWith(".onnx", true) == true
            } ?: error("Không tìm thấy tệp *.onnx trong thư mục đã chọn")

            val onnx = pickDocument(src, root) { it.isFile && it.name?.endsWith(".onnx", true) == true }
                ?: error("Không tìm thấy tệp *.onnx trong thư mục đã chọn")
            val tokensDoc = pickDocument(src, root) { it.isFile && it.name == "tokens.txt" }
            val jsonDoc = pickDocument(src, root) {
                it.isFile && (it.name?.endsWith(".onnx.json", true) == true || it.name == "config.json")
            }
            if (tokensDoc == null && jsonDoc == null) {
                error("Thư mục thiếu tokens.txt hoặc tệp cấu hình *.onnx.json")
            }

            val espeak = pickDocument(src, root) { it.isDirectory && it.name == "espeak-ng-data" }
            val lexicon = pickDocument(src, root) {
                it.isFile && it.name?.startsWith("lexicon", true) == true && it.name?.endsWith(".txt", true) == true
            }

            suspend fun copyDoc(doc: DocumentFile, outFile: File) {
                coroutineContext.ensureActive()
                val input = appContext.contentResolver.openInputStream(doc.uri)
                    ?: error("Không đọc được ${doc.name}")
                input.use { i -> outFile.outputStream().use { o -> i.copyTo(o, 64 * 1024) } }
                count++
                _installState.value = ModelInstallState.Downloading("$label ($count tệp)", null, count.toLong(), -1L)
            }

            suspend fun copyDocDir(dirDoc: DocumentFile, outDir: File) {
                outDir.mkdirs()
                for (child in dirDoc.listFiles()) {
                    val name = child.name ?: continue
                    if (child.isDirectory) copyDocDir(child, File(outDir, name))
                    else copyDoc(child, File(outDir, name))
                }
            }

            copyDoc(onnx, File(stagingDir, onnx.name!!))
            tokensDoc?.let { copyDoc(it, File(stagingDir, "tokens.txt")) }
            espeak?.let { copyDocDir(it, File(stagingDir, "espeak-ng-data")) }
            lexicon?.let { copyDoc(it, File(stagingDir, it.name!!)) }

            // Copy optional Piper JSON and FST rule files from root
            for (extra in root.listFiles()) {
                val n = extra.name ?: continue
                if (extra.isFile && (n.endsWith(".onnx.json", true) || n == "config.json" || n.endsWith(".fst", true))) {
                    copyDoc(extra, File(stagingDir, n))
                }
            }

            promoteStagingToModel(stagingDir, finalDir, modelId, label, treeUri.toString())
        } catch (t: Throwable) {
            finalDir.deleteRecursively()
            val msg = t.message ?: t.javaClass.simpleName
            _installState.value = ModelInstallState.Failed(msg)
            throw t
        } finally {
            stagingDir.deleteRecursively()
        }
    }

    suspend fun importFromSafArchive(archiveUri: Uri): ModelProfile = withContext(Dispatchers.IO) {
        val modelId = "archive_${UUID.randomUUID().toString().take(8)}"
        val stagingDir = File(appContext.cacheDir, "staging_$modelId").apply {
            deleteRecursively()
            mkdirs()
        }
        val finalDir = File(TtsEngineManager.modelsRootDir(appContext), modelId)

        try {
            val fileName = queryDisplayName(archiveUri) ?: "model.tar.bz2"
            val label = fileName.substringBefore(".tar").substringBefore(".zip")
            _installState.value = ModelInstallState.Extracting(label)

            val input = appContext.contentResolver.openInputStream(archiveUri)
                ?: error("Không thể mở tệp nén đã chọn")
            input.use { stream ->
                ArchiveExtractor.extract(stream, fileName, stagingDir)
            }

            promoteStagingToModel(stagingDir, finalDir, modelId, label, archiveUri.toString())
        } catch (t: Throwable) {
            finalDir.deleteRecursively()
            val msg = t.message ?: t.javaClass.simpleName
            _installState.value = ModelInstallState.Failed(msg)
            throw t
        } finally {
            stagingDir.deleteRecursively()
        }
    }

    private suspend fun promoteStagingToModel(
        sourceDir: File,
        finalDir: File,
        modelId: String,
        displayName: String,
        sourceUrl: String
    ): ModelProfile {
        coroutineContext.ensureActive()
        _installState.value = ModelInstallState.Validating(displayName)

        finalDir.deleteRecursively()
        if (!sourceDir.renameTo(finalDir)) {
            sourceDir.copyRecursively(finalDir, overwrite = true)
        }

        // Convert raw Piper (.onnx + .onnx.json) to sherpa-onnx format if tokens.txt/metadata are missing
        PiperToSherpaConverter.convertIfNeeded(finalDir)

        // Ensure espeak-ng-data/ or lexicon*.txt exists; fetch shared espeak-ng-data automatically for raw Piper models
        ensureEspeakOrLexiconPresent(finalDir)

        val profile = TtsEngineManager.inspectVerifyAndActivate(
            context = appContext,
            dir = finalDir,
            modelId = modelId,
            displayName = displayName,
            sourceUrl = sourceUrl
        )

        AppDatabase.get(appContext).modelProfileDao().upsert(profile)
        PreferencesStore(appContext).setActiveModel(profile.id, 0)

        _installState.value = ModelInstallState.Completed(profile)
        return profile
    }

    private suspend fun ensureEspeakOrLexiconPresent(targetDir: File) {
        val hasEspeak = targetDir.walkTopDown().any { it.isDirectory && it.name == "espeak-ng-data" }
        val hasLexicon = targetDir.walkTopDown().any {
            it.isFile && it.name.startsWith("lexicon", true) && it.extension.equals("txt", true)
        }
        if (hasEspeak || hasLexicon) return

        val onnxParent = targetDir.walkTopDown()
            .firstOrNull { it.isFile && it.extension.equals("onnx", true) }
            ?.parentFile ?: targetDir
        val destEspeak = File(onnxParent, "espeak-ng-data")

        val sharedRoot = File(appContext.filesDir, "shared_espeak")
        val cachedEspeak = File(sharedRoot, "espeak-ng-data")
        if (cachedEspeak.isDirectory && File(cachedEspeak, "phontab").isFile) {
            cachedEspeak.copyRecursively(destEspeak, overwrite = true)
            return
        }

        // Reuse espeak-ng-data from any already-installed model if present
        val existingEspeak = TtsEngineManager.modelsRootDir(appContext).walkTopDown()
            .firstOrNull {
                it.isDirectory &&
                    it.name == "espeak-ng-data" &&
                    !it.absolutePath.startsWith(targetDir.absolutePath) &&
                    File(it, "phontab").isFile
            }
        if (existingEspeak != null) {
            existingEspeak.copyRecursively(cachedEspeak, overwrite = true)
            existingEspeak.copyRecursively(destEspeak, overwrite = true)
            return
        }

        // Download official sherpa-onnx espeak-ng-data bundle (~4 MB)
        val tmpArchive = File(appContext.cacheDir, "espeak-ng-data.tar.bz2")
        try {
            downloadSingleFile(
                url = ESPEAK_DATA_URL,
                outFile = tmpArchive,
                label = "Dữ liệu phát âm eSpeak-ng",
                accumulatedBefore = 0L,
                grandTotalBytes = -1L
            )
            _installState.value = ModelInstallState.Extracting("Dữ liệu phát âm eSpeak-ng")
            sharedRoot.deleteRecursively()
            sharedRoot.mkdirs()
            tmpArchive.inputStream().use { input ->
                ArchiveExtractor.extract(input, "espeak-ng-data.tar.bz2", sharedRoot)
            }
            val extracted = sharedRoot.walkTopDown().firstOrNull {
                it.isDirectory && it.name == "espeak-ng-data"
            } ?: error("Không tìm thấy espeak-ng-data sau khi giải nén")
            extracted.copyRecursively(destEspeak, overwrite = true)
        } finally {
            tmpArchive.delete()
        }
    }

    private suspend fun downloadSingleFile(
        url: String,
        outFile: File,
        label: String,
        accumulatedBefore: Long,
        grandTotalBytes: Long
    ) {
        val req = Request.Builder().url(url).header("User-Agent", "LocalTTS-Android").build()
        client.newCall(req).execute().use { response ->
            if (!response.isSuccessful) {
                error("Tải xuống thất bại (HTTP ${response.code}): $url")
            }
            val body = response.body ?: error("Phản hồi tải xuống rỗng")
            val fileTotal = body.contentLength()
            val expectedTotal = when {
                grandTotalBytes > 0L -> grandTotalBytes
                fileTotal > 0L -> fileTotal
                else -> -1L
            }

            var currentFileRead = 0L
            var lastUiUpdate = 0L
            val buffer = ByteArray(32 * 1024)
            body.byteStream().use { input ->
                outFile.outputStream().use { output ->
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        currentFileRead += read
                        val now = System.currentTimeMillis()
                        if (now - lastUiUpdate >= 120L) {
                            lastUiUpdate = now
                            val totalRead = accumulatedBefore + currentFileRead
                            val pct = if (expectedTotal > 0L) {
                                ((totalRead * 100L) / expectedTotal).toInt().coerceIn(0, 100)
                            } else null
                            _installState.value = ModelInstallState.Downloading(
                                label = label,
                                progressPercent = pct,
                                bytesDownloaded = totalRead,
                                totalBytes = expectedTotal
                            )
                        }
                    }
                    output.flush()
                }
            }
        }
    }

    private fun queryDisplayName(uri: Uri): String? = runCatching {
        appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    private fun findDirWithMatch(
        dir: DocumentFile,
        depth: Int,
        match: (DocumentFile) -> Boolean
    ): DocumentFile? {
        val children = dir.listFiles()
        if (children.any(match)) return dir
        if (depth >= 3) return null
        return children.filter { it.isDirectory }.firstNotNullOfOrNull { findDirWithMatch(it, depth + 1, match) }
    }

    private fun pickDocument(
        src: DocumentFile,
        root: DocumentFile,
        match: (DocumentFile) -> Boolean
    ): DocumentFile? =
        root.listFiles().firstOrNull(match) ?: findDirWithMatch(src, 0, match)?.listFiles()?.firstOrNull(match)

    companion object {
        private const val ESPEAK_DATA_URL =
            "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/espeak-ng-data.tar.bz2"
    }
}
