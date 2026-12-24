package com.example

import com.example.data.download.ZipApkExtractor
import com.example.data.download.ZipExtractResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ZipApkExtractorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun createZip(entries: Map<String, ByteArray>): File {
        val zipFile = tempFolder.newFile("artifact_${System.nanoTime()}.zip")
        ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
            entries.forEach { (name, bytes) ->
                zos.putNextEntry(ZipEntry(name))
                zos.write(bytes)
                zos.closeEntry()
            }
        }
        return zipFile
    }

    @Test
    fun `finds nested apk inside subdirectories`() {
        val zip = createZip(
            mapOf(
                "build/outputs/apk/debug/app-debug.apk" to ByteArray(2048) { 1 },
                "build/outputs/metadata.json" to "{}".toByteArray()
            )
        )
        val staging = File(tempFolder.root, "stage_nested")
        val result = ZipApkExtractor.extractAndFindApks(zip, staging)
        assertTrue(result is ZipExtractResult.Success)
        val apks = (result as ZipExtractResult.Success).apks
        assertEquals(1, apks.size)
        assertEquals("app-debug.apk", apks[0].fileName)
        assertEquals(2048L, apks[0].sizeBytes)
    }

    @Test
    fun `multiple apks are returned sorted largest first`() {
        val zip = createZip(
            mapOf(
                "small.apk" to ByteArray(100) { 2 },
                "large.apk" to ByteArray(4096) { 3 }
            )
        )
        val staging = File(tempFolder.root, "stage_multi")
        val result = ZipApkExtractor.extractAndFindApks(zip, staging)
        assertTrue(result is ZipExtractResult.Success)
        val apks = (result as ZipExtractResult.Success).apks
        assertEquals(listOf("large.apk", "small.apk"), apks.map { it.fileName })
    }

    @Test
    fun `no apk found returns NoApkFound and cleans staging dir`() {
        val zip = createZip(mapOf("reports/lint.html" to "<html/>".toByteArray()))
        val staging = File(tempFolder.root, "stage_no_apk")
        val result = ZipApkExtractor.extractAndFindApks(zip, staging)
        assertTrue(result is ZipExtractResult.NoApkFound)
        assertFalse(staging.exists())
    }

    @Test
    fun `zip slip entries are rejected and staging dir cleaned`() {
        val badNames = listOf("../escape.apk", "/etc/passwd.apk", "dir\\..\\bad.apk", "C:/evil.apk")
        badNames.forEach { badName ->
            assertFalse("Expected unsafe name rejected: $badName", ZipApkExtractor.isSafeEntryName(badName))
        }
        val zip = createZip(mapOf("../evil.apk" to ByteArray(64) { 9 }))
        val staging = File(tempFolder.root, "stage_slip")
        val result = ZipApkExtractor.extractAndFindApks(zip, staging)
        assertTrue(result is ZipExtractResult.Failure)
        assertTrue((result as ZipExtractResult.Failure).isSecurityRejection)
        assertFalse(staging.exists())
    }

    @Test
    fun `entry count cap blocks excessive entries`() {
        val entries = (1..10).associate { "file_$it.txt" to "x".toByteArray() }
        val zip = createZip(entries)
        val staging = File(tempFolder.root, "stage_bomb")
        val result = ZipApkExtractor.extractAndFindApks(zip, staging, maxEntries = 5)
        assertTrue(result is ZipExtractResult.Failure)
        assertTrue((result as ZipExtractResult.Failure).isSecurityRejection)
        assertFalse(staging.exists())
    }

    @Test
    fun `cancellation stops extraction and deletes staging dir`() {
        val zip = createZip(mapOf("app.apk" to ByteArray(1024) { 5 }))
        val staging = File(tempFolder.root, "stage_cancel")
        val result = ZipApkExtractor.extractAndFindApks(zip, staging, isCancelled = { true })
        assertTrue(result is ZipExtractResult.Failure)
        assertFalse(staging.exists())
    }
}
