package com.example.localtts.models

import org.apache.commons.compress.archivers.ArchiveEntry
import org.apache.commons.compress.archivers.ArchiveInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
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
            buffered.mark(16)
            val header = ByteArray(6)
            val nRead = buffered.read(header)
            buffered.reset()

            val archiveStream: ArchiveInputStream<out ArchiveEntry> = when {
                isBzip2Magic(header, nRead) ->
                    TarArchiveInputStream(BZip2CompressorInputStream(buffered, true))
                isGzipMagic(header, nRead) ->
                    TarArchiveInputStream(GzipCompressorInputStream(buffered))
                isXzMagic(header, nRead) ->
                    TarArchiveInputStream(XZCompressorInputStream(buffered))
                isZipMagic(header, nRead) ->
                    ZipArchiveInputStream(buffered)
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
                else -> error("Định dạng tệp nén chưa được hỗ trợ: $fileName (hỗ trợ .tar.bz2, .tar.gz, .tar.xz, .zip)")
            }

            archiveStream.use { ais ->
                var entry: ArchiveEntry? = ais.nextEntry
                while (entry != null) {
                    if (entry is TarArchiveEntry && (entry.isSymbolicLink || entry.isLink)) {
                        entry = ais.nextEntry
                        continue
                    }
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

    private fun isBzip2Magic(h: ByteArray, n: Int): Boolean =
        n >= 3 && h[0] == 'B'.code.toByte() && h[1] == 'Z'.code.toByte() && h[2] == 'h'.code.toByte()

    private fun isGzipMagic(h: ByteArray, n: Int): Boolean =
        n >= 2 && h[0] == 0x1F.toByte() && h[1] == 0x8B.toByte()

    private fun isXzMagic(h: ByteArray, n: Int): Boolean =
        n >= 6 && h[0] == 0xFD.toByte() && h[1] == 0x37.toByte() &&
            h[2] == 0x7A.toByte() && h[3] == 0x58.toByte() &&
            h[4] == 0x5A.toByte() && h[5] == 0x00.toByte()

    private fun isZipMagic(h: ByteArray, n: Int): Boolean =
        n >= 4 && h[0] == 'P'.code.toByte() && h[1] == 'K'.code.toByte() &&
            ((h[2] == 0x03.toByte() && h[3] == 0x04.toByte()) ||
                (h[2] == 0x05.toByte() && h[3] == 0x06.toByte()))
}
