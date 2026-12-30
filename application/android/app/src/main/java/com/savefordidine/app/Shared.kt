package com.savefordidine.app

import java.io.File
import java.io.InputStream

const val HEIC = "image/heic"
const val MAX_IMAGE_BYTES = 20L * 1024 * 1024
const val MAX_VIDEO_BYTES = 100L * 1024 * 1024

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

/** The type of an image or a video, read from its first bytes: the sender's word is not enough. */
fun typeOf(head: ByteArray): String? {
    fun at(offset: Int, text: String) =
        head.size >= offset + text.length && text.indices.all { head[offset + it] == text[it].code.toByte() }
    return when {
        at(0, "\u00FF\u00D8\u00FF") -> "image/jpeg"
        at(0, "\u0089PNG\r\n\u001A\n") -> "image/png"
        at(0, "GIF8") -> "image/gif"
        at(0, "RIFF") && at(8, "WEBP") -> "image/webp"
        at(4, "ftypavif") || at(4, "ftypavis") -> "image/avif"
        at(4, "ftyphei") || at(4, "ftyphev") || at(4, "ftypmif1") || at(4, "ftypmsf1") -> HEIC
        at(4, "ftypM4A") || at(4, "ftypM4B") -> null // sound only
        at(4, "ftyp") -> "video/mp4" // MOV and 3GP too, as on the server
        at(0, "\u001A\u0045\u00DF\u00A3") -> "video/webm" // the server refuses the other Matroska files
        else -> null
    }
}

private const val HEAD = 12

/** The first bytes: enough to know the type. */
fun head(from: InputStream): ByteArray {
    val bytes = ByteArray(HEAD)
    var filled = 0
    while (filled < HEAD) {
        val n = from.read(bytes, filled, HEAD - filled)
        if (n < 0) break
        filled += n
    }
    return bytes.copyOf(filled)
}

fun isVideo(mime: String?) = mime?.startsWith("video/") == true

/** Copies an image or a video to the disk and returns its type. */
fun copyFile(from: InputStream, to: File): String {
    to.outputStream().use { out ->
        val first = head(from)
        val type = typeOf(first) ?: throw NotAccepted()
        val limit = if (isVideo(type)) MAX_VIDEO_BYTES else MAX_IMAGE_BYTES
        out.write(first)
        var total = first.size.toLong()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val n = from.read(buffer)
            if (n < 0) break
            total += n
            if (total > limit) throw TooBig()
            out.write(buffer, 0, n)
        }
        out.fd.sync()
        return type
    }
}
