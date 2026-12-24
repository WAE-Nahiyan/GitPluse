package com.example

import android.net.Uri
import com.example.data.download.APK_MIME_TYPE
import com.example.data.download.ApkSaver
import com.example.data.download.MediaStoreApkWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MediaStoreCleanupTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `successful save marks pending row complete`() {
        val apk = tempFolder.newFile("app-debug.apk").apply { writeBytes(ByteArray(256) { 7 }) }
        val fakeUri = Uri.parse("content://media/external/downloads/101")
        val buffer = ByteArrayOutputStream()
        var markedComplete = false
        var deleted = false

        val writer = object : MediaStoreApkWriter {
            override fun insertPending(displayName: String, mimeType: String, relativePath: String): Uri {
                assertEquals("app-debug.apk", displayName)
                assertEquals(APK_MIME_TYPE, mimeType)
                return fakeUri
            }
            override fun openOutputStream(uri: Uri): OutputStream = buffer
            override fun markComplete(uri: Uri): Int {
                markedComplete = true
                return 1
            }
            override fun delete(uri: Uri): Int {
                deleted = true
                return 1
            }
        }

        val result = ApkSaver.saveToMediaStoreDownloads(apk, "app-debug.apk", writer)
        assertTrue(result.isSuccess)
        assertTrue(markedComplete)
        assertFalse(deleted)
        assertEquals(256, buffer.size())
    }

    @Test
    fun `stream failure strictly deletes pending row`() {
        val apk = tempFolder.newFile("broken.apk").apply { writeBytes(ByteArray(128) { 3 }) }
        val fakeUri = Uri.parse("content://media/external/downloads/202")
        var markedComplete = false
        var deletedUri: Uri? = null

        val writer = object : MediaStoreApkWriter {
            override fun insertPending(displayName: String, mimeType: String, relativePath: String): Uri = fakeUri
            override fun openOutputStream(uri: Uri): OutputStream = object : OutputStream() {
                override fun write(b: Int) {
                    throw IOException("Disk full")
                }
            }
            override fun markComplete(uri: Uri): Int {
                markedComplete = true
                return 1
            }
            override fun delete(uri: Uri): Int {
                deletedUri = uri
                return 1
            }
        }

        val result = ApkSaver.saveToMediaStoreDownloads(apk, "broken.apk", writer)
        assertTrue(result.isFailure)
        assertFalse(markedComplete)
        assertEquals(fakeUri, deletedUri)
    }

    @Test
    fun `cancelling mid copy deletes pending row`() {
        val apk = tempFolder.newFile("cancel.apk").apply { writeBytes(ByteArray(32768) { 4 }) }
        val fakeUri = Uri.parse("content://media/external/downloads/303")
        var markedComplete = false
        var deletedUri: Uri? = null
        var calls = 0

        val writer = object : MediaStoreApkWriter {
            override fun insertPending(displayName: String, mimeType: String, relativePath: String): Uri = fakeUri
            override fun openOutputStream(uri: Uri): OutputStream = ByteArrayOutputStream()
            override fun markComplete(uri: Uri): Int {
                markedComplete = true
                return 1
            }
            override fun delete(uri: Uri): Int {
                deletedUri = uri
                return 1
            }
        }

        val result = ApkSaver.saveToMediaStoreDownloads(
            sourceApk = apk,
            displayName = "cancel.apk",
            writer = writer,
            isCancelled = { (++calls) >= 2 }
        )
        assertTrue(result.isFailure)
        assertFalse(markedComplete)
        assertEquals(fakeUri, deletedUri)
    }
}
