package com.savefordidine.app

import android.content.Context
import android.net.Uri
import androidx.room.AutoMigration
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import androidx.room.withTransaction
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteQuery
import kotlinx.coroutines.flow.Flow
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.UUID

/** What the server does not know yet. */
enum class Waiting { NO, NEW, CHANGED }

@Entity(tableName = "items", indices = [Index("urlKey"), Index("createdAt"), Index("waiting")])
data class Item(
    @PrimaryKey val id: String,
    /** "url", "image", "video", or a type added by a later version of the server. */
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
    /** False while the whole library is received again: what is still false at the end is gone. */
    @ColumnInfo(defaultValue = "1") val seen: Boolean = true,
)

@Entity(tableName = "groups")
data class Group(
    @PrimaryKey val id: String,
    val name: String,
    val position: Int,
    val search: String = plain(name),
    val seen: Boolean = true,
)

fun filterOf(json: String) = JSONObject(json).run {
    Filter(text("group"), text("type"), optString("words"), optBoolean("trash"))
}

val Item.isVideo get() = type == "video"

/** Number of items in one group, or in the Inbox when [groupId] is null. */
data class GroupCount(val groupId: String?, val count: Int)

const val INBOX = "inbox"

/** What a list shows. [group] is an identifier, [INBOX], or null for everything. */
data class Filter(
    val group: String? = null,
    val type: String? = null,
    val words: String = "",
    val trash: Boolean = false,
) {
    fun toJson(): String = JSONObject().put("group", group).put("type", type).put("words", words).put("trash", trash).toString()

    /** Every word must be in the item or in the name of its group, as on the server. */
    fun query(): SupportSQLiteQuery {
        val values = mutableListOf<Any>()
        val sql = StringBuilder("SELECT * FROM items WHERE deletedAt IS ${if (trash) "NOT NULL" else "NULL"}")
        if (group == INBOX) {
            sql.append(" AND groupId IS NULL")
        } else if (group != null) {
            sql.append(" AND groupId = ?")
            values += group
        }
        if (type != null) {
            sql.append(" AND type = ?")
            values += type
        }
        for (word in plain(words).split(' ').filter { it.isNotEmpty() }) {
            sql.append(
                " AND (search LIKE ? ESCAPE '\\' OR groupId IN (SELECT id FROM groups WHERE search LIKE ? ESCAPE '\\'))",
            )
            val pattern = "%" + word.replace(Regex("""[\\%_]""")) { "\\" + it.value } + "%"
            values += pattern
            values += pattern
        }
        sql.append(" ORDER BY ${if (trash) "deletedAt" else "createdAt"} DESC, id DESC")
        return SimpleSQLiteQuery(sql.toString(), values.toTypedArray())
    }
}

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

    @Query("SELECT COUNT(*) FROM items WHERE waiting != 'NO'")
    fun waitingCount(): Flow<Int>

    @Query("SELECT id FROM items WHERE waiting != 'NO'")
    suspend fun waitingIds(): List<String>

    @RawQuery(observedEntities = [Item::class, Group::class])
    fun matching(query: SupportSQLiteQuery): Flow<List<Item>>

    @Query("SELECT groupId, COUNT(*) AS count FROM items WHERE deletedAt IS NULL GROUP BY groupId")
    fun counts(): Flow<List<GroupCount>>

    @Query("SELECT COUNT(*) FROM items WHERE deletedAt IS NOT NULL")
    fun trashCount(): Flow<Int>

    // --- Synchronisation

    @Query("SELECT * FROM position")
    suspend fun position(): Position?

    @Upsert
    suspend fun put(position: Position)

    @Query("UPDATE items SET seen = :seen WHERE id = :id")
    suspend fun markSeen(id: String, seen: Boolean)

    @Query("UPDATE items SET seen = 0")
    suspend fun nothingSeen()

    /** What waits to be sent is kept, whatever the server says. */
    @Query("SELECT id FROM items WHERE seen = 0 AND waiting = 'NO'")
    suspend fun unseen(): List<String>

    @Query("UPDATE items SET groupId = NULL WHERE groupId = :group")
    suspend fun emptyGroup(group: String)
}

@Dao
interface GroupDao {
    @Upsert
    suspend fun put(group: Group)

    @Query("SELECT * FROM groups ORDER BY position, name")
    fun all(): Flow<List<Group>>

