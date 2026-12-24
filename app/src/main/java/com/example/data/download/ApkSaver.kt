package com.example.data.download

import android.content.ContentResolver
import android.content.ContentValues
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import java.io.File
import java.io.FileInputStream
import java.io.OutputStream

const val APK_MIME_TYPE = "application/vnd.android.package-archive"

data class SavedApkResult(
    val uri: Uri,
    val displayName: String,
    val sizeBytes: Long,
    val locationLabel: String
)

/**
 * Abstraction around MediaStore writes so IS_PENDING lifecycle and failure cleanup
 * can be verified cleanly in JVM/Robolectric tests.
 */
interface MediaStoreApkWriter {
    fun insertPending(displayName: String, mimeType: String, relativePath: String): Uri?
    fun openOutputStream(uri: Uri): OutputStream?
    fun markComplete(uri: Uri): Int
    fun delete(uri: Uri): Int
}

class AndroidMediaStoreApkWriter(
    private val contentResolver: ContentResolver
) : MediaStoreApkWriter {

    @RequiresApi(Build.VERSION_CODES.Q)
    override fun insertPending(displayName: String, mimeType: String, relativePath: String): Uri? {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, displayName)
            put(MediaStore.Downloads.MIME_TYPE, mimeType)
            put(MediaStore.Downloads.RELATIVE_PATH, relativePath)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        return contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
    }

    override fun openOutputStream(uri: Uri): OutputStream? = contentResolver.openOutputStream(uri)

    @RequiresApi(Build.VERSION_CODES.Q)
    override fun markComplete(uri: Uri): Int {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.IS_PENDING, 0)
        }
        return contentResolver.update(uri, values, null, null)
    }

    override fun delete(uri: Uri): Int = contentResolver.delete(uri, null, null)
}

object ApkSaver {
    val DOWNLOADS_RELATIVE_PATH: String = "${Environment.DIRECTORY_DOWNLOADS}/"

    /**
     * Saves [sourceApk] to MediaStore.Downloads with IS_PENDING=1 during copy,
     * switches to IS_PENDING=0 on success, and strictly deletes the pending row on any failure.
     */
    fun saveToMediaStoreDownloads(
        sourceApk: File,
        displayName: String,
        writer: MediaStoreApkWriter,
        onErrorDeleteRow: Boolean = true,
        isCancelled: () -> Boolean = { false }
    ): Result<SavedApkResult> {
        val pendingUri = writer.insertPending(
            displayName = displayName,
            mimeType = APK_MIME_TYPE,
            relativePath = DOWNLOADS_RELATIVE_PATH
        ) ?: return Result.failure(IllegalStateException("Could not create MediaStore entry in Downloads."))

        return try {
            val out = writer.openOutputStream(pendingUri)
                ?: throw IllegalStateException("Could not open output stream for Downloads entry.")

            var totalWritten = 0L
            out.buffered().use { dest ->
                FileInputStream(sourceApk).buffered().use { src ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        if (isCancelled()) {
                            throw IllegalStateException("Save cancelled by user.")
                        }
                        val read = src.read(buffer)
                        if (read == -1) break
                        dest.write(buffer, 0, read)
                        totalWritten += read
                    }
                }
                dest.flush()
            }

            if (totalWritten <= 0L) {
                throw IllegalStateException("APK file written to Downloads was empty.")
            }

            writer.markComplete(pendingUri)
            Result.success(
                SavedApkResult(
                    uri = pendingUri,
                    displayName = displayName,
                    sizeBytes = totalWritten,
                    locationLabel = "Downloads/$displayName"
                )
            )
        } catch (t: Throwable) {
            if (onErrorDeleteRow) {
                runCatching { writer.delete(pendingUri) }
            }
            Result.failure(t)
        }
    }

    /**
     * Writes [sourceApk] into a user-selected SAF URI (used on API 24–28).
     */
    fun saveToSafUri(
        sourceApk: File,
        destinationUri: Uri,
        contentResolver: ContentResolver,
        displayName: String
    ): Result<SavedApkResult> {
        return try {
            val out = contentResolver.openOutputStream(destinationUri)
                ?: return Result.failure(IllegalStateException("Cannot open selected destination URI."))
            var written = 0L
            out.buffered().use { dest ->
                FileInputStream(sourceApk).buffered().use { src ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val read = src.read(buffer)
                        if (read == -1) break
                        dest.write(buffer, 0, read)
                        written += read
                    }
                }
                dest.flush()
            }
            Result.success(
                SavedApkResult(
                    uri = destinationUri,
                    displayName = displayName,
                    sizeBytes = written,
                    locationLabel = displayName
                )
            )
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }
}
