package com.example

import com.example.data.api.ArtifactsResponseDto
import com.example.data.api.ContentItemDto
import com.example.data.api.GitHubApiClient
import com.example.data.api.JobsResponseDto
import com.example.data.api.RepoDto
import com.example.data.api.WorkflowRunsResponseDto
import com.example.data.api.WorkflowsResponseDto
import com.example.data.security.TokenRedactor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GitHubApiParsingTest {

    private val moshi = GitHubApiClient.createMoshi()

    @Test
    fun `parse repo dto accurately`() {
        val json = """
            {
              "id": 42,
              "name": "gitdeck",
              "full_name": "octocat/gitdeck",
              "owner": { "login": "octocat", "avatar_url": "https://example.com/a.png" },
              "private": true,
              "description": "Mobile CI companion",
              "default_branch": "main",
              "language": "Kotlin",
              "stargazers_count": 128
            }
        """.trimIndent()
        val repo = moshi.adapter(RepoDto::class.java).fromJson(json)!!
        assertEquals(42L, repo.id)
        assertEquals("octocat/gitdeck", repo.fullName)
        assertTrue(repo.private)
        assertEquals("Kotlin", repo.language)
        assertEquals(128, repo.stargazersCount)
    }

    @Test
    fun `parse workflow runs and jobs responses`() {
        val runsJson = """
            {
              "total_count": 1,
              "workflow_runs": [{
                "id": 1001,
                "name": "Android CI",
                "display_title": "Build APK",
                "head_branch": "main",
                "run_number": 77,
                "status": "completed",
                "conclusion": "success",
                "actor": { "login": "dev" }
              }]
            }
        """.trimIndent()
        val runs = moshi.adapter(WorkflowRunsResponseDto::class.java).fromJson(runsJson)!!
        assertEquals(1, runs.workflowRuns.size)
        assertEquals("success", runs.workflowRuns[0].conclusion)
        assertEquals("dev", runs.workflowRuns[0].actor?.login)

        val jobsJson = """
            {
              "total_count": 1,
              "jobs": [{
                "id": 500,
                "run_id": 1001,
                "name": "build-debug",
                "status": "completed",
                "conclusion": "success",
                "steps": [{ "name": "Assemble", "status": "completed", "conclusion": "success", "number": 1 }]
              }]
            }
        """.trimIndent()
        val jobs = moshi.adapter(JobsResponseDto::class.java).fromJson(jobsJson)!!
        assertEquals("build-debug", jobs.jobs[0].name)
        assertEquals("Assemble", jobs.jobs[0].steps[0].name)
    }

    @Test
    fun `parse artifacts contents and workflows`() {
        val artifactsJson = """
            {
              "total_count": 1,
              "artifacts": [{
                "id": 888,
                "name": "app-debug-apk",
                "size_in_bytes": 12582912,
                "expired": false,
                "created_at": "2026-12-01T10:00:00Z",
                "workflow_run": { "id": 1001, "head_branch": "main" }
              }]
            }
        """.trimIndent()
        val artifacts = moshi.adapter(ArtifactsResponseDto::class.java).fromJson(artifactsJson)!!
        assertEquals(12582912L, artifacts.artifacts[0].sizeInBytes)

        val contentJson = """
            { "name": "README.md", "path": "README.md", "sha": "abc123", "size": 55, "type": "file" }
        """.trimIndent()
        val content = moshi.adapter(ContentItemDto::class.java).fromJson(contentJson)!!
        assertEquals("abc123", content.sha)

        val wfJson = """
            { "total_count": 1, "workflows": [{ "id": 9, "name": "CI", "path": ".github/workflows/ci.yml", "state": "active" }] }
        """.trimIndent()
        val wfs = moshi.adapter(WorkflowsResponseDto::class.java).fromJson(wfJson)!!
        assertEquals("CI", wfs.workflows[0].name)
    }

    @Test
    fun `link header detects next page correctly`() {
        val withNext = """<https://api.github.com/user/repos?page=2>; rel="next", <https://api.github.com/user/repos?page=5>; rel="last""""
        val lastOnly = """<https://api.github.com/user/repos?page=1>; rel="prev""""
        assertTrue(GitHubApiClient.hasNextPage(withNext))
        assertFalse(GitHubApiClient.hasNextPage(lastOnly))
        assertFalse(GitHubApiClient.hasNextPage(null))
    }

    @Test
    fun `token redactor masks secrets in messages`() {
        val sample = "ghp_1234567890abcdefghijklmnop"
        TokenRedactor.setActiveToken(sample)
        val redacted = TokenRedactor.redact("Failed request using $sample and Bearer secretTokenValue9999")
        assertFalse(redacted.contains(sample))
        assertFalse(redacted.contains("secretTokenValue9999"))
        assertTrue(redacted.contains("[REDACTED]"))
        TokenRedactor.setActiveToken(null)
    }
}
