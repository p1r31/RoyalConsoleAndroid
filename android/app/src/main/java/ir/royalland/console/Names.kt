package ir.royalland.console

import java.io.File

/** Pure filename/path helpers (unit-tested on the JVM, no Android classes). */
object Names {
    /** Strips path separators, traversal and anything outside [A-Za-z0-9._-]. */
    fun safeName(raw: String?, fallback: String = "file"): String {
        val base = (raw ?: "").substringAfterLast('/').substringAfterLast('\\')
        val cleaned = base.replace(Regex("[^A-Za-z0-9._-]"), "_").trimStart('.')
        if (cleaned.isBlank() || cleaned == "." || cleaned == "..") return fallback
        if (cleaned.length <= 80) return cleaned
        val dot = cleaned.lastIndexOf('.')
        val ext = if (dot > 0 && cleaned.length - dot <= 10) cleaned.substring(dot) else ""
        val stem = if (ext.isEmpty()) cleaned else cleaned.substring(0, dot)
        return stem.take(80 - ext.length) + ext
    }

    /** Returns a file inside [dir]; throws when a crafted name escapes it. */
    fun confinedFile(dir: File, name: String): File {
        val canonicalDir = dir.canonicalFile
        val f = File(canonicalDir, name).canonicalFile
        require(f.path.startsWith(canonicalDir.path + File.separator)) { "path escapes $canonicalDir" }
        return f
    }

    private val allowedSchemes = setOf("http", "https", "mailto")

    /** B-26: only web/mail links may leave the app. */
    fun isAllowedExternalUrl(url: String): Boolean {
        val scheme = url.substringBefore("://").substringBefore(':').lowercase()
        return scheme in allowedSchemes
    }
}
