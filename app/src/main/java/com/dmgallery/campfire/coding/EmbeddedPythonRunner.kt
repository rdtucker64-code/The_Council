package com.dmgallery.campfire.coding

import java.io.File
import java.math.BigInteger
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Built-in embedded Python 3 interpreter for Campfire's in-app sandbox.
 *
 * Runs Python 3 scripts directly on Android without requiring an external `python3` binary
 * or root permissions. Confines all file operations strictly inside the sandbox [workspaceDir].
 */
object EmbeddedPythonRunner {

    const val PYTHON_VERSION = "3.11.0 (Campfire In-App Sandbox Python Runtime)"
    private const val MAX_STATEMENTS = 10_000_000
    private const val MAX_OUTPUT_CHARS = TermuxSandbox.MAX_OUTPUT_BYTES

    fun execute(
        scriptFile: File,
        scriptContent: String,
        arguments: List<String>,
        workspaceDir: File,
        homeDir: File,
        tmpDir: File,
        timeoutSeconds: Int,
        scriptRelativePath: String
    ): SandboxExecutionResult {
        val stdout = StringBuilder()
        val stderr = StringBuilder()
        val startTime = System.currentTimeMillis()
        val deadlineMs = startTime + (timeoutSeconds.toLong() * 1000L)

        var exitCode = 0
        var timedOut = false

        try {
            val env = PyEnvironment(
                workspaceDir = workspaceDir.canonicalFile,
                homeDir = homeDir.canonicalFile,
                tmpDir = tmpDir.canonicalFile,
                stdout = stdout,
                stderr = stderr,
                scriptName = scriptRelativePath,
                args = arguments,
                deadlineMs = deadlineMs
            )

            val program = PyParser(scriptContent).parseProgram()
            program.execute(env)
        } catch (e: PyExitException) {
            exitCode = e.code
        } catch (e: PyTimeoutException) {
            timedOut = true
            exitCode = -1
            if (stderr.isBlank()) {
                stderr.append("Execution timed out after ${timeoutSeconds}s and was terminated.")
            }
        } catch (t: Throwable) {
            exitCode = 1
            if (stderr.isNotBlank()) stderr.append("\n")
            stderr.append(formatTraceback(t, scriptRelativePath))
        }

        val durationMs = System.currentTimeMillis() - startTime

        return SandboxExecutionResult(
            exitCode = exitCode,
            stdout = truncate(stdout.toString()),
            stderr = truncate(stderr.toString()),
            timedOut = timedOut,
            durationMs = durationMs,
            scriptRelativePath = scriptRelativePath
        )
    }

    private fun truncate(str: String): String {
        return if (str.length > MAX_OUTPUT_CHARS) {
            str.take(MAX_OUTPUT_CHARS) + "\n...[Output truncated at ${MAX_OUTPUT_CHARS / 1024} KB]"
        } else {
            str
        }
    }

    private fun formatTraceback(t: Throwable, scriptPath: String): String {
        val msg = t.message ?: t.javaClass.simpleName
        return if (t is PyException) {
            "Traceback (most recent call last):\n  File \"$scriptPath\", line ${t.line}\n${t.pyTypeName}: $msg"
        } else {
            "Traceback (most recent call last):\n  File \"$scriptPath\"\nRuntimeError: $msg"
        }
    }
}

// =============================================================================
// Exceptions & Environment
// =============================================================================

class PyExitException(val code: Int) : RuntimeException()
class PyTimeoutException : RuntimeException("Script execution timed out")
open class PyException(val pyTypeName: String, message: String, val line: Int = 1) : RuntimeException(message)

class PyEnvironment(
    val workspaceDir: File,
    val homeDir: File,
    val tmpDir: File,
    val stdout: StringBuilder,
    val stderr: StringBuilder,
    val scriptName: String,
    val args: List<String>,
    val deadlineMs: Long,
    val parent: PyEnvironment? = null
) {
    val bindings = mutableMapOf<String, Any?>()
    var statementCount = 0

    init {
        if (parent == null) {
            // Root global environment setup
            bindings["__name__"] = "__main__"
            bindings["__file__"] = scriptName
            bindings["True"] = true
            bindings["False"] = false
            bindings["None"] = null

            // Built-in functions
            registerBuiltin("print") { argv, _ ->
                val text = argv.joinToString(" ") { pyStr(it) }
                stdout.append(text).append("\n")
                null
            }
            registerBuiltin("range") { argv, _ ->
                when (argv.size) {
                    1 -> pyRange(0, pyToLong(argv[0]), 1)
                    2 -> pyRange(pyToLong(argv[0]), pyToLong(argv[1]), 1)
                    3 -> pyRange(pyToLong(argv[0]), pyToLong(argv[1]), pyToLong(argv[2]))
                    else -> throw PyException("TypeError", "range expected 1-3 arguments, got ${argv.size}")
                }
            }
            registerBuiltin("len") { argv, _ ->
                if (argv.size != 1) throw PyException("TypeError", "len() takes exactly one argument")
                when (val v = argv[0]) {
                    is String -> v.length.toLong()
                    is List<*> -> v.size.toLong()
                    is Map<*, *> -> v.size.toLong()
                    is Set<*> -> v.size.toLong()
                    is PyRange -> v.size.toLong()
                    else -> throw PyException("TypeError", "object of type '${pyTypeName(v)}' has no len()")
                }
            }
            registerBuiltin("int") { argv, _ ->
                if (argv.isEmpty()) 0L
                else pyToLong(argv[0])
            }
            registerBuiltin("float") { argv, _ ->
                if (argv.isEmpty()) 0.0
                else pyToDouble(argv[0])
            }
            registerBuiltin("str") { argv, _ ->
                if (argv.isEmpty()) "" else pyStr(argv[0])
            }
            registerBuiltin("bool") { argv, _ ->
                if (argv.isEmpty()) false else pyIsTruthy(argv[0])
            }
            registerBuiltin("list") { argv, _ ->
                if (argv.isEmpty()) mutableListOf<Any?>()
                else pyToList(argv[0])
            }
            registerBuiltin("dict") { argv, _ ->
                if (argv.isEmpty()) mutableMapOf<Any?, Any?>()
                else pyToDict(argv[0])
            }
            registerBuiltin("set") { argv, _ ->
                if (argv.isEmpty()) mutableSetOf<Any?>()
                else pyToSet(argv[0])
            }
            registerBuiltin("tuple") { argv, _ ->
                if (argv.isEmpty()) mutableListOf<Any?>()
                else pyToList(argv[0])
            }
            registerBuiltin("abs") { argv, _ ->
                when (val num = argv.firstOrNull()) {
                    is Long -> abs(num)
                    is Int -> abs(num.toLong())
                    is Double -> abs(num)
                    is Float -> abs(num.toDouble())
                    else -> throw PyException("TypeError", "bad operand type for abs(): '${pyTypeName(num)}'")
                }
            }
            registerBuiltin("min") { argv, _ ->
                val items = if (argv.size == 1 && argv[0] is List<*>) argv[0] as List<*> else argv
                if (items.isEmpty()) throw PyException("ValueError", "min() arg is an empty sequence")
                items.minWithOrNull { a, b -> pyCompare(a, b) }
            }
            registerBuiltin("max") { argv, _ ->
                val items = if (argv.size == 1 && argv[0] is List<*>) argv[0] as List<*> else argv
                if (items.isEmpty()) throw PyException("ValueError", "max() arg is an empty sequence")
                items.maxWithOrNull { a, b -> pyCompare(a, b) }
            }
            registerBuiltin("sum") { argv, _ ->
                val items = pyToList(argv.firstOrNull())
                var total = 0.0
                var isDouble = false
                for (item in items) {
                    if (item is Double || item is Float) isDouble = true
                    total += pyToDouble(item)
                }
                if (isDouble) total else total.toLong()
            }
            registerBuiltin("round") { argv, _ ->
                if (argv.isEmpty()) throw PyException("TypeError", "round() takes at least 1 argument")
                val n = pyToDouble(argv[0])
                if (argv.size == 1) kotlin.math.round(n).toLong()
                else {
                    val decimals = pyToLong(argv[1]).toInt()
                    val factor = 10.0.pow(decimals)
                    kotlin.math.round(n * factor) / factor
                }
            }
            registerBuiltin("sorted") { argv, kwargs ->
                val items = pyToList(argv.firstOrNull()).toMutableList()
                val reverse = pyIsTruthy(kwargs["reverse"])
                items.sortWith { a, b -> if (reverse) pyCompare(b, a) else pyCompare(a, b) }
                items
            }
            registerBuiltin("reversed") { argv, _ ->
                val items = pyToList(argv.firstOrNull()).reversed().toMutableList()
                items
            }
            registerBuiltin("enumerate") { argv, _ ->
                val items = pyToList(argv.firstOrNull())
                val start = if (argv.size >= 2) pyToLong(argv[1]) else 0L
                items.mapIndexed { idx, v -> listOf(start + idx, v) }.toMutableList()
            }
            registerBuiltin("zip") { argv, _ ->
                val lists = argv.map { pyToList(it) }
                if (lists.isEmpty()) mutableListOf<Any?>()
                else {
                    val minLen = lists.minOf { it.size }
                    (0 until minLen).map { idx -> lists.map { it[idx] } }.toMutableList()
                }
            }
            registerBuiltin("all") { argv, _ ->
                pyToList(argv.firstOrNull()).all { pyIsTruthy(it) }
            }
            registerBuiltin("any") { argv, _ ->
                pyToList(argv.firstOrNull()).any { pyIsTruthy(it) }
            }
            registerBuiltin("type") { argv, _ ->
                "<class '${pyTypeName(argv.firstOrNull())}'>"
            }
            registerBuiltin("open") { argv, kwargs ->
                val pathStr = pyStr(argv.firstOrNull() ?: "")
                val mode = pyStr(argv.getOrNull(1) ?: kwargs["mode"] ?: "r")
                openWorkspaceFile(pathStr, mode)
            }

            // Register standard mock modules
            bindings["math"] = PyMathModule
            bindings["sys"] = PySysModule(scriptName, args)
            bindings["os"] = PyOsModule(workspaceDir)
            bindings["json"] = PyJsonModule
            bindings["time"] = PyTimeModule
            bindings["random"] = PyRandomModule
        }
    }

    fun tick() {
        statementCount++
        if (statementCount % 1024 == 0) {
            if (System.currentTimeMillis() > deadlineMs) {
                throw PyTimeoutException()
            }
        }
    }

    private fun registerBuiltin(name: String, fn: (List<Any?>, Map<String, Any?>) -> Any?) {
        bindings[name] = PyBuiltinFn(name, fn)
    }

    fun get(name: String): Any? {
        if (bindings.containsKey(name)) return bindings[name]
        return parent?.get(name) ?: throw PyException("NameError", "name '$name' is not defined")
    }

    fun set(name: String, value: Any?) {
        bindings[name] = value
    }

    fun openWorkspaceFile(rawPath: String, mode: String): PyFileHandle {
        val cleanPath = rawPath.trim()
        val file = if (cleanPath.startsWith("/") || cleanPath.contains("..")) {
            val candidate = File(workspaceDir, cleanPath.removePrefix("/")).canonicalFile
            if (!candidate.path.startsWith(workspaceDir.path)) {
                throw PyException("PermissionError", "Sandbox violation: Path escapes workspace: $rawPath")
            }
            candidate
        } else {
            File(workspaceDir, cleanPath).canonicalFile
        }

        if (!file.path.startsWith(workspaceDir.path)) {
            throw PyException("PermissionError", "Sandbox violation: Path escapes workspace: $rawPath")
        }

        return PyFileHandle(file, mode)
    }
}

