package com.skydive.mobileuse.audio

import java.io.File

/**
 * Pure-Kotlin zip-safety and Vosk model directory validators (zero Android deps, zero regexes).
 */
object VoskModelValidator {
    private val REQUIRED_DIRS = listOf("am", "conf", "graph")

    fun isSafeZipEntryPath(destDir: File, relativeEntryPath: String): Boolean {
        if (relativeEntryPath.isBlank()) return false
        if (relativeEntryPath.startsWith("/") || relativeEntryPath.startsWith("\\")) return false
        if (relativeEntryPath.contains('\u0000')) return false
        val normalized = relativeEntryPath.replace('\\', '/')
        if (normalized.split('/').any { it == ".." }) return false
        val destCanonical = destDir.canonicalFile
        val targetCanonical = File(destCanonical, normalized).canonicalFile
        val destPrefix = if (destCanonical.path.endsWith(File.separator)) {
            destCanonical.path
        } else {
            destCanonical.path + File.separator
        }
        return targetCanonical.path == destCanonical.path || targetCanonical.path.startsWith(destPrefix)
    }

    fun stripTopLevelFolder(entryName: String, expectedRoot: String): String? {
        val normalized = entryName.replace('\\', '/').trimStart('/')
        if (normalized.isEmpty()) return null
        val prefix = "$expectedRoot/"
        return when {
            normalized == expectedRoot -> null
            normalized.startsWith(prefix) -> normalized.removePrefix(prefix).takeIf { it.isNotEmpty() }
            else -> normalized
        }
    }

    fun hasRequiredModelDirs(modelDir: File): Boolean {
        if (!modelDir.exists() || !modelDir.isDirectory) return false
        return REQUIRED_DIRS.all { name ->
            val dir = File(modelDir, name)
            dir.exists() && dir.isDirectory && (dir.listFiles()?.isNotEmpty() == true)
        }
    }
}