    @Query("DELETE FROM groups WHERE id = :id")
    suspend fun remove(id: String)

    @Query("UPDATE groups SET seen = 0")
    suspend fun nothingSeen()

    @Query("DELETE FROM groups WHERE seen = 0")
    suspend fun removeUnseen()
}

@Database(
    entities = [Item::class, Group::class, Position::class],
    version = 2,
    autoMigrations = [AutoMigration(1, 2)],
)
abstract class LibraryDatabase : RoomDatabase() {
    abstract fun items(): ItemDao
    abstract fun groups(): GroupDao
}

/** Images and videos already viewed stay on the phone, up to this size. */
private const val MAX_KEPT_BYTES = 1024L * 1024 * 1024

class NotAccepted : IOException()

class TooBig : IOException()

enum class Saved { NEW, KNOWN, RESTORED }

/** Everything one account has on this phone. [key] is empty for what is shared before signing in. */
class Library(private val context: Context, val key: String) {
    private val name = "library-$key.db"
    val database by lazy { Room.databaseBuilder(context, LibraryDatabase::class.java, name).build() }
    val items get() = database.items()
    val groups get() = database.groups()

    private val folder by lazy { File(context.filesDir, "images-$key").apply { mkdirs() } }

    /** The image or the video itself: always there until it is sent, then if it was viewed. */
    fun image(id: String) = File(folder, id)

    /** The small picture made by the server. */
    fun thumbnail(id: String) = File(folder, "$id.small")

    suspend fun saveLink(link: SharedLink, groupId: String? = null): Saved = database.withTransaction {
        val now = System.currentTimeMillis()
        val known = normalised(link.url)?.let { items.withAddress(it) }
        if (known == null) {
            items.put(
                Item(
                    UUID.randomUUID().toString(), "url", now,
                    url = link.url, note = link.note, groupId = groupId, waiting = Waiting.NEW,
                ),
            )
            return@withTransaction Saved.NEW
        }
        val restored = known.deletedAt != null
        val note = known.note ?: link.note
        // A group chosen while sharing again is where the person wants it now; no choice keeps the one it had
        val group = groupId ?: known.groupId
        if (restored || note != known.note || group != known.groupId) {
            change(
                known.copy(
                    createdAt = if (restored) now else known.createdAt, deletedAt = null, note = note, groupId = group,
                ),
            )
        }
        if (restored) Saved.RESTORED else Saved.KNOWN
    }

    suspend fun saveFile(uri: Uri, groupId: String? = null) {
        // Any other kind of address could point to a private file of this application
        if (uri.scheme != "content") throw NotAccepted()
        val id = UUID.randomUUID().toString()
        val partial = image("$id.part")
        try {
            val stream = context.contentResolver.openInputStream(uri) ?: throw IOException("nothing to read")
            val mime = stream.use { copyFile(it, partial) }
            val size = partial.length()
            if (!partial.renameTo(image(id))) throw IOException("rename failed")
            val now = System.currentTimeMillis()
            val type = if (isVideo(mime)) "video" else "image"
            // It is sent without its group: a later date of change makes the group be sent next
            val changedAt = if (groupId == null) now else now + 1
            items.put(
                Item(id, type, now, changedAt, groupId = groupId, mime = mime, size = size, waiting = Waiting.NEW),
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

    /** Applies the same change to several items, as they are now. */
    suspend fun change(ids: Collection<String>, how: (Item) -> Item) = database.withTransaction {
        for (id in ids) {
            val item = items.get(id) ?: continue
            val changed = how(item)
            if (changed != item) change(changed)
        }
    }

    suspend fun remove(id: String) {
        items.remove(id)
        removeFiles(id)
    }

    fun removeFiles(id: String) {
        image(id).delete()
        thumbnail(id).delete()
    }

    /** Removes the images and videos viewed longest ago when they take too much space, never those waiting to be sent. */
    suspend fun trim(limit: Long = MAX_KEPT_BYTES) {
        val files = folder.listFiles().orEmpty().sortedBy { it.lastModified() }
        var total = files.sumOf { it.length() }
        if (total <= limit) return
        val waiting = items.waitingIds().toSet()
        for (file in files) {
            if (total <= limit) break
            if (file.name.substringBefore('.') in waiting) continue
            total -= file.length()
            file.delete()
        }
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