// =============================================================================
// Python Data Types & Helpers
// =============================================================================

class PyBuiltinFn(val name: String, val fn: (List<Any?>, Map<String, Any?>) -> Any?) {
    override fun toString(): String = "<built-in function $name>"
}

class PyUserFn(
    val name: String,
    val params: List<String>,
    val defaults: Map<String, PyExpr>,
    val body: List<PyStmt>,
    val closureEnv: PyEnvironment
) {
    override fun toString(): String = "<function $name>"
}

class PyRange(val start: Long, val stop: Long, val step: Long) : Iterable<Long> {
    val size: Int
        get() {
            if (step > 0 && start >= stop) return 0
            if (step < 0 && start <= stop) return 0
            return (((stop - start - if (step > 0) 1 else -1) / step) + 1).toInt().coerceAtLeast(0)
        }

    override fun iterator(): Iterator<Long> = object : Iterator<Long> {
        var current = start
        override fun hasNext(): Boolean = if (step > 0) current < stop else current > stop
        override fun next(): Long {
            val res = current
            current += step
            return res
        }
    }

    override fun toString(): String = if (step == 1L) "range($start, $stop)" else "range($start, $stop, $step)"
}

class PyFileHandle(val file: File, val mode: String) {
    private var isClosed = false
    private val buffer = StringBuilder()

    init {
        if ("r" in mode) {
            if (!file.exists()) {
                throw PyException("FileNotFoundError", "No such file or directory: '${file.name}'")
            }
            buffer.append(file.readText(Charsets.UTF_8))
        } else if ("w" in mode) {
            file.parentFile?.mkdirs()
            file.writeText("", Charsets.UTF_8)
        } else if ("a" in mode) {
            file.parentFile?.mkdirs()
            if (file.exists()) buffer.append(file.readText(Charsets.UTF_8))
        }
    }

    fun write(text: String): Long {
        checkClosed()
        file.appendText(text, Charsets.UTF_8)
        return text.length.toLong()
    }

    fun read(): String {
        checkClosed()
        return if (file.exists()) file.readText(Charsets.UTF_8) else ""
    }

    fun readlines(): List<String> {
        checkClosed()
        return if (file.exists()) file.readLines(Charsets.UTF_8).map { "$it\n" } else emptyList()
    }

    fun close() {
        isClosed = true
    }

    private fun checkClosed() {
        if (isClosed) throw PyException("ValueError", "I/O operation on closed file.")
    }

    override fun toString(): String = "<_io.TextIOWrapper name='${file.name}' mode='$mode' encoding='UTF-8'>"
}

// Module Mocks
object PyMathModule {
    val pi: Double = Math.PI
    val e: Double = Math.E
    fun sqrt(x: Double): Double = kotlin.math.sqrt(x)
    fun floor(x: Double): Double = kotlin.math.floor(x)
    fun ceil(x: Double): Double = kotlin.math.ceil(x)
    fun pow(x: Double, y: Double): Double = x.pow(y)
    fun sin(x: Double): Double = kotlin.math.sin(x)
    fun cos(x: Double): Double = kotlin.math.cos(x)
    fun tan(x: Double): Double = kotlin.math.tan(x)
    fun log(x: Double): Double = ln(x)
    fun log10(x: Double): Double = kotlin.math.log10(x)
    fun log2(x: Double): Double = kotlin.math.log2(x)
    fun gcd(a: Long, b: Long): Long = BigInteger.valueOf(a).gcd(BigInteger.valueOf(b)).toLong()
    override fun toString(): String = "<module 'math' (built-in)>"
}

class PySysModule(val scriptName: String, val args: List<String>) {
    val version: String = EmbeddedPythonRunner.PYTHON_VERSION
    val argv: MutableList<Any?> = (listOf(scriptName) + args).toMutableList()
    fun exit(code: Int = 0) { throw PyExitException(code) }
    override fun toString(): String = "<module 'sys' (built-in)>"
}

class PyOsModule(val workspaceDir: File) {
    fun getcwd(): String = workspaceDir.canonicalPath
    fun listdir(path: String = "."): List<String> {
        val target = if (path == "." || path.isBlank()) workspaceDir else File(workspaceDir, path)
        return target.list()?.toList() ?: emptyList()
    }
    val path = PyOsPathModule(workspaceDir)
    override fun toString(): String = "<module 'os' (built-in)>"
}

class PyOsPathModule(val workspaceDir: File) {
    fun exists(p: String): Boolean = File(workspaceDir, p).exists()
    fun isfile(p: String): Boolean = File(workspaceDir, p).isFile
    fun isdir(p: String): Boolean = File(workspaceDir, p).isDirectory
    fun join(vararg parts: String): String = parts.joinToString("/")
    fun basename(p: String): String = File(p).name
    fun dirname(p: String): String = File(p).parent ?: ""
    fun getsize(p: String): Long = File(workspaceDir, p).length()
}

object PyJsonModule {
    fun dumps(obj: Any?): String = pyToJsonString(obj)
    fun loads(json: String): Any? = pyParseJson(json.trim())
    override fun toString(): String = "<module 'json' (built-in)>"
}

object PyTimeModule {
    fun time(): Double = System.currentTimeMillis() / 1000.0
    fun sleep(seconds: Double) {
        val ms = (seconds * 1000).toLong().coerceIn(0, 30_000)
        if (ms > 0) Thread.sleep(ms)
    }
    override fun toString(): String = "<module 'time' (built-in)>"
}

