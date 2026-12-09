package com.example.localtts.models

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URI

data class RemoteModelFile(
    val relativePath: String,
    val downloadUrl: String,
    val sizeBytes: Long = 0L
)

sealed interface ResolvedModelPackage {
    val suggestedName: String

    data class DirectArchive(
        val url: String,
        val archiveName: String,
        override val suggestedName: String
    ) : ResolvedModelPackage

    data class MultiFileList(
        val files: List<RemoteModelFile>,
        override val suggestedName: String
    ) : ResolvedModelPackage
}

class RepoUrlResolver(private val client: OkHttpClient) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun resolve(rawUrl: String): ResolvedModelPackage = withContext(Dispatchers.IO) {
        val trimmed = rawUrl.trim()
        require(trimmed.startsWith("https://", ignoreCase = true) || trimmed.startsWith("http://", ignoreCase = true)) {
            "Liên kết phải bắt đầu bằng https:// hoặc http://"
        }

        val uri = URI(trimmed)
        val host = (uri.host ?: "").lowercase()
        val path = uri.path.orEmpty().trim('/')

        // 1. Direct archive links (.tar.bz2, .tar.gz, .tgz, .tar.xz, .zip)
        if (isArchiveUrl(path)) {
            val fileName = path.substringAfterLast('/')
            val name = fileName
                .removeSuffix(".tar.bz2")
                .removeSuffix(".tbz2")
                .removeSuffix(".tar.gz")
                .removeSuffix(".tgz")
                .removeSuffix(".tar.xz")
                .removeSuffix(".txz")
                .removeSuffix(".zip")
            return@withContext ResolvedModelPackage.DirectArchive(
                url = trimmed,
                archiveName = fileName,
                suggestedName = name
            )
        }

