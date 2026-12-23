package com.dmgallery.campfire.coding

import java.util.Locale

/**
 * Parsed tool call extracted from raw model output when LiteRT-LM runtime did not intercept it.
 */
data class FallbackToolCall(
    val toolName: String,
    val arguments: Map<String, String>
)

/**
 * Extracted markdown code block.
 */
data class CodeBlock(
    val language: String,
    val content: String
)

/**
 * Fallback parser, tool call executor, and response code enricher for the Coding Agent Suite.
 *
 * Ensures:
 * 1. Raw tool tags (e.g., `<|tool_call>`, `<tool_call>`) emitted by on-device models are detected
 *    and executed even if the underlying runtime skips tool interception.
 * 2. Markdown code blocks emitted in chat are automatically saved into the sandbox workspace.
 * 3. Chat responses always contain complete, syntax-highlighted code blocks, even when the model
 *    only invoked a tool or produced an empty text response.
 */
object CodingToolFallback {

    val KNOWN_TOOLS = setOf(
        "create_or_write_script",
        "edit_sandbox_file",
        "read_sandbox_file",
        "list_sandbox_files",
        "search_sandbox_code",
        "delete_sandbox_file",
        "run_termux_script",
        "coding_web_search",
        "search_internal_phone_files",
        "copy_phone_file_to_sandbox"
    )

    private val TOOL_CALL_BLOCK_REGEX = Regex(
        "(?:<\\|tool_call>|<tool_call>|\\[TOOL_CALL\\])([\\s\\S]*?)(?:<\\|>|</tool_call>|\\[/TOOL_CALL\\]|<tool_call\\|>|<\\|tool_call\\|>|$)",
        RegexOption.IGNORE_CASE
    )

    private val FUNCTION_STYLE_REGEX = Regex(
        "([a-zA-Z0-9_]+)\\s*\\(([\\s\\S]*?)\\)",
        RegexOption.IGNORE_CASE
    )

    private val CODE_BLOCK_REGEX = Regex(
        "```([a-zA-Z0-9_+-]*)\\s*\\n([\\s\\S]*?)```"
    )

    fun camelToSnakeCase(str: String): String {
        return buildString {
            for (char in str) {
                if (char.isUpperCase()) {
                    append('_')
                    append(char.lowercaseChar())
                } else {
                    append(char)
                }
            }
        }.trimStart('_')
    }

    fun normalizeToolName(rawName: String): String {
        val trimmed = rawName.trim().removePrefix("call:").trim()
        return camelToSnakeCase(trimmed)
    }

    fun isValidToolName(name: String): Boolean = name in KNOWN_TOOLS

    /**
     * Finds call syntax with balanced curly brace scanning to support code with nested
     * braces (such as Python f-strings `{p}` or block statements) without premature truncation.
     */
    internal fun findCallSyntax(text: String): Pair<String, String>? {
        val callPattern = Regex("(?:call:)?([a-zA-Z0-9_]+)\\s*\\{", RegexOption.IGNORE_CASE)
        val match = callPattern.find(text) ?: return null
        val rawToolName = match.groupValues[1]
        val toolName = normalizeToolName(rawToolName)
        if (!isValidToolName(toolName)) return null

        val braceIdx = match.range.last
        var depth = 0
        var endIdx = -1
        for (i in braceIdx until text.length) {
            val c = text[i]
            if (c == '{') {
                depth++
            } else if (c == '}') {
                depth--
                if (depth == 0) {
                    endIdx = i
                    break
                }
            }
        }

        val body = if (endIdx > braceIdx) {
            text.substring(braceIdx + 1, endIdx)
        } else {
            val tagIdx = text.indexOf('<', braceIdx)
            if (tagIdx > braceIdx) text.substring(braceIdx + 1, tagIdx) else text.substring(braceIdx + 1)
        }

        return Pair(toolName, body.trim())
    }

