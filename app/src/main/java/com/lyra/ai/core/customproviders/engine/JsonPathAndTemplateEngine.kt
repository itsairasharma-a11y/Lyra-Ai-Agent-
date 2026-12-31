package com.lyra.ai.core.customproviders.engine

import com.lyra.ai.core.customproviders.model.GenerationParams
import com.lyra.ai.core.customproviders.model.UniversalTokenUsage
import com.lyra.ai.core.llm.LlmMessage
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.net.URLEncoder

/**
 * Safe, deterministic, zero-script JSON path extractor and request template renderer.
 * Supports dot notation, bracket indices (`choices[0].message.content`), optional `$.` prefix,
 * and `|` fallback alternatives (e.g. `choices[0].message.content|text|result`).
 */
object JsonPathExtractor {

    fun extractString(rawJson: String, expression: String): String? {
        if (rawJson.isBlank() || expression.isBlank()) return null
        val root = runCatching { JSONTokener(rawJson.trim()).nextValue() }.getOrNull() ?: return null
        return extractStringFromParsed(root, expression)
    }

    fun extractStringFromParsed(root: Any?, expression: String): String? {
        if (root == null || expression.isBlank()) return null
        val alternatives = expression.split('|').map { it.trim() }.filter { it.isNotEmpty() }
        for (path in alternatives) {
            val resolved = resolveSinglePath(root, path) ?: continue
            val asString = valueToText(resolved)
            if (asString != null && asString.isNotEmpty()) return asString
        }
        return null
    }

    fun extractJsonNode(root: Any?, expression: String): Any? {
        if (root == null || expression.isBlank()) return null
        val alternatives = expression.split('|').map { it.trim() }.filter { it.isNotEmpty() }
        for (path in alternatives) {
            val resolved = resolveSinglePath(root, path)
            if (resolved != null && resolved !== JSONObject.NULL) return resolved
        }
        return null
    }

    fun extractInt(root: Any?, expression: String): Int? {
        val node = extractJsonNode(root, expression) ?: return null
        return when (node) {
            is Number -> node.toInt()
            is String -> node.trim().toIntOrNull()
            else -> null
        }
    }

    fun extractBoolean(root: Any?, expression: String): Boolean? {
        val node = extractJsonNode(root, expression) ?: return null
        return when (node) {
            is Boolean -> node
            is String -> node.trim().lowercase().let {
                when (it) {
                    "true", "1", "yes" -> true
                    "false", "0", "no" -> false
                    else -> null
                }
            }
            is Number -> node.toInt() != 0
            else -> null
        }
    }

    fun extractUsage(root: Any?, customUsagePath: String = ""): UniversalTokenUsage? {
        if (root !is JSONObject && root !is JSONArray) return null
        val usageNode = if (customUsagePath.isNotBlank()) {
            extractJsonNode(root, customUsagePath)
        } else {
            extractJsonNode(root, "usage|usageMetadata|response.usage")
        }
        val obj = usageNode as? JSONObject ?: return null

        val prompt = obj.optIntOrNull("prompt_tokens")
            ?: obj.optIntOrNull("input_tokens")
            ?: obj.optIntOrNull("promptTokenCount")
            ?: 0
        val completion = obj.optIntOrNull("completion_tokens")
            ?: obj.optIntOrNull("output_tokens")
            ?: obj.optIntOrNull("candidatesTokenCount")
            ?: 0
        val total = obj.optIntOrNull("total_tokens")
            ?: obj.optIntOrNull("totalTokenCount")
            ?: (prompt + completion)

        if (prompt == 0 && completion == 0 && total == 0) return null
        return UniversalTokenUsage(
            promptTokens = prompt,
            completionTokens = completion,
            totalTokens = total,
            exactFromApi = true
        )
    }

    private fun resolveSinglePath(root: Any, rawPath: String): Any? {
        val cleaned = rawPath.trim().removePrefix("$.")
        if (cleaned.isEmpty()) return root
        val tokens = tokenizePath(cleaned) ?: return null
        var current: Any? = root
        for (token in tokens) {
            current = when (token) {
                is PathToken.Field -> {
                    when (current) {
                        is JSONObject -> if (current.has(token.name)) current.get(token.name) else null
                        else -> null
                    }
                }
                is PathToken.Index -> {
                    when (current) {
                        is JSONArray -> if (token.idx in 0 until current.length()) current.get(token.idx) else null
                        else -> null
                    }
                }
            }
            if (current == null || current === JSONObject.NULL) return null
        }
        return current
    }

