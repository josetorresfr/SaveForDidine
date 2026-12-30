package com.savefordidine.app

import android.app.Application
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.IOException

private val PNG = "\u0089PNG\r\n\u001A\n some pixels".toByteArray(Charsets.ISO_8859_1)

/** Saving without a network, then sending once and only once. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class LibraryTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val library = Library(context, "didine")
    private val server = FakeServer()

    private val all get() = runBlocking { library.items.everything() }

    @After
    fun close() = library.database.close()

    private fun save(url: String, note: String? = null) = runBlocking { library.saveLink(SharedLink(url, note)) }

    private fun saveFile(content: ByteArray = PNG) = runBlocking {
        val uri = Uri.parse("content://photos/1")
        shadowOf(context.contentResolver).registerInputStream(uri, content.inputStream())
        library.saveFile(uri)
        all.last { it.type == "image" }.id
    }

    private fun send() = runBlocking { Sync(library, server).send() }

    @Test
    fun savedThenSentOnce() {
        save("https://example.org/a", "Une note")
        val image = saveFile()
        assertTrue(all.all { it.waiting == Waiting.NEW })
        send()
        send()
        assertEquals(2, server.calls.size)
        assertTrue(all.all { it.waiting == Waiting.NO })
        assertEquals("Une note", server.items.values.first().getString("note"))
        assertArrayEquals(PNG, server.images[image])
        assertTrue("still readable without a network", library.image(image).exists())
    }

    @Test
    fun aVideoIsSentAsAVideo() {
        val content = "1234ftypisom some film".toByteArray()
        val uri = Uri.parse("content://photos/9")
        shadowOf(context.contentResolver).registerInputStream(uri, content.inputStream())
        runBlocking { library.saveFile(uri, "garden") }
        val saved = all.single()
        assertEquals("video" to "video/mp4", saved.type to saved.mime)
        send()
        assertEquals("PUT /items/${saved.id}/video", server.calls.first())
        assertArrayEquals(content, server.images[saved.id])
        val sent = all.single()
        assertEquals(Waiting.NO, sent.waiting)
        assertEquals("video", sent.type)
        assertEquals("garden", sent.groupId)
        assertEquals("video/mp4", sent.mime)
    }

    @Test
    fun anAnswerLostOnTheWay() {
        save("https://example.org/a")
        server.beforeAnswer = { throw IOException("network lost") }
        assertThrows(IOException::class.java) { send() }
        assertEquals(Waiting.NEW, all.single().waiting)
        server.beforeAnswer = {}
        send()
        assertEquals(1, server.items.size)
        assertEquals(Waiting.NO, all.single().waiting)
    }

    @Test
    fun oneFailureDoesNotHoldBackTheOthers() {
        val image = saveFile()
        save("https://example.org/a")
        server.beforeWork = { if ("image" in it) throw IOException("too slow") }
        assertThrows(IOException::class.java) { send() }
        assertEquals(listOf(image), all.filter { it.waiting == Waiting.NEW }.map { it.id })
    }

    @Test
    fun anAddressAlreadyOnThePhone() {
        assertEquals(Saved.NEW, save("https://example.org/a"))
        send()
        assertEquals(Saved.KNOWN, save("https://EXAMPLE.org/a?utm_source=x"))
        assertEquals("nothing to send", Waiting.NO, all.single().waiting)
        assertEquals(Saved.KNOWN, save("https://example.org/a", "Vu chez Léa"))
        send()
        assertEquals("Vu chez Léa", server.items.values.single().getString("note"))
    }

    @Test
    fun savedInTheGroupChosenWhileSharing() {
        runBlocking { library.saveLink(SharedLink("https://example.org/a", null), "garden") }
        val image = runBlocking {
            val uri = Uri.parse("content://photos/1")
            shadowOf(context.contentResolver).registerInputStream(uri, PNG.inputStream())
            library.saveFile(uri, "garden")
            all.single { it.type == "image" }.id
        }
        send()
        assertEquals("garden", server.items.values.single { it.text("url") != null }.getString("group_id"))
        assertEquals("an image gets its group just after", "garden", server.items.getValue(image).getString("group_id"))
        assertTrue(all.all { it.waiting == Waiting.NO && it.groupId == "garden" })
    }

    @Test
    fun anAddressSharedAgainIntoAGroup() {
        runBlocking { library.saveLink(SharedLink("https://example.org/a", null), "garden") }
        send()
        assertEquals("no choice keeps its group", Saved.KNOWN, save("https://example.org/a"))
        assertEquals(Waiting.NO, all.single().waiting)
        assertEquals(Saved.KNOWN, runBlocking { library.saveLink(SharedLink("https://example.org/a", null), "kitchen") })
        send()
        assertEquals("kitchen", all.single().groupId)
        assertEquals("kitchen", server.items.values.single().getString("group_id"))
    }

    @Test
    fun anAddressInTheTrashComesBackToTheTop() {
        save("https://example.org/a")
        runBlocking { library.change(all.single().copy(deletedAt = 5)) }
        send()
        assertFalse(server.items.values.single().isNull("deleted_at"))
        val before = all.single().createdAt
        Thread.sleep(5)
        assertEquals(Saved.RESTORED, save("https://example.org/a"))
        send()
        assertTrue(all.single().createdAt > before)
        assertTrue(server.items.values.single().isNull("deleted_at"))
    }

    @Test
    fun anAddressAlreadyOnTheServer() {
        val known = server.alreadyHas("https://example.org/a")
        save("https://example.org/a")
        send()
        assertEquals("the phone adopts the item of the server", known, all.single().id)
    }

    @Test
    fun aChangeMadeWhileSending() {
        save("https://example.org/a")
        server.beforeAnswer = {
            server.beforeAnswer = {}
            Thread.sleep(5)
            library.change(all.single().copy(title = "Tarte"))
        }
        send()
        assertEquals("Tarte", server.items.values.single().getString("title"))
        assertEquals("Tarte" to Waiting.NO, all.single().run { title to waiting })
    }

    @Test
    fun anImageRenamedAndDeletedBeforeSending() {
        saveFile()
        Thread.sleep(5)
        runBlocking { library.change(all.single().copy(title = "Photo", deletedAt = 5)) }
        send()
        assertEquals("Photo", server.items.values.single().getString("title"))
        assertFalse(server.items.values.single().isNull("deleted_at"))
    }

    @Test
    fun refusedByTheServer() {
        save("https://example.org:99999/")
        save("https://example.org/b")
        send()
        val refused = all.single { it.url == "https://example.org:99999/" }
        assertEquals("NOT_A_LINK", refused.problem)
        assertEquals("the others are sent", 1, server.items.size)
        send()
        assertEquals("and it is not tried again", 2, server.calls.size)
    }

    @Test
    fun deletedForEverOnTheWebsite() {
        val image = saveFile()
        server.gone += image
        send()
        assertNull(runBlocking { library.items.get(image) })
        assertFalse(library.image(image).exists())
    }

    @Test
    fun onlyContentGivenByAnotherApplication() {
        val private = Uri.parse("file:///data/data/com.savefordidine.app/no_backup/session")
        assertThrows(NotAccepted::class.java) { runBlocking { library.saveFile(private) } }
        assertThrows(NotAccepted::class.java) { saveFile("bonjour".toByteArray()) }
        assertTrue(all.isEmpty())
    }

    @Test
    fun whatWasSharedBeforeSigningIn() {
        val before = Library(context, "")
        save("https://example.org/a")
        runBlocking {
            before.saveLink(SharedLink("https://example.org/a", "Note"))
            before.saveLink(SharedLink("https://example.org/b", null))
            val uri = Uri.parse("content://photos/2")
            shadowOf(context.contentResolver).registerInputStream(uri, PNG.inputStream())
            before.saveFile(uri)
            library.adopt(before)
            assertTrue(before.items.everything().isEmpty())
        }
        assertEquals(3, all.size)
        assertEquals("Note", all.single { it.url == "https://example.org/a" }.note)
        assertArrayEquals(PNG, library.image(all.single { it.type == "image" }.id).readBytes())
        before.database.close()
    }

    @Test
    fun oneLibraryPerPerson() {
        save("https://example.org/a")
        val other = Library(context, "jose")
        assertTrue(runBlocking { other.items.everything() }.isEmpty())
        other.delete()
        assertNotNull(all.single())
    }
}
