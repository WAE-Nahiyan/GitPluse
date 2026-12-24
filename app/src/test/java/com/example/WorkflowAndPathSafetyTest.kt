package com.example

import com.example.data.api.WorkflowYamlParser
import com.example.data.repository.GitHubRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkflowAndPathSafetyTest {

    @Test
    fun `parses workflow_dispatch string boolean and choice inputs from yaml`() {
        val yaml = """
            name: Release Build
            on:
              push:
                branches: [main]
              workflow_dispatch:
                inputs:
                  environment:
                    description: 'Target env'
                    required: true
                    default: staging
                    type: choice
                    options:
                      - staging
                      - production
                  upload_apk:
                    description: Upload APK artifact
                    type: boolean
                    default: true
                  notes:
                    description: Release notes
                    type: string
                    required: false
            jobs:
              build:
                runs-on: ubuntu-latest
        """.trimIndent()

        val parsed = WorkflowYamlParser.parseDispatchInputs(yaml)
        assertTrue(parsed.hasDispatch)
        assertEquals(3, parsed.inputs.size)

        val env = parsed.inputs[0]
        assertEquals("environment", env.name)
        assertEquals("choice", env.type)
        assertTrue(env.required)
        assertEquals("staging", env.defaultValue)
        assertEquals(listOf("staging", "production"), env.options)

        val upload = parsed.inputs[1]
        assertEquals("upload_apk", upload.name)
        assertEquals("boolean", upload.type)
        assertEquals("true", upload.defaultValue)

        val notes = parsed.inputs[2]
        assertEquals("notes", notes.name)
        assertEquals("string", notes.type)
        assertFalse(notes.required)
    }

    @Test
    fun `detects workflow without dispatch trigger`() {
        val yaml = """
            name: Push Only
            on:
              push:
                branches: [main]
        """.trimIndent()
        val parsed = WorkflowYamlParser.parseDispatchInputs(yaml)
        assertFalse(parsed.hasDispatch)
        assertTrue(parsed.inputs.isEmpty())
    }

    @Test
    fun `encodes github content paths segment by segment`() {
        assertEquals("", GitHubRepository.encodeGitHubPath("///"))
        assertEquals("docs/my%20file%20name.md", GitHubRepository.encodeGitHubPath("/docs/my file name.md/"))
        assertEquals("app/src/Main%23Test.kt", GitHubRepository.encodeGitHubPath("app/src/Main#Test.kt"))
    }

    @Test
    fun `extracts focused step log preview snippet`() {
        val fullLog = """
            2026-12-24T12:00:00Z ##[group]Run Checkout
            Checking out main...
            2026-12-24T12:00:01Z ##[endgroup]
            2026-12-24T12:00:02Z ##[group]Run Build APK
            > Task :app:assembleDebug
            BUILD SUCCESSFUL
            2026-12-24T12:00:30Z ##[endgroup]
            2026-12-24T12:00:31Z ##[group]Run Upload
            Done
        """.trimIndent()

        val slice = GitHubRepository.extractStepLogSlice(fullLog, "Build APK")
        assertTrue(slice.contains("assembleDebug"))
        assertTrue(slice.contains("BUILD SUCCESSFUL"))
        assertFalse(slice.contains("Checking out main"))
        assertFalse(slice.contains("Upload"))
    }

    @Test
    fun `formats deterministic durations and absolute dates`() {
        val start = "2026-12-24T12:00:00Z"
        val end = "2026-12-24T12:02:15Z"
        assertEquals("2m 15s", GitHubRepository.formatDuration(start, end))
        assertEquals("Dec 24, 2026", GitHubRepository.formatAbsoluteDate(start))
    }
}
