package com.savefordidine.app

import android.content.Context
import android.net.Uri
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import java.io.File
import java.io.IOException
import java.util.UUID

/** What the server does not know yet. */
enum class Waiting { NO, NEW, CHANGED }

@Entity(tableName = "items", indices = [Index("urlKey"), Index("createdAt"), Index("waiting")])
data class Item(
    @PrimaryKey val id: String,
    /** "url", "image", or a type added by a later version of the server. */
    val type: String,
    val createdAt: Long,
    val changedAt: Long = createdAt,
    val url: String? = null,
    val urlKey: String? = url?.let(::normalised),
    val title: String? = null,
    val note: String? = null,
    val groupId: String? = null,
    val mime: String? = null,
    val size: Long? = null,
    val width: Int? = null,
    val height: Int? = null,
    /** The server has a small picture of it. */
    val thumbnail: Boolean = false,
    val deletedAt: Long? = null,
    val search: String = plain(listOfNotNull(title, url, note).joinToString(" ")),
    val waiting: Waiting = Waiting.NO,
    /** Code of the server's refusal: it is not sent again. */
    val problem: String? = null,
)

/** Position in the history of the library on the server. One row. */
@Entity(tableName = "position")
data class Position(@PrimaryKey val id: Int = 0, val epoch: String?, val revision: Long)

@Dao
interface ItemDao {
    @Upsert
    suspend fun put(item: Item)

    @Query("SELECT * FROM items WHERE id = :id")
    suspend fun get(id: String): Item?

    @Query("SELECT * FROM items WHERE urlKey = :key LIMIT 1")
    suspend fun withAddress(key: String): Item?

    @Query("DELETE FROM items WHERE id = :id")
    suspend fun remove(id: String)

    @Query("SELECT * FROM items WHERE waiting != 'NO' AND problem IS NULL ORDER BY createdAt LIMIT 1 OFFSET :skip")
    suspend fun toSend(skip: Int): Item?

    @Query("SELECT COUNT(*) FROM items WHERE waiting != 'NO'")
    suspend fun waiting(): Int

    @Query("SELECT * FROM items")
    suspend fun everything(): List<Item>

    @Query("SELECT * FROM items WHERE deletedAt IS NULL ORDER BY createdAt DESC, id DESC")
    fun newest(): Flow<List<Item>>
}

@Database(entities = [Item::class, Position::class], version = 1)
abstract class LibraryDatabase : RoomDatabase() {
    abstract fun items(): ItemDao
}

class NotAnImage : IOException()

class ImageTooBig : IOException()

enum class Saved { NEW, KNOWN, RESTORED }

/** Everything one account has on this phone. [key] is empty for what is shared before signing in. */
class Library(private val context: Context, val key: String) {
    private val name = "library-$key.db"
    val database by lazy { Room.databaseBuilder(context, LibraryDatabase::class.java, name).build() }
    val items get() = database.items()

    private val folder by lazy { File(context.filesDir, "images-$key").apply { mkdirs() } }

    fun image(id: String) = File(folder, id)

    suspend fun saveLink(link: SharedLink): Saved = database.withTransaction {
        val now = System.currentTimeMillis()
        val known = normalised(link.url)?.let { items.withAddress(it) }
        if (known == null) {
            items.put(
                Item(UUID.randomUUID().toString(), "url", now, url = link.url, note = link.note, waiting = Waiting.NEW),
            )
            return@withTransaction Saved.NEW
        }
        val restored = known.deletedAt != null
        val note = known.note ?: link.note
        if (restored || note != known.note) {
            change(known.copy(createdAt = if (restored) now else known.createdAt, deletedAt = null, note = note))
        }
        if (restored) Saved.RESTORED else Saved.KNOWN
    }

    suspend fun saveImage(uri: Uri) {
        // Any other kind of address could point to a private file of this application
        if (uri.scheme != "content") throw NotAnImage()
        val id = UUID.randomUUID().toString()
        val partial = image("$id.part")
        try {
            val stream = context.contentResolver.openInputStream(uri) ?: throw IOException("nothing to read")
            val mime = stream.use { copyImage(it, partial) }
            val size = partial.length()
            if (!partial.renameTo(image(id))) throw IOException("rename failed")
            items.put(
                Item(id, "image", System.currentTimeMillis(), mime = mime, size = size, waiting = Waiting.NEW),
            )
        } catch (e: Exception) {
            partial.delete()
            image(id).delete()
            throw e
        }
    }

    /** Keeps a change made on this phone, to be sent. */
    suspend fun change(item: Item) = items.put(
        item.copy(
            changedAt = System.currentTimeMillis(),
            search = plain(listOfNotNull(item.title, item.url, item.note).joinToString(" ")),
            waiting = if (item.waiting == Waiting.NEW) Waiting.NEW else Waiting.CHANGED,
        ),
    )

    suspend fun remove(id: String) {
        items.remove(id)
        image(id).delete()
    }

    /** Takes over what was shared before signing in. Can be interrupted and started again. */
    suspend fun adopt(other: Library) {
        for (item in other.items.everything()) {
            val file = other.image(item.id)
            if (file.exists() && !file.renameTo(image(item.id))) throw IOException("rename failed")
            if (item.url != null) saveAgain(item) else items.put(item)
            other.items.remove(item.id)
        }
    }

    private suspend fun saveAgain(item: Item) = database.withTransaction {
        val known = item.urlKey?.let { items.withAddress(it) }
        if (known == null) items.put(item) else saveLink(SharedLink(item.url!!, item.note))
    }

    fun delete() {
        database.close()
        context.deleteDatabase(name)
        folder.deleteRecursively()
    }
}
