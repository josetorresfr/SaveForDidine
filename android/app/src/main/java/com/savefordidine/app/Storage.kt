package com.savefordidine.app

import android.content.Context
import android.net.Uri
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.UUID

@Entity(tableName = "items")
data class Item(
    @PrimaryKey val id: String,
    /** Set for a link, null for an image: its file is named after the id. */
    val url: String?,
    val note: String?,
    val imageType: String?,
    val createdAt: Long,
    /** Trial A: time from the tap in the share menu to the item being safe on the phone. */
    val savedInMs: Long? = null,
    /** Trial A: time until the share screen closes and gives way to the previous application. */
    val closedInMs: Long? = null,
)

@Dao
interface ItemDao {
    @Insert
    suspend fun insert(item: Item)

    @Query("UPDATE items SET savedInMs = :ms WHERE id = :id")
    suspend fun setDuration(id: String, ms: Long)

    @Query("UPDATE items SET closedInMs = :ms WHERE id = :id")
    suspend fun setClosed(id: String, ms: Long)

    @Query("SELECT * FROM items ORDER BY createdAt DESC")
    fun all(): Flow<List<Item>>
}

@Database(entities = [Item::class], version = 1, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun items(): ItemDao
}

class NotAnImage : IOException()

class ImageTooBig : IOException()

class Storage(private val context: Context) {
    val items: ItemDao by lazy {
        Room.databaseBuilder(context, AppDatabase::class.java, "trial.db").build().items()
    }

    private val images by lazy { File(context.filesDir, "images").apply { mkdirs() } }

    fun imageFile(item: Item) = File(images, item.id)

    suspend fun saveLink(link: SharedLink): String {
        val id = UUID.randomUUID().toString()
        items.insert(Item(id, link.url, link.note, null, System.currentTimeMillis()))
        return id
    }

    suspend fun saveImage(uri: Uri): String {
        // Any other kind of address could point to a private file of this application
        if (uri.scheme != "content") throw NotAnImage()
        val id = UUID.randomUUID().toString()
        val partial = File(images, "$id.part")
        try {
            val stream = context.contentResolver.openInputStream(uri) ?: throw IOException("nothing to read")
            val type = stream.use { copyImage(it, partial) }
            if (!partial.renameTo(File(images, id))) throw IOException("rename failed")
            items.insert(Item(id, null, null, type, System.currentTimeMillis()))
        } catch (e: Exception) {
            partial.delete()
            File(images, id).delete()
            throw e
        }
        return id
    }
}

/** Copies an image to the disk and returns its type. */
fun copyImage(from: InputStream, to: File): String {
    to.outputStream().use { out ->
        val buffer = ByteArray(64 * 1024)
        var filled = 0
        while (filled < 12) {
            val n = from.read(buffer, filled, buffer.size - filled)
            if (n < 0) break
            filled += n
        }
        val type = imageType(buffer.copyOf(minOf(filled, 12))) ?: throw NotAnImage()
        var total = 0L
        while (filled >= 0) {
            total += filled
            if (total > MAX_IMAGE_BYTES) throw ImageTooBig()
            out.write(buffer, 0, filled)
            filled = from.read(buffer)
        }
        out.fd.sync()
        return type
    }
}
