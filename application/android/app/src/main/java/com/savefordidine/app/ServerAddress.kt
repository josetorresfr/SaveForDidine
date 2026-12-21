package com.savefordidine.app

import java.net.URI

/** HTTPS everywhere; the debug build also accepts the development stack on localhost. */
fun isAllowed(scheme: String?, host: String?, debug: Boolean = BuildConfig.DEBUG) =
    !host.isNullOrEmpty() && (scheme == "https" || (debug && scheme == "http" && host == "localhost"))

/** "example.org/" typed on a phone becomes "https://example.org"; null when it cannot be a server. */
fun serverAddress(typed: String, debug: Boolean = BuildConfig.DEBUG): String? {
    val text = typed.trim()
    val uri = try {
        URI(if ("://" in text) text else "https://$text")
    } catch (_: Exception) {
        return null
    }
    val scheme = uri.scheme?.lowercase()
    val host = uri.host?.lowercase()
    if (!isAllowed(scheme, host, debug) || uri.userInfo != null) return null
    return "$scheme://$host" + if (uri.port == -1) "" else ":${uri.port}"
}