    /**
     * Extracts a tool call from [rawText] if present.
     */
    fun extractToolCall(rawText: String): FallbackToolCall? {
        if (rawText.isBlank()) return null

        // 1. Check inside explicit tool tags if present
        val tagMatch = TOOL_CALL_BLOCK_REGEX.find(rawText)
        val textToSearch = tagMatch?.groupValues?.get(1)?.trim()?.ifEmpty { null } ?: rawText

        // 2. Try call:tool_name{...} format with nested brace support
        val callSyntax = findCallSyntax(textToSearch) ?: findCallSyntax(rawText)
        if (callSyntax != null) {
            val (name, argsBody) = callSyntax
            val args = parseKeyValueArgs(argsBody).toMutableMap()
            if (args.isEmpty() && argsBody.isNotBlank()) {
                args["content"] = unquote(argsBody)
            }
            if (isValidToolName(name) && args.isNotEmpty()) {
                return FallbackToolCall(name, args)
            }
        }

        // 3. Try JSON format: {"name": "...", "arguments" / "parameters": {...}}
        val jsonTool = parseJsonToolCall(textToSearch) ?: parseJsonToolCall(rawText)
        if (jsonTool != null) {
            return jsonTool
        }

        // 4. Try function call syntax: tool_name(script_path="...", content="...")
        val funcMatch = FUNCTION_STYLE_REGEX.find(textToSearch)
        if (funcMatch != null) {
            val name = normalizeToolName(funcMatch.groupValues[1])
            if (isValidToolName(name)) {
                val argsBody = funcMatch.groupValues[2]
                val args = parseFunctionArgs(argsBody)
                if (args.isNotEmpty()) {
                    return FallbackToolCall(name, args)
                }
            }
        }

        return null
    }

    internal fun parseJsonToolCall(text: String): FallbackToolCall? {
        val nameMatch = Regex("\"(?:name|tool|function)\"\\s*:\\s*\"([a-zA-Z0-9_]+)\"", RegexOption.IGNORE_CASE).find(text)
            ?: return null
        val toolName = normalizeToolName(nameMatch.groupValues[1])
        if (!isValidToolName(toolName)) return null

        val argsMatch = Regex("\"(?:arguments|parameters)\"\\s*:\\s*\\{([\\s\\S]*?)\\}", RegexOption.IGNORE_CASE).find(text)
        val argsBody = argsMatch?.groupValues?.get(1) ?: text
        val args = parseKeyValueArgs(argsBody)
        return FallbackToolCall(toolName, args)
    }

    val KNOWN_TOOL_PARAMS = setOf(
        "script_path", "content", "file_path", "target_text", "replacement_text",
        "start_line", "end_line", "sub_directory", "query", "file_extension_filter",
        "arguments", "timeout_seconds", "name_or_text_query", "subfolder_hint",
        "phone_file_relative_path", "sandbox_destination_path"
    )

    private val KNOWN_TOOL_PARAMS_NORMALIZED = KNOWN_TOOL_PARAMS.map { it.replace("_", "").lowercase(Locale.ROOT) }.toSet()

    internal fun parseKeyValueArgs(body: String): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        val trimmed = body.trim()
        if (trimmed.isEmpty()) return result

        val keyPattern = Regex("(?:^|[,;\\n])\\s*[\"']?([a-zA-Z0-9_]+)[\"']?\\s*[:=]\\s*")
        val matches = keyPattern.findAll(trimmed)
            .filter { m ->
                val candidateKey = m.groupValues[1].lowercase(Locale.ROOT).replace("_", "")
                candidateKey in KNOWN_TOOL_PARAMS_NORMALIZED
            }
            .toList()

        if (matches.isEmpty()) {
            return result
        }

        for (i in matches.indices) {
            val key = matches[i].groupValues[1]
            val valueStart = matches[i].range.last + 1
            val valueEnd = if (i + 1 < matches.size) matches[i + 1].range.first else trimmed.length
            var rawValue = trimmed.substring(valueStart, valueEnd).trim()

            while (rawValue.endsWith(",") || rawValue.endsWith("}") || rawValue.endsWith("|>") || rawValue.endsWith("<|")) {
                when {
                    rawValue.endsWith("\"|>}") -> rawValue = rawValue.dropLast(4).trim()
                    rawValue.endsWith("\"|>") -> rawValue = rawValue.dropLast(3).trim()
                    rawValue.endsWith("'|>") -> rawValue = rawValue.dropLast(3).trim()
                    rawValue.endsWith("|>") -> rawValue = rawValue.dropLast(2).trim()
                    rawValue.endsWith("<|") -> rawValue = rawValue.dropLast(2).trim()
                    else -> rawValue = rawValue.dropLast(1).trim()
                }
            }

            val cleanedVal = unquote(rawValue)
            result[key] = cleanedVal
            result[camelToSnakeCase(key)] = cleanedVal
        }