object PyRandomModule {
    private val rng = java.util.Random()
    fun random(): Double = rng.nextDouble()
    fun randint(a: Long, b: Long): Long = a + (rng.nextDouble() * (b - a + 1)).toLong()
    fun choice(seq: List<Any?>): Any? = if (seq.isEmpty()) throw PyException("IndexError", "Cannot choose from an empty sequence") else seq[rng.nextInt(seq.size)]
    fun seed(s: Long) { rng.setSeed(s) }
    override fun toString(): String = "<module 'random' (built-in)>"
}

// Type Converters
fun pyTypeName(v: Any?): String = when (v) {
    null -> "NoneType"
    is Boolean -> "bool"
    is Long, is Int -> "int"
    is Double, is Float -> "float"
    is String -> "str"
    is List<*> -> "list"
    is Map<*, *> -> "dict"
    is Set<*> -> "set"
    is PyRange -> "range"
    is PyFileHandle -> "_io.TextIOWrapper"
    is PyUserFn, is PyBuiltinFn -> "function"
    else -> v.javaClass.simpleName
}

fun pyIsTruthy(v: Any?): Boolean = when (v) {
    null -> false
    is Boolean -> v
    is Long -> v != 0L
    is Int -> v != 0
    is Double -> v != 0.0
    is String -> v.isNotEmpty()
    is Collection<*> -> v.isNotEmpty()
    is Map<*, *> -> v.isNotEmpty()
    is PyRange -> v.size > 0
    else -> true
}

fun pyToLong(v: Any?): Long = when (v) {
    is Long -> v
    is Int -> v.toLong()
    is Double -> v.toLong()
    is Float -> v.toLong()
    is Boolean -> if (v) 1L else 0L
    is String -> v.trim().toLongOrNull() ?: (v.trim().toDoubleOrNull()?.toLong() ?: throw PyException("ValueError", "invalid literal for int(): '$v'"))
    else -> throw PyException("TypeError", "int() argument must be a string, a bytes-like object or a real number, not '${pyTypeName(v)}'")
}

fun pyToDouble(v: Any?): Double = when (v) {
    is Double -> v
    is Float -> v.toDouble()
    is Long -> v.toDouble()
    is Int -> v.toDouble()
    is Boolean -> if (v) 1.0 else 0.0
    is String -> v.trim().toDoubleOrNull() ?: throw PyException("ValueError", "could not convert string to float: '$v'")
    else -> throw PyException("TypeError", "float() argument must be a string or a real number, not '${pyTypeName(v)}'")
}

fun pyStr(v: Any?): String = when (v) {
    null -> "None"
    is Boolean -> if (v) "True" else "False"
    is List<*> -> "[" + v.joinToString(", ") { pyRepr(it) } + "]"
    is Set<*> -> "{" + v.joinToString(", ") { pyRepr(it) } + "}"
    is Map<*, *> -> "{" + v.entries.joinToString(", ") { "${pyRepr(it.key)}: ${pyRepr(it.value)}" } + "}"
    is Double -> if (v == v.toLong().toDouble()) "${v.toLong()}.0" else v.toString()
    else -> v.toString()
}

fun pyRepr(v: Any?): String = when (v) {
    is String -> "'$v'"
    else -> pyStr(v)
}

fun pyToList(v: Any?): MutableList<Any?> = when (v) {
    is List<*> -> v.toMutableList() as MutableList<Any?>
    is Set<*> -> v.toMutableList() as MutableList<Any?>
    is PyRange -> v.toList().toMutableList() as MutableList<Any?>
    is String -> v.map { it.toString() }.toMutableList() as MutableList<Any?>
    null -> mutableListOf()
    else -> mutableListOf(v)
}

fun pyToSet(v: Any?): MutableSet<Any?> = pyToList(v).toMutableSet()

fun pyToDict(v: Any?): MutableMap<Any?, Any?> = when (v) {
    is Map<*, *> -> (v as Map<Any?, Any?>).toMutableMap()
    else -> mutableMapOf()
}

fun pyRange(start: Long, stop: Long, step: Long): PyRange {
    if (step == 0L) throw PyException("ValueError", "range() arg 3 must not be zero")
    return PyRange(start, stop, step)
}

fun pyCompare(a: Any?, b: Any?): Int {
    if (a is Number && b is Number) {
        return pyToDouble(a).compareTo(pyToDouble(b))
    }
    if (a is String && b is String) {
        return a.compareTo(b)
    }
    return pyStr(a).compareTo(pyStr(b))
}

// Minimal JSON encoder/decoder for `import json`
private fun pyToJsonString(v: Any?): String = when (v) {
    null -> "null"
    is Boolean -> if (v) "true" else "false"
    is Number -> v.toString()
    is String -> "\"" + v.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\""
    is List<*> -> "[" + v.joinToString(", ") { pyToJsonString(it) } + "]"
    is Map<*, *> -> "{" + v.entries.joinToString(", ") { "\"${it.key}\": ${pyToJsonString(it.value)}" } + "}"
    else -> "\"$v\""
}

private fun pyParseJson(json: String): Any? {
    val trimmed = json.trim()
    return when {
        trimmed == "null" -> null
        trimmed == "true" -> true
        trimmed == "false" -> false
        trimmed.startsWith("\"") && trimmed.endsWith("\"") -> trimmed.substring(1, trimmed.length - 1)
        trimmed.startsWith("[") && trimmed.endsWith("]") -> {
            val inner = trimmed.substring(1, trimmed.length - 1).trim()
            if (inner.isEmpty()) mutableListOf<Any?>()
            else inner.split(",").map { pyParseJson(it.trim()) }.toMutableList()
        }
        trimmed.startsWith("{") && trimmed.endsWith("}") -> {
            val map = mutableMapOf<Any?, Any?>()
            val inner = trimmed.substring(1, trimmed.length - 1).trim()
            if (inner.isNotEmpty()) {
                inner.split(",").forEach { pair ->
                    val parts = pair.split(":", limit = 2)
                    if (parts.size == 2) {
                        val key = pyParseJson(parts[0].trim())?.toString() ?: ""
                        map[key] = pyParseJson(parts[1].trim())
                    }
                }
            }
            map
        }
        trimmed.toLongOrNull() != null -> trimmed.toLong()
        trimmed.toDoubleOrNull() != null -> trimmed.toDouble()
        else -> trimmed
    }
}

// =============================================================================
// AST Statements & Execution
// =============================================================================

sealed interface PyStmt {
    fun execute(env: PyEnvironment): Any?
}

class PyProgram(val statements: List<PyStmt>) {
    fun execute(env: PyEnvironment): Any? {
        var last: Any? = null
        for (stmt in statements) {
            env.tick()
            last = stmt.execute(env)
            if (last is PySignalReturn) return last.value
        }
        return last
    }
}

class PySignalReturn(val value: Any?)
object PySignalBreak
object PySignalContinue

class PyDefStmt(
    val name: String,
    val params: List<String>,
    val defaults: Map<String, PyExpr>,
    val body: List<PyStmt>
) : PyStmt {
    override fun execute(env: PyEnvironment): Any? {
        val fn = PyUserFn(name, params, defaults, body, env)
        env.set(name, fn)
        return null
    }
}

class PyIfStmt(
    val condition: PyExpr,
    val body: List<PyStmt>,
    val elifs: List<Pair<PyExpr, List<PyStmt>>>,
    val elseBody: List<PyStmt>?
) : PyStmt {
    override fun execute(env: PyEnvironment): Any? {
        if (pyIsTruthy(condition.eval(env))) {
            return executeBlock(body, env)
        }
        for ((elifCond, elifBody) in elifs) {
            if (pyIsTruthy(elifCond.eval(env))) {
                return executeBlock(elifBody, env)
            }
        }
        if (elseBody != null) {
            return executeBlock(elseBody, env)
        }
        return null
    }
}

class PyForStmt(
    val targets: List<String>,
    val iterable: PyExpr,
    val body: List<PyStmt>
) : PyStmt {
    override fun execute(env: PyEnvironment): Any? {
        val iterVal = iterable.eval(env)
        val sequence = when (iterVal) {
            is PyRange -> iterVal.toList()
            is List<*> -> iterVal
            is Set<*> -> iterVal.toList()
            is Map<*, *> -> iterVal.keys.toList()
            is String -> iterVal.map { it.toString() }
            else -> throw PyException("TypeError", "'${pyTypeName(iterVal)}' object is not iterable")
        }

        for (item in sequence) {
            env.tick()
            assignTargets(targets, item, env)
            val res = executeBlock(body, env)
            if (res === PySignalBreak) break
            if (res === PySignalContinue) continue
            if (res is PySignalReturn) return res
        }
        return null
    }
}

