package com.dmgallery.campfire

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStreamWriter

data class UciInfo(
    val depth: Int = 0,
    val multipv: Int = 1,
    val scoreCp: Int? = null,
    val scoreMate: Int? = null,
    val nodes: Long = 0L,
    val nps: Long = 0L,
    val wdl: String = "",
    val pv: List<String> = emptyList()
)

data class UciBestMove(
    val bestMove: String, // e.g. "e2e4"
    val ponder: String? = null,
    val lastInfo: UciInfo? = null
)

data class MultiPvInfo(
    val multipv: Int,
    val moveUci: String,
    val pvList: List<String> = emptyList(),
    val depth: Int = 0,
    val scoreCp: Int,
    val isMate: Boolean = false
)

class UciEngine {
    private var process: Process? = null
    private var writer: BufferedWriter? = null
    private var reader: BufferedReader? = null
    private val mutex = Mutex()
    var isRunning: Boolean = false
        private set

    suspend fun start(binaryFile: File): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (isRunning) shutdownInternal()
            try {
                if (!binaryFile.canExecute()) {
                    binaryFile.setExecutable(true, false)
                }

                val pb = ProcessBuilder(binaryFile.absolutePath)
                    .directory(binaryFile.parentFile ?: File("."))
                    .redirectErrorStream(true)

                val proc = pb.start()
                process = proc
                writer = BufferedWriter(OutputStreamWriter(proc.outputStream))
                reader = BufferedReader(InputStreamReader(proc.inputStream))

                sendLine("uci")
                awaitToken("uciok", timeoutMs = 5000)

                sendLine("isready")
                awaitToken("readyok", timeoutMs = 5000)

                isRunning = true
                true
            } catch (t: Throwable) {
                Log.e("UciEngine", "Failed to start engine binary: ${t.message}", t)
                shutdownInternal()
                false
            }
        }
    }

    suspend fun setOption(name: String, value: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (!isRunning) return@withContext
            sendLine("setoption name $name value $value")
            sendLine("isready")
            awaitToken("readyok", timeoutMs = 3000)
        }
    }

    suspend fun newGame() = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (!isRunning) return@withContext
            sendLine("ucinewgame")
            sendLine("isready")
            awaitToken("readyok", timeoutMs = 3000)
        }
    }

    suspend fun evaluateOrMove(
        fen: String,
        movesUci: List<String> = emptyList(),
        movetimeMs: Int? = null,
        nodes: Int? = null,
        depth: Int? = null,
        initialFen: String? = null,
        onInfo: ((UciInfo) -> Unit)? = null
    ): UciBestMove? = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (!isRunning) return@withContext null

            // Position command
            val startFen = initialFen ?: fen
            val posCmd = buildPositionCommand(startFen, movesUci)
            sendLine(posCmd)

            // Go command
            val goCmd = StringBuilder("go")
            if (movetimeMs != null && movetimeMs > 0) goCmd.append(" movetime $movetimeMs")
            if (nodes != null && nodes > 0) goCmd.append(" nodes $nodes")
            if (depth != null && depth > 0) goCmd.append(" depth $depth")
            if (movetimeMs == null && nodes == null && depth == null) goCmd.append(" movetime 1000")

            sendLine(goCmd.toString())

            var lastInfo: UciInfo? = null
            var bestMove: String? = null
            var ponder: String? = null

            val r = reader ?: return@withContext null

            while (true) {
                val line = r.readLine() ?: break
                Log.d("UciEngine", "Raw engine output: $line")
                val trimmed = line.trim()

                if (trimmed.startsWith("info ")) {
                    val info = parseUciInfoLine(trimmed)
                    lastInfo = info
                    onInfo?.invoke(info)
                } else if (trimmed.startsWith("bestmove ") || trimmed.startsWith("bestmove")) {
                    val parts = trimmed.split(Regex("\\s+"))
                    if (parts.size >= 2 && parts[0] == "bestmove") {
                        val candidate = parts[1].trim()
                        if (candidate.isNotBlank() && candidate != "(none)" && candidate != "null") {
                            bestMove = candidate
                        }
                    }
                    if (parts.size >= 4 && parts[2] == "ponder") {
                        val candidatePonder = parts[3].trim()
                        if (candidatePonder.isNotBlank() && candidatePonder != "(none)") {
                            ponder = candidatePonder
                        }
                    }
                    break
                }
            }

            if (bestMove != null) {
                UciBestMove(bestMove, ponder, lastInfo)
            } else null
        }
    }

    suspend fun evaluateOrMoveMultiPv(
        fen: String,
        movesUci: List<String> = emptyList(),
        multiPvCount: Int = 6,
        depth: Int = 2,
        movetimeMs: Int? = null,
        initialFen: String? = null
    ): List<MultiPvInfo> = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (!isRunning) return@withContext emptyList()

            sendLine("setoption name MultiPV value $multiPvCount")
            sendLine("isready")
            awaitToken("readyok", timeoutMs = 3000)

            val startFen = initialFen ?: fen
            val posCmd = buildPositionCommand(startFen, movesUci)
            sendLine(posCmd)

            val goCmd = "go depth $depth${if (movetimeMs != null) " movetime $movetimeMs" else ""}"
            sendLine(goCmd)

            val pvMap = mutableMapOf<Int, MultiPvInfo>()
            val r = reader ?: return@withContext emptyList()

            while (true) {
                val line = r.readLine() ?: break
                Log.d("UciEngine", "Raw engine output: $line")
                val trimmed = line.trim()

                if (trimmed.startsWith("info ")) {
                    val info = parseUciInfoLine(trimmed)
                    if (info.pv.isNotEmpty()) {
                        val move = info.pv.first()
                        val cp = info.scoreCp ?: if (info.scoreMate != null) (if (info.scoreMate > 0) 10000 - info.scoreMate * 100 else -10000 - info.scoreMate * 100) else 0
                        val existing = pvMap[info.multipv]
                        if (existing == null || info.depth > existing.depth || (info.depth == existing.depth && info.pv.size > existing.pvList.size)) {
                            pvMap[info.multipv] = MultiPvInfo(info.multipv, move, info.pv, info.depth, cp, info.scoreMate != null)
                        }
                    }
                } else if (trimmed.startsWith("bestmove ") || trimmed.startsWith("bestmove")) {
                    break
                }
            }

            // Reset MultiPV back to 1
            sendLine("setoption name MultiPV value 1")
            sendLine("isready")
            awaitToken("readyok", timeoutMs = 3000)

            pvMap.values.sortedBy { it.multipv }
        }
    }

    suspend fun stop() = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (!isRunning) return@withContext
            sendLine("stop")
        }
    }

    suspend fun shutdown() = withContext(Dispatchers.IO) {
        mutex.withLock {
            shutdownInternal()
        }
    }

    fun forceKill() {
        try { process?.destroyForcibly() } catch (_: Exception) {}
        try { writer?.close() } catch (_: Exception) {}
        try { reader?.close() } catch (_: Exception) {}
        writer = null
        reader = null
        process = null
        isRunning = false
    }

    private fun shutdownInternal() {
        try { sendLine("quit") } catch (_: Exception) {}
        try { writer?.close() } catch (_: Exception) {}
        try { reader?.close() } catch (_: Exception) {}
        try { process?.destroy() } catch (_: Exception) {}
        writer = null
        reader = null
        process = null
        isRunning = false
    }

    private fun sendLine(line: String) {
        val w = writer ?: throw IOException("Writer is null")
        Log.d("UciEngine", "Sent command: $line")
        w.write(line)
        w.newLine()
        w.flush()
    }

    private fun awaitToken(token: String, timeoutMs: Long): Boolean {
        val r = reader ?: return false
        val startTime = System.currentTimeMillis()
        while (System.currentTimeMillis() - startTime < timeoutMs) {
            val line = r.readLine() ?: return false
            Log.d("UciEngine", "Raw engine output: $line")
            if (line.trim().startsWith(token)) return true
        }
        return false
    }

    companion object {
        fun buildPositionCommand(initialFen: String?, movesUci: List<String>): String {
            val isStartpos = initialFen.isNullOrBlank() || initialFen == ChessRulesEngine.STARTING_FEN
            val base = if (isStartpos) "position startpos" else "position fen $initialFen"
            return if (movesUci.isEmpty()) {
                base
            } else {
                "$base moves ${movesUci.joinToString(" ")}"
            }
        }

        fun parseUciInfoLine(line: String): UciInfo {
            val tokens = line.trim().split(Regex("\\s+"))
            var depth = 0
            var multipv = 1
            var cp: Int? = null
            var mate: Int? = null
            var nodes = 0L
            var nps = 0L
            var wdl = ""
            val pv = mutableListOf<String>()

            var i = 0
            while (i < tokens.size) {
                when (tokens[i]) {
                    "depth" -> {
                        if (i + 1 < tokens.size) depth = tokens[i + 1].toIntOrNull() ?: 0
                        i += 2
                    }
                    "multipv" -> {
                        if (i + 1 < tokens.size) multipv = tokens[i + 1].toIntOrNull() ?: 1
                        i += 2
                    }
                    "score" -> {
                        if (i + 2 < tokens.size) {
                            when (tokens[i + 1]) {
                                "cp" -> cp = tokens[i + 2].toIntOrNull()
                                "mate" -> mate = tokens[i + 2].toIntOrNull()
                            }
                            i += 3
                        } else { i++ }
                    }
                    "nodes" -> {
                        if (i + 1 < tokens.size) nodes = tokens[i + 1].toLongOrNull() ?: 0L
                        i += 2
                    }
                    "nps" -> {
                        if (i + 1 < tokens.size) nps = tokens[i + 1].toLongOrNull() ?: 0L
                        i += 2
                    }
                    "wdl" -> {
                        if (i + 3 < tokens.size) {
                            wdl = "${tokens[i + 1]}/${tokens[i + 2]}/${tokens[i + 3]}"
                            i += 4
                        } else { i++ }
                    }
                    "pv" -> {
                        i++
                        while (i < tokens.size && tokens[i] !in setOf("depth", "multipv", "score", "nodes", "nps", "wdl", "string", "hashfull", "tbhits")) {
                            pv.add(tokens[i])
                            i++
                        }
                    }
                    else -> i++
                }
            }
            return UciInfo(depth, multipv, cp, mate, nodes, nps, wdl, pv)
        }
    }
}