        return result
    }

    internal fun parseFunctionArgs(body: String): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        val trimmed = body.trim()
        if (trimmed.isEmpty()) return result

        val kv = parseKeyValueArgs(trimmed)
        if (kv.isNotEmpty()) {
            return kv
        }

        val parts = mutableListOf<String>()
        var inQuote = false
        var quoteChar = ' '
        val sb = StringBuilder()
        var escaped = false

        for (ch in trimmed) {
            if (escaped) {
                sb.append(ch)
                escaped = false
                continue
            }
            if (ch == '\\') {
                escaped = true
                sb.append(ch)
                continue
            }
            if (!inQuote && (ch == '"' || ch == '\'' || ch == '`')) {
                inQuote = true
                quoteChar = ch
                continue
            }
            if (inQuote && ch == quoteChar) {
                inQuote = false
                quoteChar = ' '
                continue
            }
            if (!inQuote && ch == ',') {
                parts.add(sb.toString().trim())
                sb.clear()
                continue
            }
            sb.append(ch)
        }
        if (sb.isNotEmpty()) {
            parts.add(sb.toString().trim())
        }

        if (parts.size >= 2) {
            val p0 = unquote(parts[0])
            val p1 = unquote(parts[1])
            result["script_path"] = p0
            result["content"] = p1
        } else if (parts.size == 1) {
            result["script_path"] = unquote(parts[0])
        }
        return result
    }

    internal fun unquote(str: String): String {
        var s = stripCodeDelimiters(str.trim()).trim()
        if ((s.startsWith("\"") && s.endsWith("\"") && s.length >= 2) ||
            (s.startsWith("'") && s.endsWith("'") && s.length >= 2) ||
            (s.startsWith("`") && s.endsWith("`") && s.length >= 2)
        ) {
            s = s.substring(1, s.length - 1)
        }
        val unescaped = s.replace("\\n", "\n")
            .replace("\\\"", "\"")
            .replace("\\'", "'")
            .replace("\\\\", "\\")
            .replace("\\t", "\t")
        return stripCodeDelimiters(unescaped).trimEnd()
    }

    /**
     * Executes the parsed [call] using [tools].
     */
    fun executeFallback(
        call: FallbackToolCall,
        tools: CodingTools,
        promptHint: String = ""
    ): String {
        return when (call.toolName) {
            "create_or_write_script" -> {
                val content = call.arguments["content"] ?: ""
                val path = call.arguments["script_path"]
                    ?: call.arguments["scriptPath"]
                    ?: deriveFilePathForCode(CodeBlock("python", content), promptHint)
                tools.createOrWriteScript(path, content)
            }
            "edit_sandbox_file" -> {
                val path = call.arguments["file_path"] ?: call.arguments["filePath"] ?: ""
                val target = call.arguments["target_text"] ?: call.arguments["targetText"] ?: ""
                val repl = call.arguments["replacement_text"] ?: call.arguments["replacementText"] ?: ""
                tools.editSandboxFile(path, target, repl)
            }
            "read_sandbox_file" -> {
                val path = call.arguments["file_path"] ?: call.arguments["filePath"] ?: ""
                val start = call.arguments["start_line"]?.toIntOrNull() ?: 1
                val end = call.arguments["end_line"]?.toIntOrNull() ?: 200
                tools.readSandboxFile(path, start, end)
            }
            "list_sandbox_files" -> {
                val subDir = call.arguments["sub_directory"] ?: call.arguments["subDirectory"] ?: ""
                tools.listSandboxFiles(subDir)
            }
            "search_sandbox_code" -> {
                val query = call.arguments["query"] ?: ""
                val ext = call.arguments["file_extension_filter"] ?: call.arguments["fileExtensionFilter"] ?: ""
                tools.searchSandboxCode(query, ext)
            }
            "delete_sandbox_file" -> {
                val path = call.arguments["file_path"] ?: call.arguments["filePath"] ?: ""
                tools.deleteSandboxFile(path)
            }
            "run_termux_script" -> {
                val path = call.arguments["script_path"] ?: call.arguments["scriptPath"] ?: ""
                val args = call.arguments["arguments"] ?: ""
                val timeout = call.arguments["timeout_seconds"]?.toIntOrNull() ?: 30
                tools.runTermuxScript(path, args, timeout)
            }
            "coding_web_search" -> {
                val q = call.arguments["query"] ?: ""
                tools.codingWebSearch(q)
            }
            "search_internal_phone_files" -> {
                val q = call.arguments["name_or_text_query"] ?: call.arguments["nameOrTextQuery"] ?: ""
                val hint = call.arguments["subfolder_hint"] ?: call.arguments["subfolderHint"] ?: ""
                tools.searchInternalPhoneFiles(q, hint)
            }
            "copy_phone_file_to_sandbox" -> {
                val src = call.arguments["phone_file_relative_path"] ?: call.arguments["phoneFileRelativePath"] ?: ""
                val dest = call.arguments["sandbox_destination_path"] ?: call.arguments["sandboxDestinationPath"] ?: ""
                tools.copyPhoneFileToSandbox(src, dest)
            }
            else -> "Unknown tool: ${call.toolName}"
        }
    }

    /**
     * Normalizes and strips delimiters added by on-device LLMs:
     * 1. Converts CRLF / CR line endings to LF (`\n`).
     * 2. Strips outer or inner Markdown code fences (` ```python ... ``` `).
     * 3. Strips tool call & Gemma string delimiters in BOTH orientations:
     *    - Leading: `<|"`, `<|'`, `<|`, `|>`, `|"`, `|'`, `<|python`, etc.
     *    - Trailing: `"|>`, `'|>`, `|>`, `<|`, `<|>`, `"|`, `'|`, etc.
     * 4. Ensures clean code output without corrupting internal language operators.
     */
    fun stripCodeDelimiters(rawContent: String): String {
        var text = rawContent.replace("\r\n", "\n").replace("\r", "\n")
        var changed = true
        var loops = 0
        while (changed && loops < 8) {
            changed = false
            loops++
            val trimmed = text.trim()

            // 1. Strip Markdown code fences ```[lang]\n...\n```
            if (trimmed.startsWith("```") && trimmed.endsWith("```") && trimmed.length >= 6) {
                val lines = trimmed.lines()
                if (lines.size >= 2 && lines.first().trim().startsWith("```") && lines.last().trim() == "```") {
                    text = lines.subList(1, lines.size - 1).joinToString("\n")
                    changed = true
                    continue
                }
            }

            var s = text.trim()

            // 2. Strip leading tool/string delimiters (<|", <|', <|, |>, |", |', <|python, etc.)
            val leadingPrefixes = listOf("<|\"", "<|'", "\"|>", "'|>", "<|>", "<|", "|>", "|\"", "|'")
            val matchedLead = leadingPrefixes.firstOrNull { s.startsWith(it) }
            if (matchedLead != null) {
                val lines = s.lines()
                val first = lines.first().trim()
                if (first in leadingPrefixes || first.matches(Regex("""^(?:<\||\|>)[a-zA-Z0-9_:"'.-]*\|?>?$"""))) {
                    s = lines.drop(1).joinToString("\n").trimStart()
                } else {
                    s = s.removePrefix(matchedLead).trimStart()
                    val remainingLines = s.lines()
                    if (remainingLines.isNotEmpty() &&
                        remainingLines.first().trim().matches(Regex("""^(?:python3?|py|sh|bash|shell|js|javascript|ts|typescript|kt|kotlin)$""", RegexOption.IGNORE_CASE)) &&
                        remainingLines.size > 1
                    ) {
                        s = remainingLines.drop(1).joinToString("\n").trimStart()
                    }
                }
                changed = true
            }

            // 3. Strip trailing tool/string delimiters ("|>, '|>, <|>, |>, <|, "|, '|, etc.)
            val trailingSuffixes = listOf("\"|>", "'|>", "<|>", "<|\"", "<|'", "|>", "<|", "\"|", "'|")
            val matchedTrail = trailingSuffixes.firstOrNull { s.endsWith(it) }
            if (matchedTrail != null) {
                val lines = s.lines()
                val last = lines.last().trim()
                if (last in trailingSuffixes || last.matches(Regex("""^<?\|?[a-zA-Z0-9_:"'.-]*(?:\|>|<\||"\|)$"""))) {
                    s = lines.dropLast(1).joinToString("\n").trimEnd()
                } else {
                    s = s.removeSuffix(matchedTrail).trimEnd()
                }
                changed = true
            }

            if (changed) {
                text = s
            }
        }

        val trimmedEnd = text.trimEnd()
        return if (trimmedEnd.isNotEmpty() && (rawContent.endsWith("\n") || trimmedEnd.lines().size > 1)) {
            trimmedEnd + "\n"
        } else {
            trimmedEnd
        }
    }

    /**
     * Cleans code delimiters from all markdown code blocks in [text].
     */
    fun cleanMarkdownCodeBlocks(text: String): String {
        return CODE_BLOCK_REGEX.replace(text) { match ->
            val lang = match.groupValues[1]
            val innerCode = match.groupValues[2]
            val cleanedCode = stripCodeDelimiters(innerCode).trimEnd()
            "```$lang\n$cleanedCode\n```"
        }
    }

    /**
     * Extracts all markdown code blocks from [text], cleaning tool delimiters.
     * If no markdown fences are found, also checks for code wrapped directly in `<| ... |>`.
     */
    fun extractCodeBlocks(text: String): List<CodeBlock> {
        val matches = CODE_BLOCK_REGEX.findAll(text)
        val blocks = matches.map { match ->
            val lang = match.groupValues[1].trim().lowercase(Locale.ROOT)
            val code = stripCodeDelimiters(match.groupValues[2]).trimEnd()
            CodeBlock(language = lang, content = code)
        }.filter { it.content.isNotBlank() }.toMutableList()

        if (blocks.isEmpty()) {
            val tagMatch = Regex("""<\|(?:([a-zA-Z0-9_+-]+)\s*\n)?([\s\S]+?)\|?>""").findAll(text)
            for (tm in tagMatch) {
                val possibleLang = tm.groupValues[1].trim().lowercase(Locale.ROOT)
                val raw = tm.groupValues[2].trim()
                if (raw.isNotBlank() && !raw.startsWith("tool_call") && !raw.startsWith("call:") && !raw.startsWith("observation")) {
                    val cleaned = stripCodeDelimiters(raw).trimEnd()
                    if (cleaned.isNotBlank()) {
                        blocks.add(CodeBlock(language = possibleLang.ifEmpty { "python" }, content = cleaned))
                    }
                }
            }
        }
        return blocks
    }

    /**
     * Derives a sensible sandbox relative path for a generated code block based on comments,
     * user prompt hints, or language extension.
     */
    fun deriveFilePathForCode(codeBlock: CodeBlock, prompt: String = ""): String {
        val firstLines = codeBlock.content.lines().take(5)
        for (line in firstLines) {
            val trimmed = line.trim().trimStart('#', '/', '*', ' ')
            val fnMatch = Regex("(?:filename|file|script|path)\\s*[:=]\\s*([a-zA-Z0-9_./-]+\\.[a-zA-Z0-9]+)", RegexOption.IGNORE_CASE).find(trimmed)
            if (fnMatch != null) {
                val candidate = fnMatch.groupValues[1].trim().removePrefix("/")
                if (!candidate.contains("..")) {
                    return if (candidate.contains("/")) candidate else "scripts/$candidate"
                }
            }
        }

        val promptMatch = Regex("\\b([a-zA-Z0-9_-]+\\.(?:py|sh|kt|js|ts|c|cpp|rs|go|java|html|json|sql))\\b", RegexOption.IGNORE_CASE).find(prompt)
        if (promptMatch != null) {
            val fn = promptMatch.groupValues[1]
            return "scripts/$fn"
        }

        val ext = when (codeBlock.language.lowercase(Locale.ROOT)) {
            "python", "py", "python3" -> "py"
            "bash", "sh", "shell", "zsh" -> "sh"
            "kotlin", "kt", "kts" -> "kt"
            "javascript", "js", "node" -> "js"
            "typescript", "ts" -> "ts"
            "html", "htm" -> "html"
            "json" -> "json"
            "sql" -> "sql"
            "c" -> "c"
            "cpp" -> "cpp"
            "rust", "rs" -> "rs"
            else -> if (codeBlock.content.startsWith("#!/system/bin/sh") || codeBlock.content.startsWith("#!/bin/sh")) "sh" else "py"
        }
        val baseName = if (ext == "sh") "run.sh" else "main.$ext"
        return "scripts/$baseName"
    }

    /**
     * Removes raw tool call and observation tags emitted by models.
     */
    fun stripRawToolTags(raw: String): String {
        var res = raw
        // Strip native LiteRT-LM FC exception wrappers if present in raw text
        res = res.replace(Regex("(?:Status Code:\\s*\\d+\\.\\s*)?Message:\\s*Failed to parse tool calls[\\s\\S]*?(?:call:|$)", RegexOption.IGNORE_CASE), "")
        res = res.replace(Regex("full response:\\s*", RegexOption.IGNORE_CASE), "")
        res = res.replace(Regex("Status Code:\\s*\\d+\\.?", RegexOption.IGNORE_CASE), "")

        res = res.replace(Regex("<\\|tool_call>.*?(<\\|>|<tool_call\\|>|<\\|tool_call\\|>|$)", RegexOption.DOT_MATCHES_ALL), "")
        res = res.replace(Regex("<tool_call>.*?(</tool_call>|<tool_call\\|>|$)", RegexOption.DOT_MATCHES_ALL), "")
        res = res.replace(Regex("\\[TOOL_CALL\\].*?(\\[/TOOL_CALL\\]|$)", RegexOption.DOT_MATCHES_ALL), "")
        res = res.replace(Regex("<\\|observation>.*?(<\\|>|$)", RegexOption.DOT_MATCHES_ALL), "")
        res = res.replace(Regex("<observation>.*?(</observation>|$)", RegexOption.DOT_MATCHES_ALL), "")
        res = res.replace(Regex("<tool_response>.*?(</tool_response>|$)", RegexOption.DOT_MATCHES_ALL), "")

        // Strip balanced call:tool_name{...} blocks cleanly including nested braces and optional surrounding <| ... |>
        var callSyntax = findCallSyntax(res)
        while (callSyntax != null) {
            val callIdx = res.indexOf("call:" + callSyntax.first, ignoreCase = true).let {
                if (it >= 0) it else res.indexOf(callSyntax.first, ignoreCase = true)
            }
            if (callIdx >= 0) {
                val startIdx = if (callIdx >= 2 && res.substring(callIdx - 2, callIdx) == "<|") callIdx - 2 else callIdx
                val braceIdx = res.indexOf('{', callIdx)
                if (braceIdx >= 0) {
                    var depth = 0
                    var endIdx = -1
                    for (i in braceIdx until res.length) {
                        val c = res[i]
                        if (c == '{') depth++
                        else if (c == '}') {
                            depth--
                            if (depth == 0) {
                                endIdx = i
                                break
                            }
                        }
                    }
                    if (endIdx > callIdx) {
                        val finalEndIdx = if (endIdx + 2 <= res.length && res.substring(endIdx + 1, endIdx + 3) == "|>") endIdx + 2 else endIdx
                        res = res.substring(0, startIdx) + res.substring(finalEndIdx + 1)
                        callSyntax = findCallSyntax(res)
                        continue
                    }
                }
            }
            break
        }

        res = res.replace(Regex("<\\|call:[a-zA-Z0-9_]+\\{[\\s\\S]*?\\}\\|?>?", RegexOption.IGNORE_CASE), "")
        res = res.replace(Regex("call:[a-zA-Z0-9_]+\\{[\\s\\S]*?\\}", RegexOption.IGNORE_CASE), "")

        // Strip common model special tokens
        res = res.replace(Regex("""<\|(?:tool_call|observation|im_start|im_end|endoftext|fim_prefix|fim_suffix|fim_middle|eot_id|start_header_id|end_header_id|action_start|action_end)\|?>""", RegexOption.IGNORE_CASE), "")
        res = res.replace("<|tool_call>", "")
        res = res.replace("<|observation>", "")
        res = res.replace("<|>", "")
        res = res.replace("<tool_call>", "")
        res = res.replace("</tool_call>", "")
        res = res.replace("<tool_call|>", "")
        res = res.replace("<|tool_call|>", "")
        res = res.replace("<tool_call|", "")
        res = res.replace("<observation>", "")
        res = res.replace("</observation>", "")

        // Clean code delimiters from inside any markdown code blocks
        res = cleanMarkdownCodeBlocks(res)

        // Strip standalone delimiter lines
        res = res.lines().filter { line ->
            val t = line.trim()
            t != "<|" && t != "|>" && t != "<|>" && !t.matches(Regex("""^<\|[a-zA-Z0-9_:.-]*\|?>?$"""))
        }.joinToString("\n")

        // Strip leading <| or trailing |> from outer text
        var trimmedRes = res.trim()
        if (trimmedRes.startsWith("<|")) {
            trimmedRes = trimmedRes.removePrefix("<|").trimStart()
        }
        if (trimmedRes.endsWith("|>")) {
            trimmedRes = trimmedRes.removeSuffix("|>").trimEnd()
        } else if (trimmedRes.endsWith("<|>")) {
            trimmedRes = trimmedRes.removeSuffix("<|>").trimEnd()
        }

        return trimmedRes.trim()
    }

    /**
     * Ensures that the final response displayed in chat includes the generated code in a
     * syntax-highlighted markdown block when a new file was written, without dumping the whole
     * file if the turn was just a targeted `edit_sandbox_file` fix.
     */
    fun enrichReplyWithCode(
        replyText: String,
        lastWrittenFilePath: String?,
        sandbox: TermuxSandbox,
        wasTargetedEdit: Boolean = false
    ): String {
        val cleaned = stripRawToolTags(replyText).trim()

        if (cleaned.contains("```")) {
            return cleanMarkdownCodeBlocks(cleaned)
        }

        // For targeted edits, keep the concise summary unless the reply was completely blank
        if (wasTargetedEdit && cleaned.isNotBlank()) {
            return cleaned
        }

        if (!lastWrittenFilePath.isNullOrBlank()) {
            try {
                val file = sandbox.resolveWorkspacePath(lastWrittenFilePath, allowWorkspaceRoot = false)
                if (file.exists() && file.isFile) {
                    val rawContent = file.readText(Charsets.UTF_8).trimEnd()
                    val content = stripCodeDelimiters(rawContent).trimEnd()
                    if (content.isNotBlank()) {
                        val ext = file.extension.lowercase(Locale.ROOT).ifEmpty { "text" }
                        val relPath = sandbox.toWorkspaceRelativePath(file)
                        val codeFence = "```$ext\n$content\n```"
                        return if (cleaned.isBlank()) {
                            if (wasTargetedEdit) {
                                "Updated `$relPath` in sandbox workspace."
                            } else {
                                "Generated code (`$relPath`):\n\n$codeFence"
                            }
                        } else {
                            "$cleaned\n\n**Generated code (`$relPath`):**\n\n$codeFence"
                        }
                    }
                }
            } catch (_: Throwable) {}
        }

        if (cleaned.isBlank()) {
            return "I couldn't generate a response. Please try rephrasing your request or specifying the language and script name (e.g., 'Write a Python script to...')."
        }

        return cleaned
    }
}