        when {
            host.contains("huggingface.co") -> resolveHuggingFaceRepo(path)
            host.contains("github.com") -> resolveGitHubRepo(path)
            else -> error("Chỉ hỗ trợ liên kết từ huggingface.co, github.com hoặc đường dẫn tải trực tiếp .tar.bz2 / .zip")
        }
    }

    private fun isArchiveUrl(path: String): Boolean {
        val lower = path.lowercase()
        return lower.endsWith(".tar.bz2") ||
            lower.endsWith(".tbz2") ||
            lower.endsWith(".tar.gz") ||
            lower.endsWith(".tgz") ||
            lower.endsWith(".tar.xz") ||
            lower.endsWith(".txz") ||
            lower.endsWith(".zip")
    }

    private fun resolveHuggingFaceRepo(path: String): ResolvedModelPackage {
        val segments = path.split('/').filter { it.isNotBlank() }
        if (segments.size < 2) {
            error("Liên kết Hugging Face cần có dạng huggingface.co/<tác_giả>/<tên_model>")
        }
        val owner = segments[0]
        val repo = segments[1]

        // Extract optional branch & subpath if user pasted /tree/main/subdir or /blob/main/...
        var branch = "main"
        var subPrefix = ""
        if (segments.size >= 4 && (segments[2] == "tree" || segments[2] == "blob" || segments[2] == "resolve")) {
            branch = segments[3]
            if (segments.size > 4) {
                val tail = segments.drop(4)
                subPrefix = if (segments[2] == "tree") tail.joinToString("/") else tail.dropLast(1).joinToString("/")
            }
        }

        var resolvedBranch = branch
        val treeItems = fetchHfTree(owner, repo, branch)
            ?: if (branch == "main") {
                resolvedBranch = "master"
                fetchHfTree(owner, repo, "master")
            } else {
                null
            }
            ?: error("Không thể đọc danh sách tệp từ kho Hugging Face ($owner/$repo)")

        val filtered = if (subPrefix.isNotEmpty()) {
            treeItems.filter { it.path == subPrefix || it.path.startsWith("$subPrefix/") }
        } else {
            treeItems
        }

        // Prefer a release archive inside the repo if present
        val archiveItem = filtered.firstOrNull { isArchiveUrl(it.path) }
        if (archiveItem != null) {
            val fileName = archiveItem.path.substringAfterLast('/')
            return ResolvedModelPackage.DirectArchive(
                url = "https://huggingface.co/$owner/$repo/resolve/$resolvedBranch/${archiveItem.path}",
                archiveName = fileName,
                suggestedName = repo
            )
        }

        val onnxEntries = filtered.filter { it.path.endsWith(".onnx", ignoreCase = true) }
        if (onnxEntries.isEmpty()) {
            error("Không tìm thấy tệp mô hình *.onnx trong kho Hugging Face này")
        }

        val tokensEntry = filtered.firstOrNull { it.path.endsWith("/tokens.txt") || it.path == "tokens.txt" }
        val piperJsonEntry = filtered.firstOrNull {
            it.path.endsWith(".onnx.json", ignoreCase = true) ||
                it.path == "config.json" ||
                it.path.endsWith("/config.json")
        }

        if (tokensEntry == null && piperJsonEntry == null) {
            error("Kho thiếu cả tokens.txt lẫn tệp cấu hình *.onnx.json để chuyển đổi")
        }

        // Determine common base directory around tokens.txt or the primary .onnx file
        val anchorPath = tokensEntry?.path ?: onnxEntries.first().path
        val baseDir = anchorPath.substringBeforeLast('/', "")
        val scoped = if (baseDir.isNotEmpty()) {
            val inBase = filtered.filter { it.path.startsWith("$baseDir/") }
            if (inBase.any { it.path.endsWith(".onnx", ignoreCase = true) }) inBase else filtered
        } else {
            filtered
        }

        val needed = selectRequiredModelFiles(scoped)
        if (needed.none { it.path.endsWith(".onnx", ignoreCase = true) }) {
            error("Không tìm thấy tệp mô hình *.onnx hợp lệ")
        }

        val remoteFiles = needed.map { entry ->
            val rel = if (baseDir.isNotEmpty() && entry.path.startsWith("$baseDir/")) {
                entry.path.removePrefix("$baseDir/")
            } else {
                entry.path
            }
            RemoteModelFile(
                relativePath = rel,
                downloadUrl = "https://huggingface.co/$owner/$repo/resolve/$resolvedBranch/${entry.path}",
                sizeBytes = entry.size
            )
        }

        return ResolvedModelPackage.MultiFileList(
            files = remoteFiles,
            suggestedName = repo
        )
    }

    private fun selectRequiredModelFiles(entries: List<HfTreeEntry>): List<HfTreeEntry> {
        val candidates = entries.filter { entry ->
            val p = entry.path.lowercase()
            p.endsWith(".onnx") ||
                p.endsWith(".onnx.json") ||
                p.endsWith("/config.json") || p == "config.json" ||
                p.endsWith("/tokens.txt") || p == "tokens.txt" ||
                p.contains("espeak-ng-data/") ||
                (p.substringAfterLast('/').startsWith("lexicon") && p.endsWith(".txt")) ||
                p.endsWith(".fst")
        }

        // If there are multiple .onnx files in a repo without clear single-model scope, avoid downloading duplicate checkpoints
        val onnxFiles = candidates.filter { it.path.endsWith(".onnx", ignoreCase = true) }
        if (onnxFiles.size <= 1) return candidates

        val primaryOnnx = onnxFiles.firstOrNull { !it.path.lowercase().contains("fp16") && !it.path.lowercase().contains("int8") }
            ?: onnxFiles.first()
        val primaryJsonName = "${primaryOnnx.path}.json"

        return candidates.filter { entry ->
            if (entry.path.endsWith(".onnx", ignoreCase = true)) {
                entry.path == primaryOnnx.path
            } else if (entry.path.endsWith(".onnx.json", ignoreCase = true)) {
                entry.path == primaryJsonName
            } else {
                true
            }
        }
    }

    private data class HfTreeEntry(val path: String, val size: Long)

    private fun fetchHfTree(owner: String, repo: String, branch: String): List<HfTreeEntry>? {
        val url = "https://huggingface.co/api/models/$owner/$repo/tree/$branch?recursive=true"
        val req = Request.Builder().url(url).header("User-Agent", "LocalTTS-Android").build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val body = resp.body?.string() ?: return null
            val array = json.parseToJsonElement(body).jsonArray
            return array.mapNotNull { el ->
                val obj = el.jsonObject
                if (obj["type"]?.jsonPrimitive?.content != "file") return@mapNotNull null
                val p = obj["path"]?.jsonPrimitive?.content ?: return@mapNotNull null
                val sz = obj["size"]?.jsonPrimitive?.longOrNull ?: 0L
                HfTreeEntry(p, sz)
            }
        }
    }

    private fun resolveGitHubRepo(path: String): ResolvedModelPackage {
        val segments = path.split('/').filter { it.isNotBlank() }
        if (segments.size < 2) {
            error("Liên kết GitHub cần có dạng github.com/<tác_giả>/<tên_kho>")
        }
        val owner = segments[0]
        val repo = segments[1]

        // 1. Check Releases first (e.g. github.com/owner/repo or /releases/tag/<tag>)
        val tagFilter = if (segments.size >= 5 && segments[2] == "releases" && segments[3] == "tag") {
            segments[4]
        } else null

        val releasesUrl = if (tagFilter != null) {
            "https://api.github.com/repos/$owner/$repo/releases/tags/$tagFilter"
        } else {
            "https://api.github.com/repos/$owner/$repo/releases?per_page=10"
        }

        val req = Request.Builder()
            .url(releasesUrl)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "LocalTTS-Android")
            .build()

        client.newCall(req).execute().use { resp ->
            if (resp.isSuccessful) {
                val body = resp.body?.string().orEmpty()
                val releaseObjs = if (tagFilter != null) {
                    listOf(json.parseToJsonElement(body).jsonObject)
                } else {
                    json.parseToJsonElement(body).jsonArray.map { it.jsonObject }
                }

                val assets = releaseObjs.flatMap { rel ->
                    rel["assets"]?.jsonArray?.map { it.jsonObject }.orEmpty()
                }.filter { asset ->
                    val name = asset["name"]?.jsonPrimitive?.content.orEmpty()
                    isArchiveUrl(name)
                }

                if (assets.isNotEmpty()) {
                    val picked = assets.firstOrNull {
                        val n = it["name"]?.jsonPrimitive?.content.orEmpty().lowercase()
                        n.contains("vi_vn") || n.contains("viet") || n.contains("piper")
                    } ?: assets.first()

                    val assetName = picked["name"]?.jsonPrimitive?.content ?: "$repo.tar.bz2"
                    val dlUrl = picked["browser_download_url"]?.jsonPrimitive?.content
                        ?: error("Không tìm thấy đường dẫn tải trong GitHub Release")
                    return ResolvedModelPackage.DirectArchive(
                        url = dlUrl,
                        archiveName = assetName,
                        suggestedName = assetName.substringBefore(".tar").substringBefore(".zip")
                    )
                }
            }
        }

        // 2. Fall back to GitHub repository file tree
        val treeUrl = "https://api.github.com/repos/$owner/$repo/git/trees/HEAD?recursive=1"
        val treeReq = Request.Builder()
            .url(treeUrl)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "LocalTTS-Android")
            .build()

        client.newCall(treeReq).execute().use { resp ->
            if (!resp.isSuccessful) {
                error("Không tìm thấy gói model trong kho GitHub ($owner/$repo). Hãy dán trực tiếp link file .tar.bz2 hoặc .zip từ mục Releases.")
            }
            val body = resp.body?.string().orEmpty()
            val tree = json.parseToJsonElement(body).jsonObject["tree"]?.jsonArray.orEmpty()
            val blobs = tree.mapNotNull { el ->
                val obj = el.jsonObject
                if (obj["type"]?.jsonPrimitive?.content != "blob") return@mapNotNull null
                val p = obj["path"]?.jsonPrimitive?.content ?: return@mapNotNull null
                val sz = obj["size"]?.jsonPrimitive?.longOrNull ?: 0L
                HfTreeEntry(p, sz)
            }

            val needed = selectRequiredModelFiles(blobs)
            val hasOnnx = needed.any { it.path.endsWith(".onnx", ignoreCase = true) }
            val hasTokensOrJson = needed.any {
                it.path.endsWith("tokens.txt") ||
                    it.path.endsWith(".onnx.json", ignoreCase = true) ||
                    it.path.endsWith("config.json", ignoreCase = true)
            }

            if (!hasOnnx || !hasTokensOrJson) {
                error("Kho GitHub chưa có tệp *.onnx và tokens.txt / *.onnx.json hợp lệ. Hãy dán trực tiếp link tải .tar.bz2 trong GitHub Releases.")
            }

            return ResolvedModelPackage.MultiFileList(
                files = needed.map { entry ->
                    RemoteModelFile(
                        relativePath = entry.path,
                        downloadUrl = "https://raw.githubusercontent.com/$owner/$repo/HEAD/${entry.path}",
                        sizeBytes = entry.size
                    )
                },
                suggestedName = repo
            )
        }
    }
}
