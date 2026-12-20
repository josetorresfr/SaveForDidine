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
)

private fun nameOf(item: Item) = "SaveForDidine-${item.id.take(8)}.${EXTENSIONS[item.mime] ?: "jpg"}"

/** Sends items to another application with the Android share menu: links as text, images as files. */
suspend fun shareItems(context: Context, app: App, items: List<Item>) {
    if (items.isEmpty()) return
    val links = items.mapNotNull { it.url }
    val images = try {
        withContext(Dispatchers.IO) {
            val folder = File(context.cacheDir, "shared").apply {
                deleteRecursively() // what was sent before is no longer needed
                mkdirs()
            }
            items.filter { it.url == null }.map { item ->
                val copy = File(folder, nameOf(item))
                app.picture(item, whole = true).copyTo(copy, overwrite = true)
                FileProvider.getUriForFile(context, "${context.packageName}.files", copy)
            }
        }
    } catch (_: Exception) {
        Toast.makeText(context, R.string.image_unavailable, Toast.LENGTH_LONG).show()
        return
    }
    val intent = Intent(if (images.size > 1) Intent.ACTION_SEND_MULTIPLE else Intent.ACTION_SEND).apply {
        type = if (images.isEmpty()) "text/plain" else "image/*"
        if (links.isNotEmpty()) putExtra(Intent.EXTRA_TEXT, links.joinToString("\n"))
        if (items.size == 1) items[0].title?.let { putExtra(Intent.EXTRA_SUBJECT, it) }
        when (images.size) {
            0 -> Unit
            1 -> putExtra(Intent.EXTRA_STREAM, images[0])
            else -> putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(images))
        }
        if (images.isNotEmpty()) {
            clipData = ClipData.newRawUri(null, images[0]).apply { images.drop(1).forEach { addItem(ClipData.Item(it)) } }
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
    val chooser = Intent.createChooser(intent, null)
        // Saving an item again in this application makes no sense
        .putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(ComponentName(context, ShareActivity::class.java)))
    context.startActivity(chooser)
}

/** Puts a copy in the phone's pictures, in a "SaveForDidine" album. No permission is needed for that. */
suspend fun downloadImage(context: Context, file: File, item: Item): Uri = withContext(Dispatchers.IO) {
    val details = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, nameOf(item))
        put(MediaStore.Images.Media.MIME_TYPE, item.mime ?: "image/jpeg")
        put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/SaveForDidine")
        put(MediaStore.Images.Media.IS_PENDING, 1)
    }
    val resolver = context.contentResolver
    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, details) ?: error("no place")
    try {
        resolver.openOutputStream(uri)!!.use { out -> file.inputStream().use { it.copyTo(out) } }
        resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
    } catch (e: Exception) {
        resolver.delete(uri, null, null)
        throw e
    }
    uri
}