    private sealed interface PathToken {
        data class Field(val name: String) : PathToken
        data class Index(val idx: Int) : PathToken
    }

    private fun tokenizePath(path: String): List<PathToken>? {
        val tokens = mutableListOf<PathToken>()
        var i = 0
        val n = path.length
        while (i < n) {
            when (val ch = path[i]) {
                '.' -> i++
                '[' -> {
                    val close = path.indexOf(']', i + 1)
                    if (close <= i + 1) return null
                    val inside = path.substring(i + 1, close).trim().trim('\'', '"')
                    val idx = inside.toIntOrNull()
                    if (idx != null) {
                        tokens.add(PathToken.Index(idx))
                    } else if (inside.isNotEmpty()) {
                        tokens.add(PathToken.Field(inside))
                    }
                    i = close + 1
                }
                else -> {
                    val start = i
                    while (i < n && path[i] != '.' && path[i] != '[') i++
                    val field = path.substring(start, i).trim()
                    if (field.isNotEmpty()) tokens.add(PathToken.Field(field))
                }
            }
        }
        return tokens
    }

    private fun valueToText(value: Any): String? {
        return when (value) {
            is String -> value
            is Number, is Boolean -> value.toString()
            is JSONArray -> {
                val sb = StringBuilder()
                for (i in 0 until value.length()) {
                    val item = value.opt(i)
                    when (item) {
                        is String -> sb.append(item)
                        is JSONObject -> {
                            val t = item.optString("text", "")
                                .ifEmpty { item.optString("content", "") }
                            sb.append(t)
                        }
                    }
                }
                sb.toString().takeIf { it.isNotEmpty() }
            }
            is JSONObject -> {
                if (value.has("text")) value.optString("text", "").takeIf { it.isNotEmpty() }
                else if (value.has("content")) value.optString("content", "").takeIf { it.isNotEmpty() }
                else value.toString()
            }
            else -> null
        }
    }

    private fun JSONObject.optIntOrNull(key: String): Int? =
        if (has(key) && !isNull(key)) runCatching { getInt(key) }.getOrNull() else null
}

/**
 * Configuration-driven template renderer for Custom REST endpoints and URL path variables.
 */
object RequestTemplateRenderer {

    fun renderEndpointPath(pathTemplate: String, modelId: String): String {
        val encodedModel = URLEncoder.encode(modelId.trim(), "UTF-8").replace("+", "%20")
        return pathTemplate.trim().replace("{{model}}", encodedModel)
    }

    fun renderBodyTemplate(
        template: String,
        modelId: String,
        systemInstruction: String,
        history: List<LlmMessage>,
        params: GenerationParams,
        stream: Boolean
    ): String {
        val lastUserPrompt = history.lastOrNull { it.role == "user" }?.text
            ?: history.lastOrNull()?.text.orEmpty()
        val messagesJson = JSONArray().apply {
            if (systemInstruction.isNotBlank()) {
                put(JSONObject().put("role", "system").put("content", systemInstruction))
            }
            history.forEach { m ->
                val role = if (m.role == "model") "assistant" else m.role
                put(JSONObject().put("role", role).put("content", m.text))
            }
        }.toString()

        return template
            .replace("{{messages_json}}", messagesJson)
            .replace("{{model}}", escapeJsonInner(modelId))
            .replace("{{prompt}}", escapeJsonInner(lastUserPrompt))
            .replace("{{system}}", escapeJsonInner(systemInstruction))
            .replace("{{temperature}}", (params.temperature ?: 0.7f).toString())
            .replace("{{top_p}}", (params.topP ?: 1.0f).toString())
            .replace("{{max_tokens}}", (params.maxOutputTokens ?: 1024).toString())
            .replace("{{stream}}", stream.toString())
    }

    fun escapeJsonInner(value: String): String {
        val quoted = JSONObject.quote(value)
        return if (quoted.length >= 2) quoted.substring(1, quoted.length - 1) else value
    }
}