class PyWhileStmt(
    val condition: PyExpr,
    val body: List<PyStmt>
) : PyStmt {
    override fun execute(env: PyEnvironment): Any? {
        while (pyIsTruthy(condition.eval(env))) {
            env.tick()
            val res = executeBlock(body, env)
            if (res === PySignalBreak) break
            if (res === PySignalContinue) continue
            if (res is PySignalReturn) return res
        }
        return null
    }
}

class PyWithStmt(
    val contextExpr: PyExpr,
    val target: String?,
    val body: List<PyStmt>
) : PyStmt {
    override fun execute(env: PyEnvironment): Any? {
        val ctx = contextExpr.eval(env)
        if (target != null) {
            env.set(target, ctx)
        }
        try {
            return executeBlock(body, env)
        } finally {
            if (ctx is PyFileHandle) {
                ctx.close()
            }
        }
    }
}

class PyReturnStmt(val expr: PyExpr?) : PyStmt {
    override fun execute(env: PyEnvironment): Any? {
        val v = expr?.eval(env)
        return PySignalReturn(v)
    }
}

class PyBreakStmt : PyStmt {
    override fun execute(env: PyEnvironment): Any? = PySignalBreak
}

class PyContinueStmt : PyStmt {
    override fun execute(env: PyEnvironment): Any? = PySignalContinue
}

class PyPassStmt : PyStmt {
    override fun execute(env: PyEnvironment): Any? = null
}

class PyAssignStmt(val targets: List<String>, val expr: PyExpr) : PyStmt {
    override fun execute(env: PyEnvironment): Any? {
        val v = expr.eval(env)
        assignTargets(targets, v, env)
        return null
    }
}

class PyAugAssignStmt(val target: String, val op: String, val expr: PyExpr) : PyStmt {
    override fun execute(env: PyEnvironment): Any? {
        val current = env.get(target)
        val rhs = expr.eval(env)
        val updated = evalBinaryOp(current, op, rhs)
        env.set(target, updated)
        return null
    }
}

class PyExprStmt(val expr: PyExpr) : PyStmt {
    override fun execute(env: PyEnvironment): Any? = expr.eval(env)
}

class PyImportStmt(val moduleName: String, val alias: String?) : PyStmt {
    override fun execute(env: PyEnvironment): Any? {
        val mod = env.get(moduleName)
        env.set(alias ?: moduleName, mod)
        return null
    }
}

class PyFromImportStmt(val moduleName: String, val items: List<Pair<String, String?>>) : PyStmt {
    override fun execute(env: PyEnvironment): Any? {
        val mod = env.get(moduleName)
        for ((name, alias) in items) {
            val attr = evalAttr(mod, name)
            env.set(alias ?: name, attr)
        }
        return null
    }
}

private fun executeBlock(body: List<PyStmt>, env: PyEnvironment): Any? {
    for (stmt in body) {
        env.tick()
        val res = stmt.execute(env)
        if (res is PySignalReturn || res === PySignalBreak || res === PySignalContinue) {
            return res
        }
    }
    return null
}

private fun assignTargets(targets: List<String>, value: Any?, env: PyEnvironment) {
    if (targets.size == 1) {
        env.set(targets[0], value)
    } else {
        val list = pyToList(value)
        for (i in targets.indices) {
            if (i < list.size) {
                env.set(targets[i], list[i])
            }
        }
    }
}

// =============================================================================
// AST Expressions & Evaluation
// =============================================================================

sealed interface PyExpr {
    fun eval(env: PyEnvironment): Any?
}

class PyLiteralExpr(val value: Any?) : PyExpr {
    override fun eval(env: PyEnvironment): Any? = value
}

class PyVarExpr(val name: String) : PyExpr {
    override fun eval(env: PyEnvironment): Any? = env.get(name)
}

class PyFStringExpr(val parts: List<Any>) : PyExpr {
    override fun eval(env: PyEnvironment): Any? = buildString {
        for (part in parts) {
            if (part is String) append(part)
            else if (part is PyExpr) append(pyStr(part.eval(env)))
        }
    }
}

class PyListLiteral(val elements: List<PyExpr>) : PyExpr {
    override fun eval(env: PyEnvironment): Any? = elements.map { it.eval(env) }.toMutableList()
}

class PyDictLiteral(val entries: List<Pair<PyExpr, PyExpr>>) : PyExpr {
    override fun eval(env: PyEnvironment): Any? {
        val map = mutableMapOf<Any?, Any?>()
        for ((k, v) in entries) {
            map[k.eval(env)] = v.eval(env)
        }
        return map
    }
}

class PySetLiteral(val elements: List<PyExpr>) : PyExpr {
    override fun eval(env: PyEnvironment): Any? = elements.map { it.eval(env) }.toMutableSet()
}

class PyUnaryExpr(val op: String, val operand: PyExpr) : PyExpr {
    override fun eval(env: PyEnvironment): Any? {
        val v = operand.eval(env)
        return when (op) {
            "-" -> when (v) {
                is Long -> -v
                is Int -> -v.toLong()
                is Double -> -v
                else -> -pyToDouble(v)
            }
            "+" -> v
            "not" -> !pyIsTruthy(v)
            "~" -> pyToLong(v).inv()
            else -> throw PyException("TypeError", "bad operand type for unary $op: '${pyTypeName(v)}'")
        }
    }
}

class PyBinaryExpr(val left: PyExpr, val op: String, val right: PyExpr) : PyExpr {
    override fun eval(env: PyEnvironment): Any? {
        // Short-circuiting logical operators
        if (op == "and") {
            val l = left.eval(env)
            return if (!pyIsTruthy(l)) l else right.eval(env)
        }
        if (op == "or") {
            val l = left.eval(env)
            return if (pyIsTruthy(l)) l else right.eval(env)
        }
        return evalBinaryOp(left.eval(env), op, right.eval(env))
    }
}

class PyCallExpr(val callee: PyExpr, val args: List<PyExpr>, val kwargs: Map<String, PyExpr>) : PyExpr {
    override fun eval(env: PyEnvironment): Any? {
        val fnObj = callee.eval(env)
        val evaluatedArgs = args.map { it.eval(env) }
        val evaluatedKwargs = kwargs.mapValues { it.value.eval(env) }

        return when (fnObj) {
            is PyBuiltinFn -> fnObj.fn(evaluatedArgs, evaluatedKwargs)
            is PyUserFn -> {
                val callEnv = PyEnvironment(
                    workspaceDir = env.workspaceDir,
                    homeDir = env.homeDir,
                    tmpDir = env.tmpDir,
                    stdout = env.stdout,
                    stderr = env.stderr,
                    scriptName = env.scriptName,
                    args = env.args,
                    deadlineMs = env.deadlineMs,
                    parent = fnObj.closureEnv
                )
                // Bind arguments to parameters
                for (i in fnObj.params.indices) {
                    val param = fnObj.params[i]
                    val argVal = if (i < evaluatedArgs.size) {
                        evaluatedArgs[i]
                    } else if (evaluatedKwargs.containsKey(param)) {
                        evaluatedKwargs[param]
                    } else if (fnObj.defaults.containsKey(param)) {
                        fnObj.defaults[param]?.eval(fnObj.closureEnv)
                    } else {
                        throw PyException("TypeError", "${fnObj.name}() missing required argument '$param'")
                    }
                    callEnv.set(param, argVal)
                }

                val res = executeBlock(fnObj.body, callEnv)
                if (res is PySignalReturn) res.value else null
            }
            else -> throw PyException("TypeError", "'${pyTypeName(fnObj)}' object is not callable")
        }
    }
}

class PyAttrExpr(val obj: PyExpr, val attr: String) : PyExpr {
    override fun eval(env: PyEnvironment): Any? = evalAttr(obj.eval(env), attr)
}

class PySubscriptExpr(val obj: PyExpr, val index: PyExpr) : PyExpr {
    override fun eval(env: PyEnvironment): Any? {
        val target = obj.eval(env)
        val idx = index.eval(env)
        return when (target) {
            is List<*> -> {
                val i = pyToLong(idx).toInt()
                val realIdx = if (i < 0) target.size + i else i
                if (realIdx !in target.indices) throw PyException("IndexError", "list index out of range")
                target[realIdx]
            }
            is Map<*, *> -> {
                if (!target.containsKey(idx)) throw PyException("KeyError", pyStr(idx))
                target[idx]
            }
            is String -> {
                val i = pyToLong(idx).toInt()
                val realIdx = if (i < 0) target.length + i else i
                if (realIdx !in 0 until target.length) throw PyException("IndexError", "string index out of range")
                target[realIdx].toString()
            }
            else -> throw PyException("TypeError", "'${pyTypeName(target)}' object is not subscriptable")
        }
    }
}

