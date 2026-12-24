package com.example.data.download

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipInputStream

data class ExtractedApk(
    val file: File,
    val fileName: String,
    val sizeBytes: Long,
    val relativePath: String
)

sealed class ZipExtractResult {
    data class Success(val apks: List<ExtractedApk>) : ZipExtractResult()
    data class NoApkFound(val extractedEntryCount: Int) : ZipExtractResult()
    data class Failure(val reason: String, val isSecurityRejection: Boolean = false) : ZipExtractResult()
}

/**
 * Safely extracts a ZIP archive into [stagingDir] and discovers all .apk files recursively.
 * Enforces:
 * - Zip-slip protection (rejects '..', leading '/', '\', drive letters, and canonical path escape)
 * - Entry count cap (zip-bomb guard)
 * - Total extracted bytes cap (zip-bomb guard)
 * - Always cleans up on security rejection or failure
 */
object ZipApkExtractor {
    const val DEFAULT_MAX_ENTRIES = 250
    const val DEFAULT_MAX_TOTAL_BYTES = 600L * 1024L * 1024L // 600 MB

    fun isSafeEntryName(entryName: String): Boolean {
        if (entryName.isBlank()) return false
        if (entryName.contains('\\')) return false
        if (entryName.startsWith("/") || entryName.contains("\u0000")) return false
        if (Regex("^[A-Za-z]:").containsMatchIn(entryName)) return false
        val segments = entryName.split('/')
        if (segments.any { it == ".." }) return false
        return true
    }

    fun extractAndFindApks(
        zipFile: File,
        stagingDir: File,
        maxEntries: Int = DEFAULT_MAX_ENTRIES,
        maxTotalBytes: Long = DEFAULT_MAX_TOTAL_BYTES,
        isCancelled: () -> Boolean = { false }
    ): ZipExtractResult {
        if (!zipFile.exists() || zipFile.length() == 0L) {
            return ZipExtractResult.Failure("Downloaded artifact archive is empty or missing.")
        }

        if (stagingDir.exists()) {
            stagingDir.deleteRecursively()
        }
        if (!stagingDir.mkdirs()) {
            return ZipExtractResult.Failure("Unable to create extraction staging directory.")
        }

        val canonicalStagingRoot = stagingDir.canonicalFile
        val canonicalPrefix = canonicalStagingRoot.path.let {
            if (it.endsWith(File.separator)) it else it + File.separator
        }

        var entryCount = 0
        var totalBytesWritten = 0L
        val buffer = ByteArray(16 * 1024)
        val discoveredApks = mutableListOf<ExtractedApk>()

        return try {
            ZipInputStream(FileInputStream(zipFile).buffered()).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    if (isCancelled()) {
                        stagingDir.deleteRecursively()
                        return ZipExtractResult.Failure("Extraction cancelled.")
                    }

                    entryCount++
                    if (entryCount > maxEntries) {
                        stagingDir.deleteRecursively()
                        return ZipExtractResult.Failure(
                            "Archive exceeds maximum entry count ($maxEntries). Aborted for safety.",
                            isSecurityRejection = true
                        )
                    }

                    val name = entry.name
                    if (!isSafeEntryName(name)) {
                        stagingDir.deleteRecursively()
                        return ZipExtractResult.Failure(
                            "Unsafe archive entry path rejected: $name",
                            isSecurityRejection = true
                        )
                    }

                    val targetFile = File(canonicalStagingRoot, name).canonicalFile
                    if (targetFile.path != canonicalStagingRoot.path && !targetFile.path.startsWith(canonicalPrefix)) {
                        stagingDir.deleteRecursively()
                        return ZipExtractResult.Failure(
                            "Archive entry attempted path traversal outside staging directory.",
                            isSecurityRejection = true
                        )
                    }

                    if (entry.isDirectory) {
                        targetFile.mkdirs()
                    } else {
                        targetFile.parentFile?.mkdirs()
                        var entryBytes = 0L
                        FileOutputStream(targetFile).buffered().use { out ->
                            while (true) {
                                if (isCancelled()) {
                                    stagingDir.deleteRecursively()
                                    return ZipExtractResult.Failure("Extraction cancelled.")
                                }
                                val read = zis.read(buffer)
                                if (read == -1) break
                                entryBytes += read
                                totalBytesWritten += read
                                if (totalBytesWritten > maxTotalBytes) {
                                    stagingDir.deleteRecursively()
                                    return ZipExtractResult.Failure(
                                        "Extracted archive exceeds safety limit (${maxTotalBytes / (1024 * 1024)} MB).",
                                        isSecurityRejection = true
                                    )
                                }
                                out.write(buffer, 0, read)
                            }
                        }

                        if (targetFile.extension.equals("apk", ignoreCase = true)) {
                            val rel = targetFile.path.removePrefix(canonicalPrefix)
                            discoveredApks.add(
                                ExtractedApk(
                                    file = targetFile,
                                    fileName = targetFile.name,
                                    sizeBytes = entryBytes,
                                    relativePath = rel
                                )
                            )
                        }
                    }

                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }

            if (discoveredApks.isEmpty()) {
                stagingDir.deleteRecursively()
                ZipExtractResult.NoApkFound(entryCount)
            } else {
                ZipExtractResult.Success(discoveredApks.sortedByDescending { it.sizeBytes })
            }
        } catch (t: Throwable) {
            stagingDir.deleteRecursively()
            ZipExtractResult.Failure("Failed to extract archive: ${t.message ?: "corrupt ZIP"}")
        }
    }

    /**
     * Generates a safe filename for saving into Downloads.
     */
    fun sanitizeApkFileName(rawName: String, fallbackArtifactName: String): String {
        val candidate = rawName.substringAfterLast('/').substringAfterLast('\\')
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .trim('_', '.')
        val base = if (candidate.isNotBlank()) candidate else fallbackArtifactName.replace(Regex("[^A-Za-z0-9._-]"), "_")
        return if (base.lowercase().endsWith(".apk")) base else "$base.apk"
    }
}
