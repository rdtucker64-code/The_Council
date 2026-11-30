package com.dmgallery.campfire

import android.content.Context
import java.io.File

object EngineBinaryResolver {

    fun getStockfishBinary(context: Context): File? {
        val nativeDir = File(context.applicationInfo.nativeLibraryDir)
        val libStockfish = File(nativeDir, "libstockfish.so")
        if (libStockfish.exists() && libStockfish.canExecute()) return libStockfish
        if (libStockfish.exists()) {
            val cached = copyToCacheAndMakeExecutable(context, libStockfish, "stockfish.bin")
            if (cached != null && cached.canExecute()) return cached
        }

        // Fallback: check models/chess/ in externalFilesDir or filesDir
        val extFiles = context.getExternalFilesDir(null)
        val candidates = listOfNotNull(
            extFiles?.let { File(it, "models/chess/libstockfish.so") },
            extFiles?.let { File(it, "models/chess/stockfish") },
            File(context.filesDir, "models/chess/libstockfish.so"),
            File(context.filesDir, "models/chess/stockfish")
        )

        for (c in candidates) {
            if (c.exists()) {
                val cached = copyToCacheAndMakeExecutable(context, c, "stockfish.bin")
                if (cached != null && cached.canExecute()) return cached
            }
        }

        return null
    }

    fun getLc0Binary(context: Context): File? {
        val nativeDir = File(context.applicationInfo.nativeLibraryDir)
        val libLc0 = File(nativeDir, "liblc0.so")
        if (libLc0.exists() && libLc0.canExecute()) return libLc0
        if (libLc0.exists()) {
            val cached = copyToCacheAndMakeExecutable(context, libLc0, "lc0.bin")
            if (cached != null && cached.canExecute()) return cached
        }

        val extFiles = context.getExternalFilesDir(null)
        val candidates = listOfNotNull(
            extFiles?.let { File(it, "models/chess/liblc0.so") },
            extFiles?.let { File(it, "models/chess/lc0") },
            File(context.filesDir, "models/chess/liblc0.so"),
            File(context.filesDir, "models/chess/lc0")
        )

        for (c in candidates) {
            if (c.exists()) {
                val cached = copyToCacheAndMakeExecutable(context, c, "lc0.bin")
                if (cached != null && cached.canExecute()) return cached
            }
        }

        return null
    }

    fun getFairyStockfishBinary(context: Context): File? {
        val nativeDir = File(context.applicationInfo.nativeLibraryDir)
        val libFsf = File(nativeDir, "libfairystockfish.so")
        if (libFsf.exists() && libFsf.canExecute()) return libFsf
        if (libFsf.exists()) {
            val cached = copyToCacheAndMakeExecutable(context, libFsf, "fairystockfish.bin")
            if (cached != null && cached.canExecute()) return cached
        }

        val extFiles = context.getExternalFilesDir(null)
        val candidates = listOfNotNull(
            extFiles?.let { File(it, "models/chess/libfairystockfish.so") },
            extFiles?.let { File(it, "models/chess/fairy-stockfish") },
            File(context.filesDir, "models/chess/libfairystockfish.so"),
            File(context.filesDir, "models/chess/fairy-stockfish")
        )

        for (c in candidates) {
            if (c.exists()) {
                val cached = copyToCacheAndMakeExecutable(context, c, "fairystockfish.bin")
                if (cached != null && cached.canExecute()) return cached
            }
        }

        return null
    }

    fun getVariantNnueFile(context: Context, variantPrefix: String): File? {
        val extFiles = context.getExternalFilesDir(null) ?: return null
        val dir = File(extFiles, "models/chess")
        if (!dir.exists()) return null
        return dir.listFiles { _, name ->
            name.startsWith(variantPrefix, ignoreCase = true) && name.endsWith(".nnue", ignoreCase = true)
        }?.firstOrNull()
    }

    private fun copyToCacheAndMakeExecutable(context: Context, source: File, targetName: String): File? {
        return try {
            val cacheFile = File(context.codeCacheDir, targetName)
            if (!cacheFile.exists() || cacheFile.length() != source.length()) {
                source.inputStream().use { input ->
                    cacheFile.outputStream().use { output ->
                        input.copyTo(output)
                    }
                }
            }
            cacheFile.setExecutable(true, false)
            cacheFile
        } catch (_: Exception) {
            null
        }
    }

    fun getDiagnosticMessage(context: Context): String {
        val hasStockfish = getStockfishBinary(context) != null
        val hasLc0 = getLc0Binary(context) != null

        return when {
            hasStockfish && hasLc0 -> "Stockfish & Lc0 binaries available."
            hasStockfish -> "Stockfish binary available. Lc0 binary not found."
            hasLc0 -> "Lc0 binary available. Stockfish binary not found."
            else -> "Native binaries (libstockfish.so / liblc0.so) not found in app native directory. Sideload to models/chess/ or include in jniLibs."
        }
    }
}
