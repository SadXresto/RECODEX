package com.recodex.studio.data

/** Filename and directory sanitizers. They prevent path traversal and shell-hostile names. */
object SafeNames {
    private val allowedFileChars = Regex("[^A-Za-z0-9._-]")

    fun sanitizeFileName(raw: String?, fallback: String = "file"): String {
        val base = (raw ?: "").substringAfterLast('/').substringAfterLast('\\').trim()
        var clean = base.replace(allowedFileChars, "_")
        while (clean.startsWith(".")) clean = clean.removePrefix(".")
        clean = clean.trim('_', '.')
        if (clean.isEmpty()) clean = fallback
        if (clean.length > 96) {
            val ext = clean.substringAfterLast('.', "")
            clean = if (ext.length in 1..10) clean.dropLast(ext.length + 1).take(90) + "." + ext else clean.take(96)
        }
        if (clean == "." || clean == ".." || clean.isEmpty()) clean = fallback
        return clean
    }

    fun sanitizeDirName(raw: String?): String {
        val clean = (raw ?: "").replace(Regex("[^A-Za-z0-9_-]"), "_").trim('_')
        return clean.take(48).ifEmpty { "project" }
    }

    fun extensionOf(name: String?): String = (name ?: "").substringAfterLast('.', "").lowercase()

    fun humanBytes(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val units = arrayOf("KB", "MB", "GB", "TB")
        var value = bytes.toDouble() / 1024.0
        var idx = 0
        while (value >= 1024.0 && idx < units.lastIndex) { value /= 1024.0; idx++ }
        return if (value >= 100) "%.0f %s".format(value, units[idx]) else "%.1f %s".format(value, units[idx])
    }
}