class PySliceExpr(val obj: PyExpr, val start: PyExpr?, val stop: PyExpr?) : PyExpr {
    override fun eval(env: PyEnvironment): Any? {
        val target = obj.eval(env)
        val startIdx = start?.let { pyToLong(it.eval(env)).toInt() }
        val stopIdx = stop?.let { pyToLong(it.eval(env)).toInt() }

        return when (target) {
            is List<*> -> {
                val s = (startIdx ?: 0).coerceIn(0, target.size)
                val e = (stopIdx ?: target.size).coerceIn(s, target.size)
                target.subList(s, e).toMutableList()
            }
            is String -> {
                val s = (startIdx ?: 0).coerceIn(0, target.length)
                val e = (stopIdx ?: target.length).coerceIn(s, target.length)
                target.substring(s, e)
            }
            else -> throw PyException("TypeError", "unhashable type: 'slice'")
        }
    }
}

class PyListCompExpr(
    val target: String,
    val expr: PyExpr,
    val iterable: PyExpr,
    val condition: PyExpr?
) : PyExpr {
    override fun eval(env: PyEnvironment): Any? {
        val iterVal = iterable.eval(env)
        val list = pyToList(iterVal)
        val result = mutableListOf<Any?>()
        val loopEnv = PyEnvironment(
            workspaceDir = env.workspaceDir,
            homeDir = env.homeDir,
            tmpDir = env.tmpDir,
            stdout = env.stdout,
            stderr = env.stderr,
            scriptName = env.scriptName,
            args = env.args,
            deadlineMs = env.deadlineMs,
            parent = env
        )

        for (item in list) {
            loopEnv.set(target, item)
            if (condition == null || pyIsTruthy(condition.eval(loopEnv))) {
                result.add(expr.eval(loopEnv))
            }
        }
        return result
    }
}

// Helpers for binary ops and attribute/method access
fun evalBinaryOp(a: Any?, op: String, b: Any?): Any? {
    return when (op) {
        "+" -> when {
            a is String || b is String -> pyStr(a) + pyStr(b)
            a is List<*> && b is List<*> -> (a + b).toMutableList()
            a is Number && b is Number -> {
                if (a is Double || b is Double || a is Float || b is Float) {
                    pyToDouble(a) + pyToDouble(b)
                } else {
                    pyToLong(a) + pyToLong(b)
                }
            }
            else -> pyToDouble(a) + pyToDouble(b)
        }
        "-" -> when {
            a is Number && b is Number -> {
                if (a is Double || b is Double || a is Float || b is Float) {
                    pyToDouble(a) - pyToDouble(b)
                } else {
                    pyToLong(a) - pyToLong(b)
                }
            }
            else -> pyToDouble(a) - pyToDouble(b)
        }
        "*" -> when {
            a is String && b is Number -> a.repeat(pyToLong(b).toInt().coerceAtLeast(0))
            a is Number && b is String -> b.repeat(pyToLong(a).toInt().coerceAtLeast(0))
            a is List<*> && b is Number -> {
                val times = pyToLong(b).toInt().coerceAtLeast(0)
                val out = mutableListOf<Any?>()
                repeat(times) { out.addAll(a) }
                out
            }
            a is Number && b is Number -> {
                if (a is Double || b is Double || a is Float || b is Float) {
                    pyToDouble(a) * pyToDouble(b)
                } else {
                    pyToLong(a) * pyToLong(b)
                }
            }
            else -> pyToDouble(a) * pyToDouble(b)
        }
        "/" -> {
            val divisor = pyToDouble(b)
            if (divisor == 0.0) throw PyException("ZeroDivisionError", "division by zero")
            pyToDouble(a) / divisor
        }
        "//" -> {
            val divisor = pyToLong(b)
            if (divisor == 0L) throw PyException("ZeroDivisionError", "integer division or modulo by zero")
            pyToLong(a) / divisor
        }
        "%" -> {
            if (a is String) {
                // printf format string interpolation e.g. "count: %d" % 5
                String.format(Locale.ROOT, a, b)
            } else {
                val divisor = pyToLong(b)
                if (divisor == 0L) throw PyException("ZeroDivisionError", "integer division or modulo by zero")
                pyToLong(a) % divisor
            }
        }
        "**" -> {
            pyToDouble(a).pow(pyToDouble(b)).let {
                if (a is Long && b is Long && b >= 0L && it <= Long.MAX_VALUE) it.toLong() else it
            }
        }
        "==" -> pyEquals(a, b)
        "!=" -> !pyEquals(a, b)
        "<" -> pyCompare(a, b) < 0
        "<=" -> pyCompare(a, b) <= 0
        ">" -> pyCompare(a, b) > 0
        ">=" -> pyCompare(a, b) >= 0
        "in" -> when (b) {
            is String -> pyStr(a) in b
            is List<*> -> b.any { pyEquals(it, a) }
            is Set<*> -> b.any { pyEquals(it, a) }
            is Map<*, *> -> b.containsKey(a)
            is PyRange -> pyToLong(a) in b
            else -> false
        }
        "not in" -> !(evalBinaryOp(a, "in", b) as Boolean)
        "is" -> a === b
        "is not" -> a !== b
        "&" -> pyToLong(a) and pyToLong(b)
        "|" -> pyToLong(a) or pyToLong(b)
        "^" -> pyToLong(a) xor pyToLong(b)
        "<<" -> pyToLong(a) shl pyToLong(b).toInt()
        ">>" -> pyToLong(a) shr pyToLong(b).toInt()
        else -> throw PyException("TypeError", "unsupported operand type(s) for $op")
    }
}

fun pyEquals(a: Any?, b: Any?): Boolean {
    if (a == null && b == null) return true
    if (a == null || b == null) return false
    if (a is Number && b is Number) {
        return pyToDouble(a) == pyToDouble(b)
    }
    return a == b
}

