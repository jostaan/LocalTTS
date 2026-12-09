package com.example.localtts.models

import org.apache.commons.compress.archivers.ArchiveEntry
import org.apache.commons.compress.archivers.ArchiveInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.archivers.zip.ZipArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream

object ArchiveExtractor {
    fun extract(inputStream: InputStream, fileName: String, destDir: File) {
        destDir.mkdirs()
        val destCanonical = destDir.canonicalPath.trimEnd('/') + "/"
        val lower = fileName.lowercase()

        BufferedInputStream(inputStream, 64 * 1024).use { buffered ->
            val archiveStream: ArchiveInputStream<out ArchiveEntry> = when {
                lower.endsWith(".tar.bz2") || lower.endsWith(".tbz2") ->
                    TarArchiveInputStream(BZip2CompressorInputStream(buffered, true))
                lower.endsWith(".tar.gz") || lower.endsWith(".tgz") ->
                    TarArchiveInputStream(GzipCompressorInputStream(buffered))
                lower.endsWith(".tar.xz") || lower.endsWith(".txz") ->
                    TarArchiveInputStream(XZCompressorInputStream(buffered))
                lower.endsWith(".tar") ->
                    TarArchiveInputStream(buffered)
                lower.endsWith(".zip") ->
                    ZipArchiveInputStream(buffered)
                else -> error("Định dạng tệp nén chưa được hỗ trợ: $fileName (hỗ trợ .tar.bz2, .tar.gz, .zip)")
            }

            archiveStream.use { ais ->
                var entry: ArchiveEntry? = ais.nextEntry
                while (entry != null) {
                    val outFile = File(destDir, entry.name)
                    if (!outFile.canonicalPath.startsWith(destCanonical)) {
                        throw SecurityException("Phát hiện đường dẫn không an toàn trong gói nén: ${entry.name}")
                    }
                    if (entry.isDirectory) {
                        outFile.mkdirs()
                    } else {
                        outFile.parentFile?.mkdirs()
                        outFile.outputStream().use { out ->
                            ais.copyTo(out, 64 * 1024)
                        }
                    }
                    entry = ais.nextEntry
                }
            }
        }
    }
}
