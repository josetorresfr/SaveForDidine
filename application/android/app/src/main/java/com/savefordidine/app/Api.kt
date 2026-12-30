package com.savefordidine.app

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant

/** The server understood, and said no. */
class ApiError(val status: Int, val code: String?) : Exception("$status $code")

/** The session has ended: only signing in again helps. */
class SignedOut : Exception()

/** HTTPS only (see [isAllowed]), and no redirection: the token goes to the server typed by the person and no other. */
fun connect(address: String): HttpURLConnection {
    val url = URL(address)
    if (!isAllowed(url.protocol, url.host)) throw IOException("address refused")
    return (url.openConnection() as HttpURLConnection).apply {
        connectTimeout = 10_000
        readTimeout = 60_000
        instanceFollowRedirects = false
    }
}

/** The server, as the synchronisation sees it. */
interface Remote {
    suspend fun get(path: String): JSONObject
    suspend fun send(method: String, path: String, body: JSONObject? = null): JSONObject
    suspend fun upload(path: String, file: File, mime: String): JSONObject
    suspend fun download(path: String, to: File)
}

/** Calls to the server. [token] gives the access token, or a new one when the previous was refused. */
class Api(private val server: String, private val token: suspend (renew: Boolean) -> String) : Remote {

    override suspend fun get(path: String): JSONObject = call("GET", path)

    override suspend fun send(method: String, path: String, body: JSONObject?): JSONObject = call(method, path) {
        if (body == null) return@call
        setRequestProperty("Content-Type", "application/json")
        val bytes = body.toString().toByteArray()
        setFixedLengthStreamingMode(bytes.size)
        outputStream.use { it.write(bytes) }
    }

    override suspend fun upload(path: String, file: File, mime: String): JSONObject = call("PUT", path) {
        setRequestProperty("Content-Type", mime)
        setFixedLengthStreamingMode(file.length())
        outputStream.use { out -> file.inputStream().use { it.copyTo(out) } }
    }

    /** The file appears only when it is complete. */
    override suspend fun download(path: String, to: File) {
        val partial = File.createTempFile(to.name, ".part", to.parentFile)
        try {
            call("GET", path, read = { from -> partial.outputStream().use { from.copyTo(it) } })
            if (!partial.renameTo(to)) throw IOException("rename failed")
        } finally {
            partial.delete()
        }
    }

    private suspend fun call(method: String, path: String, write: HttpURLConnection.() -> Unit = {}): JSONObject =
        call(method, path, write) { from ->
            val text = from.readBytes().decodeToString()
            if (text.isEmpty()) JSONObject() else parsed(text) ?: throw IOException("unexpected answer")
        }

    private suspend fun <T> call(
        method: String, path: String, write: HttpURLConnection.() -> Unit = {}, read: (InputStream) -> T,
    ): T =
        try {
            once(method, path, token(false), write, read)
        } catch (e: ApiError) {
            if (e.status != 401) throw e
            try {
                once(method, path, token(true), write, read)
            } catch (again: ApiError) {
                throw if (again.status == 401) SignedOut() else again
            }
        }

    private fun <T> once(
        method: String, path: String, token: String, write: HttpURLConnection.() -> Unit, read: (InputStream) -> T,
    ): T {
        val connection = connect("$server/api/v1$path")
        try {
            connection.requestMethod = method
            connection.setRequestProperty("Authorization", "Bearer $token")
            connection.setRequestProperty("X-Client-Time", System.currentTimeMillis().toString())
            if (method != "GET" && method != "DELETE") connection.doOutput = true
            connection.write()
            val status = connection.responseCode
            if (status in 200..299) return connection.inputStream.use(read)
            val code = connection.errorStream?.use { it.readBytes().decodeToString() }?.let(::parsed)?.text("code")
            // Anything else is a server or a proxy in trouble: it will pass
            if (status in 400..499 && status != 408 && status != 429 && (code != null || status == 401)) {
                throw ApiError(status, code)
            }
            throw IOException("status $status")
        } finally {
            connection.disconnect()
        }
    }
}

private fun parsed(text: String) = runCatching { JSONObject(text) }.getOrNull()

fun JSONObject.text(name: String): String? = if (isNull(name)) null else getString(name)

fun JSONObject.objects(name: String): List<JSONObject> = getJSONArray(name).objects()

private fun JSONArray.objects() = (0 until length()).map(::getJSONObject)

private fun JSONObject.time(name: String): Long? = text(name)?.let { Instant.parse(it).toEpochMilli() }

/** An item as the server describes it. */
fun itemOf(json: JSONObject): Item {
    val file = json.optJSONObject("image") ?: json.optJSONObject("video")
    return Item(
        id = json.getString("id"),
        type = json.getString("type"),
        createdAt = json.time("created_at")!!,
        changedAt = json.time("changed_at")!!,
        url = json.text("url"),
        title = json.text("title"),
        note = json.text("note"),
        groupId = json.text("group_id"),
        mime = file?.getString("mime"),
        size = file?.getLong("size"),
        width = file?.getInt("width"),
        height = file?.getInt("height"),
        thumbnail = json.getBoolean("thumbnail"),
        deletedAt = json.time("deleted_at"),
    )
}

fun groupOf(json: JSONObject) = Group(json.getString("id"), json.getString("name"), json.getInt("position"))

fun isoTime(ms: Long): String = Instant.ofEpochMilli(ms).toString()
