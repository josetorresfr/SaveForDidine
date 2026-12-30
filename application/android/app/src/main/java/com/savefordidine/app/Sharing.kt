package com.savefordidine.app

import android.content.ClipData
import android.content.ComponentName
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private val EXTENSIONS = mapOf(
    "image/jpeg" to "jpg", "image/png" to "png", "image/webp" to "webp", "image/gif" to "gif", "image/avif" to "avif",
    "video/mp4" to "mp4", "video/webm" to "webm",
)

private fun nameOf(item: Item) = "SaveForDidine-${item.id.take(8)}.${EXTENSIONS[item.mime] ?: if (item.isVideo) "mp4" else "jpg"}"

/** Sends items to another application with the Android share menu: links as text, images and videos as files. */
suspend fun shareItems(context: Context, app: App, items: List<Item>) {
    if (items.isEmpty()) return
    val links = items.mapNotNull { it.url }
    val sent = items.filter { it.url == null }
    val files = try {
        withContext(Dispatchers.IO) {
            val folder = File(context.cacheDir, "shared").apply {
                deleteRecursively() // what was sent before is no longer needed
                mkdirs()
            }
            sent.map { item ->
                val copy = File(folder, nameOf(item))
                app.picture(item, whole = true).copyTo(copy, overwrite = true)
                FileProvider.getUriForFile(context, "${context.packageName}.files", copy)
            }
        }
    } catch (_: Exception) {
        Toast.makeText(context, R.string.file_unavailable, Toast.LENGTH_LONG).show()
        return
    }
    val intent = Intent(if (files.size > 1) Intent.ACTION_SEND_MULTIPLE else Intent.ACTION_SEND).apply {
        type = when {
            files.isEmpty() -> "text/plain"
            sent.all { it.isVideo } -> "video/*"
            sent.none { it.isVideo } -> "image/*"
            else -> "*/*"
        }
        if (links.isNotEmpty()) putExtra(Intent.EXTRA_TEXT, links.joinToString("\n"))
        if (items.size == 1) items[0].title?.let { putExtra(Intent.EXTRA_SUBJECT, it) }
        when (files.size) {
            0 -> Unit
            1 -> putExtra(Intent.EXTRA_STREAM, files[0])
            else -> putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(files))
        }
        if (files.isNotEmpty()) {
            clipData = ClipData.newRawUri(null, files[0]).apply { files.drop(1).forEach { addItem(ClipData.Item(it)) } }
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
    val chooser = Intent.createChooser(intent, null)
        // Saving an item again in this application makes no sense
        .putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(ComponentName(context, ShareActivity::class.java)))
    context.startActivity(chooser)
}

/** Puts a copy in the phone's pictures or videos, in a "SaveForDidine" album. No permission is needed for that. */
suspend fun downloadFile(context: Context, file: File, item: Item): Uri = withContext(Dispatchers.IO) {
    val (place, folder) = if (item.isVideo) {
        MediaStore.Video.Media.EXTERNAL_CONTENT_URI to Environment.DIRECTORY_MOVIES
    } else {
        MediaStore.Images.Media.EXTERNAL_CONTENT_URI to Environment.DIRECTORY_PICTURES
    }
    val details = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, nameOf(item))
        put(MediaStore.MediaColumns.MIME_TYPE, item.mime ?: if (item.isVideo) "video/mp4" else "image/jpeg")
        put(MediaStore.MediaColumns.RELATIVE_PATH, "$folder/SaveForDidine")
        put(MediaStore.MediaColumns.IS_PENDING, 1)
    }
    val resolver = context.contentResolver
    val uri = resolver.insert(place, details) ?: error("no place")
    try {
        resolver.openOutputStream(uri)!!.use { out -> file.inputStream().use { it.copyTo(out) } }
        resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
    } catch (e: Exception) {
        resolver.delete(uri, null, null)
        throw e
    }
    uri
}
