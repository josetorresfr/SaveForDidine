package com.savefordidine.app

const val MAX_IMAGE_BYTES = 20L * 1024 * 1024

data class SharedLink(val url: String, val note: String?)

private val ADDRESS = Regex("""https?://[^\s<>"]+""", RegexOption.IGNORE_CASE)

/** The first address of a shared text; the remaining words become the note. */
fun findLink(text: String): SharedLink? {
    val match = ADDRESS.find(text) ?: return null
    var url = match.value.trimEnd('.', ',', ';', ':', '!', '?', '\'', '»')
    // "(see https://example.org)" but also "https://fr.wikipedia.org/wiki/Nice_(France)"
    while (url.endsWith(')') && url.count { it == ')' } > url.count { it == '(' }) url = url.dropLast(1)
    if (url.substringAfter("://").isEmpty()) return null
    val note = (text.take(match.range.first) + text.drop(match.range.last + 1)).trim()
    return SharedLink(url, note.takeIf { words -> words.any { it.isLetterOrDigit() } })
}

/** The type of an image, read from its first bytes: the sender's word is not enough. */
fun imageType(head: ByteArray): String? {
    fun at(offset: Int, text: String) =
        head.size >= offset + text.length && text.indices.all { head[offset + it] == text[it].code.toByte() }
    return when {
        at(0, "\u00FF\u00D8\u00FF") -> "image/jpeg"
        at(0, "\u0089PNG\r\n\u001A\n") -> "image/png"
        at(0, "GIF8") -> "image/gif"
        at(0, "RIFF") && at(8, "WEBP") -> "image/webp"
        at(4, "ftypavif") || at(4, "ftypavis") -> "image/avif"
        at(4, "ftyphei") || at(4, "ftyphev") || at(4, "ftypmif1") -> "image/heic" // to be converted in lot 4
        else -> null
    }
}
