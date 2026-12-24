package com.example.data.api

/**
 * Pure Kotlin parser for GitHub Actions `workflow_dispatch` inputs inside a workflow YAML file.
 * Supports: string, boolean, choice (with options list), environment/number treated as string.
 */
data class WorkflowDispatchInput(
    val name: String,
    val description: String = "",
    val required: Boolean = false,
    val defaultValue: String = "",
    val type: String = "string", // string, boolean, choice, number
    val options: List<String> = emptyList()
)

data class ParsedWorkflowDispatch(
    val hasDispatch: Boolean,
    val inputs: List<WorkflowDispatchInput>
)

object WorkflowYamlParser {

    fun parseDispatchInputs(yaml: String): ParsedWorkflowDispatch {
        if (yaml.isBlank()) return ParsedWorkflowDispatch(false, emptyList())
        val lines = yaml.replace("\r\n", "\n").split('\n')

        var inOnBlock = false
        var onIndent = -1
        var hasDispatch = false
        var inDispatchBlock = false
        var dispatchIndent = -1
        var inInputsBlock = false
        var inputsIndent = -1

        var currentInputName: String? = null
        var currentInputIndent = -1
        var currentDesc = ""
        var currentRequired = false
        var currentDefault = ""
        var currentType = "string"
        val currentOptions = mutableListOf<String>()
        var inOptionsList = false
        var optionsIndent = -1

        val results = mutableListOf<WorkflowDispatchInput>()

        fun flushCurrent() {
            val name = currentInputName ?: return
            results.add(
                WorkflowDispatchInput(
                    name = name,
                    description = currentDesc.trim(),
                    required = currentRequired,
                    defaultValue = currentDefault.trim(),
                    type = currentType.trim().lowercase().ifBlank { "string" },
                    options = currentOptions.toList()
                )
            )
            currentInputName = null
            currentInputIndent = -1
            currentDesc = ""
            currentRequired = false
            currentDefault = ""
            currentType = "string"
            currentOptions.clear()
            inOptionsList = false
            optionsIndent = -1
        }

        for (rawLine in lines) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue
            val indent = rawLine.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)

            // Inline syntax: on: workflow_dispatch or on: [push, workflow_dispatch]
            if (indent == 0 && Regex("""^on:\s*.*workflow_dispatch""").containsMatchIn(trimmed)) {
                hasDispatch = true
                continue
            }

            if (indent == 0 && trimmed.startsWith("on:")) {
                inOnBlock = true
                onIndent = indent
                inDispatchBlock = false
                inInputsBlock = false
                continue
            } else if (indent == 0 && !trimmed.startsWith("-")) {
                flushCurrent()
                if (inOnBlock) break
                continue
            }

            if (!inOnBlock) continue

            if (!inDispatchBlock) {
                if (indent > onIndent && Regex("""^workflow_dispatch\s*:""").containsMatchIn(trimmed)) {
                    hasDispatch = true
                    inDispatchBlock = true
                    dispatchIndent = indent
                }
                continue
            }

            // Leaving workflow_dispatch block
            if (indent <= dispatchIndent) {
                flushCurrent()
                inDispatchBlock = false
                inInputsBlock = false
                continue
            }

            if (!inInputsBlock) {
                if (Regex("""^inputs\s*:""").containsMatchIn(trimmed)) {
                    inInputsBlock = true
                    inputsIndent = indent
                }
                continue
            }

            // Leaving inputs block
            if (indent <= inputsIndent) {
                flushCurrent()
                inInputsBlock = false
                continue
            }

            // Option list item under options:
            if (inOptionsList && indent > optionsIndent && trimmed.startsWith("-")) {
                val opt = trimmed.removePrefix("-").trim().unquoteYaml()
                if (opt.isNotEmpty()) currentOptions.add(opt)
                continue
            } else if (inOptionsList && indent <= optionsIndent) {
                inOptionsList = false
            }

            // Detect new input key directly under inputs:
            if (currentInputName == null || indent == currentInputIndent) {
                val match = Regex("""^([A-Za-z0-9_.\-]+)\s*:\s*$""").find(trimmed)
                if (match != null) {
                    flushCurrent()
                    currentInputName = match.groupValues[1]
                    currentInputIndent = indent
                    continue
                }
            }

            // Properties inside current input
            if (currentInputName != null && indent > currentInputIndent) {
                val kv = trimmed.split(':', limit = 2)
                if (kv.size == 2) {
                    val key = kv[0].trim().lowercase()
                    val value = kv[1].trim().stripInlineComment().unquoteYaml()
                    when (key) {
                        "description" -> currentDesc = value
                        "required" -> currentRequired = value.equals("true", ignoreCase = true)
                        "default" -> currentDefault = value
                        "type" -> currentType = value
                        "options" -> {
                            inOptionsList = true
                            optionsIndent = indent
                            if (value.startsWith("[") && value.endsWith("]")) {
                                value.removePrefix("[").removeSuffix("]")
                                    .split(',')
                                    .map { it.trim().unquoteYaml() }
                                    .filter { it.isNotEmpty() }
                                    .forEach { currentOptions.add(it) }
                                inOptionsList = false
                            }
                        }
                    }
                }
            }
        }

        flushCurrent()
        return ParsedWorkflowDispatch(hasDispatch = hasDispatch, inputs = results)
    }

    private fun String.unquoteYaml(): String {
        val t = trim()
        return if ((t.startsWith("\"") && t.endsWith("\"")) || (t.startsWith("'") && t.endsWith("'"))) {
            t.substring(1, t.length - 1)
        } else t
    }

    private fun String.stripInlineComment(): String {
        var inSingle = false
        var inDouble = false
        for (i in indices) {
            when (this[i]) {
                '\'' -> if (!inDouble) inSingle = !inSingle
                '"' -> if (!inSingle) inDouble = !inDouble
                '#' -> if (!inSingle && !inDouble && (i == 0 || this[i - 1].isWhitespace())) {
                    return substring(0, i).trim()
                }
            }
        }
        return this
    }
}