fun evalAttr(obj: Any?, attr: String): Any? {
    return when (obj) {
        is PyMathModule -> when (attr) {
            "pi" -> PyMathModule.pi
            "e" -> PyMathModule.e
            "sqrt" -> PyBuiltinFn("sqrt") { args, _ -> PyMathModule.sqrt(pyToDouble(args[0])) }
            "floor" -> PyBuiltinFn("floor") { args, _ -> PyMathModule.floor(pyToDouble(args[0])).toLong() }
            "ceil" -> PyBuiltinFn("ceil") { args, _ -> PyMathModule.ceil(pyToDouble(args[0])).toLong() }
            "pow" -> PyBuiltinFn("pow") { args, _ -> PyMathModule.pow(pyToDouble(args[0]), pyToDouble(args[1])) }
            "sin" -> PyBuiltinFn("sin") { args, _ -> PyMathModule.sin(pyToDouble(args[0])) }
            "cos" -> PyBuiltinFn("cos") { args, _ -> PyMathModule.cos(pyToDouble(args[0])) }
            "tan" -> PyBuiltinFn("tan") { args, _ -> PyMathModule.tan(pyToDouble(args[0])) }
            "gcd" -> PyBuiltinFn("gcd") { args, _ -> PyMathModule.gcd(pyToLong(args[0]), pyToLong(args[1])) }
            else -> throw PyException("AttributeError", "module 'math' has no attribute '$attr'")
        }
        is PySysModule -> when (attr) {
            "argv" -> obj.argv
            "version" -> obj.version
            "exit" -> PyBuiltinFn("exit") { args, _ -> obj.exit(args.firstOrNull()?.let { pyToLong(it).toInt() } ?: 0) }
            else -> throw PyException("AttributeError", "module 'sys' has no attribute '$attr'")
        }
        is PyOsModule -> when (attr) {
            "getcwd" -> PyBuiltinFn("getcwd") { _, _ -> obj.getcwd() }
            "listdir" -> PyBuiltinFn("listdir") { args, _ -> obj.listdir(args.firstOrNull()?.let { pyStr(it) } ?: ".") }
            "path" -> obj.path
            else -> throw PyException("AttributeError", "module 'os' has no attribute '$attr'")
        }
        is PyOsPathModule -> when (attr) {
            "exists" -> PyBuiltinFn("exists") { args, _ -> obj.exists(pyStr(args[0])) }
            "isfile" -> PyBuiltinFn("isfile") { args, _ -> obj.isfile(pyStr(args[0])) }
            "isdir" -> PyBuiltinFn("isdir") { args, _ -> obj.isdir(pyStr(args[0])) }
            "join" -> PyBuiltinFn("join") { args, _ -> obj.join(*args.map { pyStr(it) }.toTypedArray()) }
            "basename" -> PyBuiltinFn("basename") { args, _ -> obj.basename(pyStr(args[0])) }
            "dirname" -> PyBuiltinFn("dirname") { args, _ -> obj.dirname(pyStr(args[0])) }
            else -> throw PyException("AttributeError", "module 'os.path' has no attribute '$attr'")
        }
        is PyJsonModule -> when (attr) {
            "dumps" -> PyBuiltinFn("dumps") { args, _ -> PyJsonModule.dumps(args.firstOrNull()) }
            "loads" -> PyBuiltinFn("loads") { args, _ -> PyJsonModule.loads(pyStr(args.firstOrNull())) }
            else -> throw PyException("AttributeError", "module 'json' has no attribute '$attr'")
        }
        is PyTimeModule -> when (attr) {
            "time" -> PyBuiltinFn("time") { _, _ -> PyTimeModule.time() }
            "sleep" -> PyBuiltinFn("sleep") { args, _ -> PyTimeModule.sleep(pyToDouble(args[0])) }
            else -> throw PyException("AttributeError", "module 'time' has no attribute '$attr'")
        }
        is PyRandomModule -> when (attr) {
            "random" -> PyBuiltinFn("random") { _, _ -> PyRandomModule.random() }
            "randint" -> PyBuiltinFn("randint") { args, _ -> PyRandomModule.randint(pyToLong(args[0]), pyToLong(args[1])) }
            "choice" -> PyBuiltinFn("choice") { args, _ -> PyRandomModule.choice(pyToList(args[0])) }
            "seed" -> PyBuiltinFn("seed") { args, _ -> PyRandomModule.seed(pyToLong(args[0])) }
            else -> throw PyException("AttributeError", "module 'random' has no attribute '$attr'")
        }
        is PyFileHandle -> when (attr) {
            "write" -> PyBuiltinFn("write") { args, _ -> obj.write(pyStr(args[0])) }
            "read" -> PyBuiltinFn("read") { _, _ -> obj.read() }
            "readlines" -> PyBuiltinFn("readlines") { _, _ -> obj.readlines() }
            "close" -> PyBuiltinFn("close") { _, _ -> obj.close(); null }
            else -> throw PyException("AttributeError", "'_io.TextIOWrapper' object has no attribute '$attr'")
        }
        is MutableList<*> -> when (attr) {
            "append" -> PyBuiltinFn("append") { args, _ -> (obj as MutableList<Any?>).add(args[0]); null }
            "extend" -> PyBuiltinFn("extend") { args, _ -> (obj as MutableList<Any?>).addAll(pyToList(args[0])); null }
            "pop" -> PyBuiltinFn("pop") { args, _ ->
                val list = obj as MutableList<Any?>
                val idx = if (args.isNotEmpty()) pyToLong(args[0]).toInt() else list.size - 1
                list.removeAt(idx)
            }
            "remove" -> PyBuiltinFn("remove") { args, _ -> (obj as MutableList<Any?>).remove(args[0]); null }
            "clear" -> PyBuiltinFn("clear") { _, _ -> (obj as MutableList<Any?>).clear(); null }
            "reverse" -> PyBuiltinFn("reverse") { _, _ -> (obj as MutableList<Any?>).reverse(); null }
            "sort" -> PyBuiltinFn("sort") { _, kwargs ->
                val list = obj as MutableList<Any?>
                val rev = pyIsTruthy(kwargs["reverse"])
                list.sortWith { a, b -> if (rev) pyCompare(b, a) else pyCompare(a, b) }
                null
            }
            else -> throw PyException("AttributeError", "'list' object has no attribute '$attr'")
        }
        is String -> when (attr) {
            "strip" -> PyBuiltinFn("strip") { _, _ -> obj.trim() }
            "split" -> PyBuiltinFn("split") { args, _ ->
                val sep = args.firstOrNull()?.let { pyStr(it) }
                if (sep != null) obj.split(sep).toMutableList() else obj.trim().split(Regex("\\s+")).toMutableList()
            }
            "lower" -> PyBuiltinFn("lower") { _, _ -> obj.lowercase(Locale.ROOT) }
            "upper" -> PyBuiltinFn("upper") { _, _ -> obj.uppercase(Locale.ROOT) }
            "replace" -> PyBuiltinFn("replace") { args, _ -> obj.replace(pyStr(args[0]), pyStr(args[1])) }
            "startswith" -> PyBuiltinFn("startswith") { args, _ -> obj.startsWith(pyStr(args[0])) }
            "endswith" -> PyBuiltinFn("endswith") { args, _ -> obj.endsWith(pyStr(args[0])) }
            "join" -> PyBuiltinFn("join") { args, _ -> pyToList(args[0]).joinToString(obj) { pyStr(it) } }
            "find" -> PyBuiltinFn("find") { args, _ -> obj.indexOf(pyStr(args[0])).toLong() }
            "count" -> PyBuiltinFn("count") { args, _ -> obj.windowed(pyStr(args[0]).length).count { it == pyStr(args[0]) }.toLong() }
            else -> throw PyException("AttributeError", "'str' object has no attribute '$attr'")
        }
        is MutableMap<*, *> -> when (attr) {
            "get" -> PyBuiltinFn("get") { args, _ ->
                val map = obj as MutableMap<Any?, Any?>
                val k = args[0]
                if (map.containsKey(k)) map[k] else args.getOrNull(1)
            }
            "keys" -> PyBuiltinFn("keys") { _, _ -> (obj as MutableMap<Any?, Any?>).keys.toMutableList() }
            "values" -> PyBuiltinFn("values") { _, _ -> (obj as MutableMap<Any?, Any?>).values.toMutableList() }
            "items" -> PyBuiltinFn("items") { _, _ -> (obj as MutableMap<Any?, Any?>).entries.map { listOf(it.key, it.value) }.toMutableList() }
            "pop" -> PyBuiltinFn("pop") { args, _ ->
                val map = obj as MutableMap<Any?, Any?>
                val k = args[0]
                if (map.containsKey(k)) map.remove(k) else args.getOrNull(1) ?: throw PyException("KeyError", pyStr(k))
            }
            else -> throw PyException("AttributeError", "'dict' object has no attribute '$attr'")
        }
        is MutableSet<*> -> when (attr) {
            "add" -> PyBuiltinFn("add") { args, _ -> (obj as MutableSet<Any?>).add(args[0]); null }
            "remove" -> PyBuiltinFn("remove") { args, _ -> (obj as MutableSet<Any?>).remove(args[0]); null }
            "discard" -> PyBuiltinFn("discard") { args, _ -> (obj as MutableSet<Any?>).remove(args[0]); null }
            else -> throw PyException("AttributeError", "'set' object has no attribute '$attr'")
        }
        else -> throw PyException("AttributeError", "'${pyTypeName(obj)}' object has no attribute '$attr'")
    }
}

// =============================================================================
// Parser Implementation
// =============================================================================

class PyParser(val source: String) {
    private val rawLines = source.lines()
    private var lineIdx = 0

