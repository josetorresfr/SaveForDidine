package com.savefordidine.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import androidx.room.withTransaction
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.math.sqrt

/** A HEIC photo becomes a JPEG, because most PC browsers cannot show it. Larger ones would not fit in memory. */
private const val MAX_CONVERTED_PIXELS = 40_000_000.0

/** Brings the phone and the server to the same state. */
class Sync(private val library: Library, private val api: Remote) {
    private val items = library.items

    /** Sends what is waiting, oldest first. An item refused by the server stays on the phone, with the reason. */
    suspend fun send() {
        var failures = 0
        var failure: IOException? = null
        while (true) {
            val item = items.toSend(skip = failures) ?: break
            try {
                // Once the server has it, the phone must know, even if Android stops this work
                withContext(NonCancellable) { send(item) }
            } catch (e: IOException) {
                // One image on a bad network must not hold back all the links behind it
                failure = e
                if (++failures == 3) break
            }
        }
        failure?.let { throw it }
    }

    /** Receives what changed on the server since the last time, 500 changes at once. */
    suspend fun receive() {
        do {
            val position = items.position()
            val epoch = position?.epoch?.let { "&epoch=$it" }.orEmpty()
            val answer = api.get("/changes?since=${position?.revision ?: 0}$epoch")
            val gone = library.database.withTransaction { apply(answer) }
            gone.forEach(library::removeFiles)
        } while (answer.getBoolean("more") || answer.getBoolean("reset"))
    }

    /** Returns the items that no longer exist. */
    private suspend fun apply(answer: JSONObject): Set<String> {
        val groups = library.groups
        val gone = mutableSetOf<String>()
        if (answer.getBoolean("reset")) {
            // Everything is received again. Nothing is removed before the end, so the list never looks empty
            items.nothingSeen()
            groups.nothingSeen()
        }
        for (group in answer.objects("groups")) groups.put(groupOf(group))
        for (json in answer.objects("items")) {
            val item = itemOf(json)
            // A change waiting here is sent first; the server then says which one was the latest
            if ((items.get(item.id)?.waiting ?: Waiting.NO) == Waiting.NO) items.put(item) else items.markSeen(item.id, true)
        }
        for (removed in answer.objects("removed")) {
            val id = removed.getString("id")
            if (removed.getString("kind") == "group") {
                items.emptyGroup(id)
                groups.remove(id)
            } else {
                gone += id
            }
        }
        if (!answer.getBoolean("more") && !answer.getBoolean("reset")) {
            gone += items.unseen()
            groups.removeUnseen()
        }
        gone.forEach { items.remove(it) }
        items.put(Position(epoch = answer.getString("epoch"), revision = answer.getLong("revision")))
        return gone
    }

    private suspend fun send(item: Item) {
        try {
            if (item.waiting == Waiting.CHANGED) {
                accepted(item, api.send("PATCH", "/items/${item.id}", changesOf(item)))
            } else if (item.url != null) {
                val body = JSONObject().put("url", item.url).put("title", item.title).put("note", item.note)
                    .put("group_id", item.groupId).put("created_at", isoTime(item.createdAt))
                accepted(item, api.send("PUT", "/items/${item.id}", body).getJSONObject("item"))
            } else {
                val (file, mime) = readyFile(item)
                val path = "/items/${item.id}/${if (isVideo(mime)) "video" else "image"}?created_at=${isoTime(item.createdAt)}"
                accepted(item, api.upload(path, file, mime).getJSONObject("item"))
            }
        } catch (e: ApiError) {
            when {
                // Deleted for ever on the website
                e.status == 410 || (e.status == 404 && item.waiting == Waiting.CHANGED) -> library.remove(item.id)
                else -> refused(item, e.code ?: "REFUSED")
            }
        } catch (_: NotAccepted) {
            refused(item, "NOT_ACCEPTED")
        }
    }

    private fun changesOf(item: Item) = JSONObject()
        .put("title", item.title ?: JSONObject.NULL).put("note", item.note ?: JSONObject.NULL)
        .put("group_id", item.groupId ?: JSONObject.NULL).put("deleted", item.deletedAt != null)
        .put("created_at", isoTime(item.createdAt)).put("changed_at", isoTime(item.changedAt))

    private suspend fun accepted(sent: Item, answer: JSONObject) = library.database.withTransaction {
        val received = itemOf(answer)
        val current = items.get(sent.id) ?: return@withTransaction
        when {
            // The address was already in the library, under another id
            received.id != sent.id -> {
                items.remove(sent.id)
                if ((items.get(received.id)?.waiting ?: Waiting.NO) == Waiting.NO) items.put(received)
            }
            // Changed while it was being sent, or since it was saved: that is sent next
            current.changedAt != sent.changedAt || (sent.waiting == Waiting.NEW && sent.changedAt != sent.createdAt) ->
                items.put(current.copy(waiting = Waiting.CHANGED))
            else -> items.put(received)
        }
    }

    private suspend fun refused(item: Item, code: String) = library.database.withTransaction {
        items.get(item.id)?.let { items.put(it.copy(problem = code)) }
    }

    private fun readyFile(item: Item): Pair<File, String> {
        val file = library.image(item.id)
        if (!file.exists()) throw NotAccepted()
        // Read again: the conversion may have ended just before the application was stopped
        val mime = typeOf(file.inputStream().use { head(it) }) ?: throw NotAccepted()
        if (mime != HEIC) return file to mime
        val partial = library.image("${item.id}.part")
        val bitmap = try {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val scale = sqrt(MAX_CONVERTED_PIXELS / (info.size.width.toDouble() * info.size.height))
                if (scale < 1) {
                    decoder.setTargetSize((info.size.width * scale).toInt(), (info.size.height * scale).toInt())
                }
            }
        } catch (_: IOException) {
            throw NotAccepted()
        }
        try {
            partial.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        } finally {
            bitmap.recycle()
        }
        if (!partial.renameTo(file)) throw IOException("rename failed")
        return file to "image/jpeg"
    }
}

/** Runs the synchronisation as soon as there is a network, even after a restart of the phone. */
class SyncWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = try {
        (applicationContext as App).synchronise()
        Result.success()
    } catch (_: IOException) {
        Result.retry()
    } catch (_: SignedOut) {
        Result.success() // signing in starts it again
    }

    companion object {
        fun start(context: Context) {
            val work = OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
                .build()
            // Replaced, not kept: after a long time without a server, the next try could be hours away
            WorkManager.getInstance(context).enqueueUniqueWork("sync", ExistingWorkPolicy.REPLACE, work)
        }
    }
}
