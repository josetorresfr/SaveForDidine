package com.savefordidine.app

import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.UUID

/** Behaves like the server for one person, with faults on demand. */
class FakeServer : Remote {
    val items = LinkedHashMap<String, JSONObject>()
    val gone = mutableSetOf<String>()
    val calls = mutableListOf<String>()
    val images = mutableMapOf<String, ByteArray>()

    /** Called once the server has done its work, before the phone receives the answer. */
    var beforeAnswer: suspend (path: String) -> Unit = {}
    var beforeWork: (path: String) -> Unit = {}

    /** Answers to the next requests for changes. */
    val changes = ArrayDeque<JSONObject>()

    fun item(id: String, type: String, createdAt: String) = JSONObject()
        .put("id", id).put("type", type).put("title", JSONObject.NULL).put("note", JSONObject.NULL)
        .put("group_id", JSONObject.NULL).put("url", JSONObject.NULL).put("image", JSONObject.NULL)
        .put("thumbnail", false).put("created_at", createdAt).put("changed_at", createdAt)
        .put("deleted_at", JSONObject.NULL)

    override suspend fun get(path: String): JSONObject {
        calls += "GET $path"
        return changes.removeFirstOrNull() ?: throw IOException("not expected: $path")
    }

    override suspend fun download(path: String, to: File) = throw IOException("not expected: $path")

    override suspend fun send(method: String, path: String, body: JSONObject?): JSONObject = answer("$method $path") {
        val id = path.substringAfterLast('/')
        if (id in gone) throw ApiError(if (method == "PUT") 410 else 404, "GONE")
        if (method == "PATCH") {
            val known = items[id] ?: throw ApiError(404, "NOT_FOUND")
            for (name in listOf("title", "note", "group_id", "created_at", "changed_at")) known.put(name, body!!.get(name))
            known.put("deleted_at", if (body!!.getBoolean("deleted")) body.getString("changed_at") else JSONObject.NULL)
        } else {
            val url = body!!.getString("url")
            val key = normalised(url) ?: throw ApiError(422, "NOT_A_LINK")
            val known = items[id] ?: items.values.find { it.text("url")?.let(::normalised) == key }
            val found = known ?: item(id, "url", body.getString("created_at")).also {
                for (name in listOf("url", "title", "note", "group_id")) it.put(name, body.opt(name) ?: JSONObject.NULL)
                items[id] = it
            }
            JSONObject().put("outcome", if (known == null) "created" else "exists").put("item", found)
        }
    }

    override suspend fun upload(path: String, file: File, mime: String): JSONObject = answer("PUT $path") {
        val id = path.removePrefix("/items/").substringBefore('/')
        if (id in gone) throw ApiError(410, "GONE")
        images[id] = file.readBytes()
        val details = JSONObject().put("mime", mime).put("size", file.length()).put("width", 1).put("height", 1)
        val type = path.substringAfterLast('/').substringBefore('?')
        val found = items.getOrPut(id) {
            item(id, type, path.substringAfter("created_at=")).put(type, details).put("thumbnail", true)
        }
        JSONObject().put("outcome", "created").put("item", found)
    }

    private suspend fun answer(call: String, work: () -> JSONObject): JSONObject {
        beforeWork(call)
        calls += call.substringBefore('?')
        // A copy: what the phone receives must not change afterwards
        val answer = JSONObject(work().toString())
        beforeAnswer(call)
        return answer
    }

    fun alreadyHas(url: String): String {
        val id = UUID.randomUUID().toString()
        items[id] = item(id, "url", "2026-01-01T00:00:00Z").put("url", url)
        return id
    }
}