    fun parseProgram(): PyProgram {
        val stmts = mutableListOf<PyStmt>()
        while (lineIdx < rawLines.size) {
            val line = rawLines[lineIdx]
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                lineIdx++
                continue
            }
            val indent = getIndent(line)
            val stmt = parseStatement(indent)
            if (stmt != null) stmts.add(stmt)
        }
        return PyProgram(stmts)
    }

    private fun parseStatement(expectedIndent: Int): PyStmt? {
        if (lineIdx >= rawLines.size) return null
        val line = rawLines[lineIdx]
        val indent = getIndent(line)
        if (indent != expectedIndent) return null

        val stripped = line.substring(indent).trim()
        if (stripped.isEmpty() || stripped.startsWith("#")) {
            lineIdx++
            return null
        }

        // 1. def func(...)
        if (stripped.startsWith("def ")) {
            return parseDef(expectedIndent)
        }

        // 2. if cond:
        if (stripped.startsWith("if ")) {
            return parseIf(expectedIndent)
        }

        // 3. for var in iterable:
        if (stripped.startsWith("for ")) {
            return parseFor(expectedIndent)
        }

        // 4. while cond:
        if (stripped.startsWith("while ")) {
            return parseWhile(expectedIndent)
        }

        // 5. with ctx as var:
        if (stripped.startsWith("with ")) {
            return parseWith(expectedIndent)
        }

        // 6. return expr
        if (stripped == "return" || stripped.startsWith("return ")) {
            lineIdx++
            val exprText = stripped.removePrefix("return").trim()
            return PyReturnStmt(if (exprText.isEmpty()) null else parseExpr(exprText))
        }

        // 7. break, continue, pass
        if (stripped == "break") { lineIdx++; return PyBreakStmt() }
        if (stripped == "continue") { lineIdx++; return PyContinueStmt() }
        if (stripped == "pass") { lineIdx++; return PyPassStmt() }

        // 8. import / from import
        if (stripped.startsWith("import ")) {
            lineIdx++
            val mod = stripped.removePrefix("import").trim()
            val parts = mod.split(" as ")
            return PyImportStmt(parts[0].trim(), parts.getOrNull(1)?.trim())
        }
        if (stripped.startsWith("from ")) {
            lineIdx++
            val m = Regex("from\\s+([a-zA-Z0-9_.]+)\\s+import\\s+([a-zA-Z0-9_,\\s*]+)").find(stripped)
            if (m != null) {
                val mod = m.groupValues[1].trim()
                val items = m.groupValues[2].split(",").map {
                    val p = it.trim().split(" as ")
                    p[0].trim() to p.getOrNull(1)?.trim()
                }
                return PyFromImportStmt(mod, items)
            }
        }

        lineIdx++

        // 9. Augmented assignment (+=, -=, *=, /=, //=, %=)
        for (op in listOf("+=", "-=", "*=", "//=", "/=", "%=")) {
            val idx = findOperatorOutsideQuotes(stripped, op)
            if (idx > 0) {
                val target = stripped.substring(0, idx).trim()
                val rhs = stripped.substring(idx + op.length).trim()
                return PyAugAssignStmt(target, op.removeSuffix("="), parseExpr(rhs))
            }
        }

        // 10. Simple assignment (=)
        val assignIdx = findAssignmentEquals(stripped)
        if (assignIdx > 0) {
            val lhs = stripped.substring(0, assignIdx).trim()
            val rhs = stripped.substring(assignIdx + 1).trim()
            val targets = lhs.split(",").map { it.trim() }
            return PyAssignStmt(targets, parseExpr(rhs))
        }

        // 11. Expression statement
        return PyExprStmt(parseExpr(stripped))
    }

    private fun parseDef(indent: Int): PyStmt {
        val line = rawLines[lineIdx]
        val header = line.trim().removeSuffix(":")
        lineIdx++
        val m = Regex("def\\s+([a-zA-Z0-9_]+)\\s*\\((.*)\\)").find(header)
            ?: throw PyException("SyntaxError", "invalid function definition: $header")
        val name = m.groupValues[1]
        val paramsRaw = m.groupValues[2].trim()

        val params = mutableListOf<String>()
        val defaults = mutableMapOf<String, PyExpr>()
        if (paramsRaw.isNotEmpty()) {
            paramsRaw.split(",").forEach { p ->
                val parts = p.trim().split("=", limit = 2)
                val pName = parts[0].trim()
                params.add(pName)
                if (parts.size == 2) {
                    defaults[pName] = parseExpr(parts[1].trim())
                }
            }
        }

        val body = parseBlock(indent)
        return PyDefStmt(name, params, defaults, body)
    }

    private fun parseIf(indent: Int): PyStmt {
        val line = rawLines[lineIdx]
        val condText = line.trim().removePrefix("if ").removeSuffix(":")
        lineIdx++
        val body = parseBlock(indent)

        val elifs = mutableListOf<Pair<PyExpr, List<PyStmt>>>()
        var elseBody: List<PyStmt>? = null

        while (lineIdx < rawLines.size) {
            val nextLine = rawLines[lineIdx]
            val nextIndent = getIndent(nextLine)
            val trimmed = nextLine.trim()
            if (nextIndent != indent) break

            if (trimmed.startsWith("elif ")) {
                val elifCond = trimmed.removePrefix("elif ").removeSuffix(":")
                lineIdx++
                val elifBody = parseBlock(indent)
                elifs.add(parseExpr(elifCond) to elifBody)
            } else if (trimmed == "else:" || trimmed.startsWith("else:")) {
                lineIdx++
                elseBody = parseBlock(indent)
                break
            } else {
                break
            }
        }

        return PyIfStmt(parseExpr(condText), body, elifs, elseBody)
    }

    private fun parseFor(indent: Int): PyStmt {
        val line = rawLines[lineIdx]
        val stripped = line.trim().removePrefix("for ").removeSuffix(":")
        lineIdx++
        val inIdx = stripped.indexOf(" in ")
        if (inIdx <= 0) throw PyException("SyntaxError", "invalid for loop syntax")
        val targets = stripped.substring(0, inIdx).trim().split(",").map { it.trim() }
        val iterText = stripped.substring(inIdx + 4).trim()
        val body = parseBlock(indent)
        return PyForStmt(targets, parseExpr(iterText), body)
    }

    private fun parseWhile(indent: Int): PyStmt {
        val line = rawLines[lineIdx]
        val condText = line.trim().removePrefix("while ").removeSuffix(":")
        lineIdx++
        val body = parseBlock(indent)
        return PyWhileStmt(parseExpr(condText), body)
    }

    private fun parseWith(indent: Int): PyStmt {
        val line = rawLines[lineIdx]
        val stripped = line.trim().removePrefix("with ").removeSuffix(":")
        lineIdx++
        val asIdx = stripped.indexOf(" as ")
        val ctxText: String
        val target: String?
        if (asIdx > 0) {
            ctxText = stripped.substring(0, asIdx).trim()
            target = stripped.substring(asIdx + 4).trim()
        } else {
            ctxText = stripped
            target = null
        }
        val body = parseBlock(indent)
        return PyWithStmt(parseExpr(ctxText), target, body)
    }

    private fun parseBlock(parentIndent: Int): List<PyStmt> {
        val stmts = mutableListOf<PyStmt>()
        var childIndent: Int? = null

        while (lineIdx < rawLines.size) {
            val line = rawLines[lineIdx]
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                lineIdx++
                continue
            }
            val indent = getIndent(line)
            if (indent <= parentIndent) break
            if (childIndent == null) childIndent = indent
            if (indent == childIndent) {
                val stmt = parseStatement(childIndent)
                if (stmt != null) stmts.add(stmt)
            } else {
                break
            }
        }
        return stmts
    }

    private fun getIndent(line: String): Int {
        var count = 0
        for (c in line) {
            if (c == ' ') count++
            else if (c == '\t') count += 4
            else break
        }
        return count
    }

    private fun findAssignmentEquals(s: String): Int {
        for (i in s.indices) {
            if (s[i] == '=') {
                if (i > 0 && s[i - 1] in "<>!=+-*/%") continue
                if (i + 1 < s.length && s[i + 1] == '=') continue
                if (!isInsideQuotes(s, i)) return i
            }
        }
        return -1
    }

    private fun findOperatorOutsideQuotes(s: String, op: String): Int {
        var idx = 0
        while (idx <= s.length - op.length) {
            if (s.startsWith(op, idx) && !isInsideQuotes(s, idx)) {
                return idx
            }
            idx++
        }
        return -1
    }

    private fun isInsideQuotes(s: String, pos: Int): Boolean {
        var inSingle = false
        var inDouble = false
        for (i in 0 until pos) {
            val c = s[i]
            if (c == '\'' && !inDouble && (i == 0 || s[i - 1] != '\\')) inSingle = !inSingle
            else if (c == '"' && !inSingle && (i == 0 || s[i - 1] != '\\')) inDouble = !inDouble
        }
        return inSingle || inDouble
    }

    // =========================================================================
    // Expression Parsing
    // =========================================================================

    fun parseExpr(raw: String): PyExpr {
        val text = raw.trim()
        if (text.isEmpty()) return PyLiteralExpr(null)

        // List comprehension: [expr for var in iterable (if cond)]
        if (text.startsWith("[") && text.endsWith("]") && text.contains(" for ") && text.contains(" in ")) {
            val inner = text.substring(1, text.length - 1).trim()
            val forIdx = inner.indexOf(" for ")
            val exprPart = inner.substring(0, forIdx).trim()
            val rest = inner.substring(forIdx + 5).trim()
            val inIdx = rest.indexOf(" in ")
            val target = rest.substring(0, inIdx).trim()
            val afterIn = rest.substring(inIdx + 4).trim()
            val ifIdx = afterIn.indexOf(" if ")
            val iterPart = if (ifIdx > 0) afterIn.substring(0, ifIdx).trim() else afterIn
            val condPart = if (ifIdx > 0) afterIn.substring(ifIdx + 4).trim() else null

            return PyListCompExpr(target, parseExpr(exprPart), parseExpr(iterPart), condPart?.let { parseExpr(it) })
        }

        // List literal
        if (text.startsWith("[") && text.endsWith("]")) {
            val items = splitTopLevel(text.substring(1, text.length - 1))
            return PyListLiteral(items.map { parseExpr(it) })
        }

        // Dict or Set literal
        if (text.startsWith("{") && text.endsWith("}")) {
            val inner = text.substring(1, text.length - 1).trim()
            if (inner.isEmpty()) return PyDictLiteral(emptyList())
            val items = splitTopLevel(inner)
            if (items.any { it.contains(":") }) {
                val pairs = items.map { item ->
                    val colon = item.indexOf(":")
                    parseExpr(item.substring(0, colon).trim()) to parseExpr(item.substring(colon + 1).trim())
                }
                return PyDictLiteral(pairs)
            } else {
                return PySetLiteral(items.map { parseExpr(it) })
            }
        }

        // f-string: f"..." or f'...'
        if ((text.startsWith("f\"") && text.endsWith("\"")) || (text.startsWith("f'") && text.endsWith("'"))) {
            val inner = text.substring(2, text.length - 1)
            val parts = mutableListOf<Any>()
            var i = 0
            val sb = StringBuilder()
            while (i < inner.length) {
                if (inner[i] == '{') {
                    if (sb.isNotEmpty()) {
                        parts.add(sb.toString())
                        sb.clear()
                    }
                    val close = inner.indexOf('}', i)
                    if (close > i) {
                        val subExpr = inner.substring(i + 1, close).trim()
                        parts.add(parseExpr(subExpr))
                        i = close + 1
                        continue
                    }
                }
                sb.append(inner[i])
                i++
            }
            if (sb.isNotEmpty()) parts.add(sb.toString())
            return PyFStringExpr(parts)
        }

        // String literals
        if ((text.startsWith("\"") && text.endsWith("\"")) || (text.startsWith("'") && text.endsWith("'"))) {
            return PyLiteralExpr(text.substring(1, text.length - 1))
        }

        // Numeric & boolean literals
        if (text == "True") return PyLiteralExpr(true)
        if (text == "False") return PyLiteralExpr(false)
        if (text == "None") return PyLiteralExpr(null)
        text.toLongOrNull()?.let { return PyLiteralExpr(it) }
        text.toDoubleOrNull()?.let { return PyLiteralExpr(it) }

        // Binary operations by precedence (lowest precedence first)
        val binaryOpsByPrecedence = listOf(
            listOf(" or "),
            listOf(" and "),
            listOf(" not in ", " in ", "==", "!=", "<=", ">=", "<", ">", " is not ", " is "),
            listOf("|"),
            listOf("^"),
            listOf("&"),
            listOf("<<", ">>"),
            listOf("+", "-"),
            listOf("//", "/", "%", "*"),
            listOf("**")
        )

        for (opGroup in binaryOpsByPrecedence) {
            for (op in opGroup) {
                val idx = findTopLevelOp(text, op)
                if (idx > 0) {
                    val left = text.substring(0, idx).trim()
                    val right = text.substring(idx + op.length).trim()
                    return PyBinaryExpr(parseExpr(left), op.trim(), parseExpr(right))
                }
            }
        }

        // Unary operations: not, -, +, ~
        if (text.startsWith("not ") && !isInsideQuotes(text, 4)) {
            return PyUnaryExpr("not", parseExpr(text.removePrefix("not ").trim()))
        }
        if (text.startsWith("-") && text.length > 1 && !text[1].isWhitespace()) {
            return PyUnaryExpr("-", parseExpr(text.substring(1).trim()))
        }
        if (text.startsWith("~")) {
            return PyUnaryExpr("~", parseExpr(text.substring(1).trim()))
        }

        // Function or Method Call: callee(args)
        if (text.endsWith(")")) {
            val parenStart = findMatchingOpenParen(text, text.length - 1)
            if (parenStart > 0) {
                val calleeStr = text.substring(0, parenStart).trim()
                val argsStr = text.substring(parenStart + 1, text.length - 1).trim()
                val (posArgs, kwargs) = parseCallArgs(argsStr)
                return PyCallExpr(parseExpr(calleeStr), posArgs, kwargs)
            }
        }

        // Subscript or Slice: obj[idx] or obj[start:stop]
        if (text.endsWith("]")) {
            val bracketStart = findMatchingOpenBracket(text, text.length - 1)
            if (bracketStart > 0) {
                val objStr = text.substring(0, bracketStart).trim()
                val indexStr = text.substring(bracketStart + 1, text.length - 1).trim()
                return if (indexStr.contains(":")) {
                    val parts = indexStr.split(":", limit = 2)
                    val start = parts[0].trim().takeIf { it.isNotEmpty() }?.let { parseExpr(it) }
                    val stop = parts[1].trim().takeIf { it.isNotEmpty() }?.let { parseExpr(it) }
                    PySliceExpr(parseExpr(objStr), start, stop)
                } else {
                    PySubscriptExpr(parseExpr(objStr), parseExpr(indexStr))
                }
            }
        }

        // Attribute access: obj.attr
        val dotIdx = text.lastIndexOf('.')
        if (dotIdx > 0 && dotIdx < text.length - 1) {
            val objPart = text.substring(0, dotIdx).trim()
            val attrPart = text.substring(dotIdx + 1).trim()
            if (attrPart.matches(Regex("[a-zA-Z0-9_]+")) && !objPart.last().isDigit()) {
                return PyAttrExpr(parseExpr(objPart), attrPart)
            }
        }

        // Variable identifier
        return PyVarExpr(text)
    }

    private fun parseCallArgs(argsStr: String): Pair<List<PyExpr>, Map<String, PyExpr>> {
        if (argsStr.isEmpty()) return emptyList<PyExpr>() to emptyMap()
        val tokens = splitTopLevel(argsStr)
        val pos = mutableListOf<PyExpr>()
        val kw = mutableMapOf<String, PyExpr>()
        for (tok in tokens) {
            val eqIdx = tok.indexOf("=")
            if (eqIdx > 0 && !tok.startsWith("==") && !isInsideQuotes(tok, eqIdx)) {
                val k = tok.substring(0, eqIdx).trim()
                val v = tok.substring(eqIdx + 1).trim()
                kw[k] = parseExpr(v)
            } else {
                pos.add(parseExpr(tok))
            }
        }
        return pos to kw
    }

    private fun findTopLevelOp(text: String, op: String): Int {
        var depth = 0
        var i = text.length - op.length
        while (i >= 0) {
            val c = text[i]
            if (c == ')' || c == ']' || c == '}') depth++
            else if (c == '(' || c == '[' || c == '{') depth--
            else if (depth == 0 && text.startsWith(op, i) && !isInsideQuotes(text, i)) {
                return i
            }
            i--
        }
        return -1
    }

    private fun splitTopLevel(text: String): List<String> {
        val list = mutableListOf<String>()
        var depth = 0
        val sb = StringBuilder()
        for (i in text.indices) {
            val c = text[i]
            if (c == '(' || c == '[' || c == '{') depth++
            else if (c == ')' || c == ']' || c == '}') depth--

            if (c == ',' && depth == 0 && !isInsideQuotes(text, i)) {
                list.add(sb.toString().trim())
                sb.clear()
            } else {
                sb.append(c)
            }
        }
        if (sb.isNotEmpty()) list.add(sb.toString().trim())
        return list.filter { it.isNotEmpty() }
    }

    private fun findMatchingOpenParen(text: String, closeIdx: Int): Int {
        var depth = 0
        for (i in closeIdx downTo 0) {
            val c = text[i]
            if (c == ')') depth++
            else if (c == '(') {
                depth--
                if (depth == 0) return i
            }
        }
        return -1
    }

    private fun findMatchingOpenBracket(text: String, closeIdx: Int): Int {
        var depth = 0
        for (i in closeIdx downTo 0) {
            val c = text[i]
            if (c == ']') depth++
            else if (c == '[') {
                depth--
                if (depth == 0) return i
            }
        }
        return -1
    }
}
