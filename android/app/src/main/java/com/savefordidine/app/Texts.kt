package com.savefordidine.app

import java.security.MessageDigest
import java.text.Normalizer

// Comparing texts and addresses. The server follows the same rules, in text.py:
// tests/shared/texts.json checks both.

private const val MAX_ADDRESS = 8000
private val SPACES = Regex("""\s+""")
private val MARKS = Regex("""\p{Mn}+""")
private val FORBIDDEN = Regex("""[\s\x00-\x1f]""")
private val PARTS = Regex("""(https?)://([^/?#]+)([^?#]*)(?:\?([^#]*))?(?:#(.*))?""", RegexOption.IGNORE_CASE)
private val HOST = Regex("""(\[[0-9a-f:.]+]|[^:\[\]]+)(?::(\d*))?""", RegexOption.IGNORE_CASE)
private val TRACKING = Regex("""(utm_\w*|fbclid|gclid)(=.*)?""", RegexOption.IGNORE_CASE)

/** Without accents or capitals, for searching. */
fun plain(text: String): String {
    val letters = text.lowercase().replace("œ", "oe").replace("æ", "ae")
    return Normalizer.normalize(letters, Normalizer.Form.NFKD).replace(MARKS, "").trim().replace(SPACES, " ")
}

/** The form in which two addresses are compared; null when it is not a web address. */
fun normalised(address: String): String? {
    if (address.length > MAX_ADDRESS || FORBIDDEN.containsMatchIn(address)) return null
    val (scheme, authority, path, query, fragment) = PARTS.matchEntire(address)?.destructured ?: return null
    val (host, port) = HOST.matchEntire(authority.substringAfterLast('@'))?.destructured ?: return null
    val secure = scheme.equals("https", ignoreCase = true)
    val number = if (port.isEmpty()) null else port.toIntOrNull()?.takeIf { it <= 65535 } ?: return null
    val kept = query.split('&').filter { it.isNotEmpty() && !TRACKING.matches(it) }.joinToString("&")
    return buildString {
        append(scheme.lowercase()).append("://").append(host.lowercase())
        if (number != null && number != 0 && number != (if (secure) 443 else 80)) append(':').append(number)
        append(path.ifEmpty { "/" })
        if (kept.isNotEmpty()) append('?').append(kept)
        if (fragment.isNotEmpty()) append('#').append(fragment)
    }
}

fun sha256(text: String): String =
    MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

/** "www.example.org/a" as a person would write it: example.org/a */
fun readable(address: String) =
    address.substringAfter("://").removePrefix("www.").substringBefore('?').substringBefore('#').removeSuffix("/")
