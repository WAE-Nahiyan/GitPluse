package com.example

import com.example.data.api.ArtifactDto
import com.example.data.repository.ArtifactExpiryFilter
import com.example.data.repository.GitHubRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Base64

class ArtifactLogicTest {

    private val now = GitHubRepository.parseIsoTimestampMillis("2026-12-20T00:00:00Z")!!

    private val sampleArtifacts = listOf(
        ArtifactDto(id = 1, name = "app-debug-apk", sizeInBytes = 5_000_000, expired = false, createdAt = "2026-12-19T00:00:00Z"),
        ArtifactDto(id = 2, name = "app-release-apk", sizeInBytes = 12_000_000, expired = false, createdAt = "2026-12-01T00:00:00Z"),
        ArtifactDto(id = 3, name = "lint-report", sizeInBytes = 1024, expired = true, createdAt = "2026-11-01T00:00:00Z")
    )

    @Test
    fun `filter artifacts by query expiry and age`() {
        val byQuery = GitHubRepository.filterArtifacts(sampleArtifacts, "debug", ArtifactExpiryFilter.ALL, null, now)
        assertEquals(listOf(1L), byQuery.map { it.id })

        val activeOnly = GitHubRepository.filterArtifacts(sampleArtifacts, "", ArtifactExpiryFilter.ACTIVE, null, now)
        assertEquals(listOf(1L, 2L), activeOnly.map { it.id })

        val expiredOnly = GitHubRepository.filterArtifacts(sampleArtifacts, "", ArtifactExpiryFilter.EXPIRED, null, now)
        assertEquals(listOf(3L), expiredOnly.map { it.id })

        val olderThan14 = GitHubRepository.filterArtifacts(sampleArtifacts, "", ArtifactExpiryFilter.ALL, 14, now)
        assertEquals(listOf(2L, 3L), olderThan14.map { it.id })
    }

    @Test
    fun `format bytes produces readable units`() {
        assertEquals("0 B", GitHubRepository.formatBytes(0))
        assertEquals("512 B", GitHubRepository.formatBytes(512))
        assertEquals("1 KB", GitHubRepository.formatBytes(1024))
        assertEquals("2.5 MB", GitHubRepository.formatBytes((2.5 * 1024 * 1024).toLong()))
    }

    @Test
    fun `parse owner repo accepts shorthand and urls`() {
        assertEquals("octocat" to "hello-world", GitHubRepository.parseOwnerRepo("octocat/hello-world"))
        assertEquals("octocat" to "hello-world", GitHubRepository.parseOwnerRepo("https://github.com/octocat/hello-world.git"))
        assertNull(GitHubRepository.parseOwnerRepo("invalid-repo-name"))
    }

    @Test
    fun `build create and delete file requests`() {
        val putReq = GitHubRepository.buildCreateOrUpdateFileRequest(
            textContent = "hello gitdeck",
            commitMessage = "Add note",
            sha = null,
            branch = "main",
            encoder = { Base64.getEncoder().encodeToString(it) }
        )
        assertEquals("Add note", putReq.message)
        assertEquals("aGVsbG8gZ2l0ZGVjaw==", putReq.content)
        assertEquals("main", putReq.branch)
        assertNull(putReq.sha)

        val delReq = GitHubRepository.buildDeleteFileRequest("Remove note", "deadbeef", "main")
        assertEquals("Remove note", delReq.message)
        assertEquals("deadbeef", delReq.sha)
        assertEquals("main", delReq.branch)
    }
}
