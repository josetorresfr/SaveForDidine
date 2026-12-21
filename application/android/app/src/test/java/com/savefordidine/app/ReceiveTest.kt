package com.savefordidine.app

import android.app.Application
import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** What was changed elsewhere arrives on the phone, without losing what was changed here. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ReceiveTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val library = Library(context, "didine")
    private val server = FakeServer()

    @After
    fun close() = library.database.close()

    private fun link(id: String, url: String = "https://example.org/$id", title: String? = null, group: String? = null) =
        server.item(id, "url", "2026-01-01T00:00:00Z")
            .put("url", url).put("title", title ?: JSONObject.NULL).put("group_id", group ?: JSONObject.NULL)

    private fun group(id: String, name: String, position: Int = 0) =
        JSONObject().put("id", id).put("name", name).put("position", position).put("revision", 1)

    private fun answer(
        revision: Long, items: List<JSONObject> = emptyList(), groups: List<JSONObject> = emptyList(),
        removed: List<Pair<String, String>> = emptyList(), more: Boolean = false, reset: Boolean = false,
        epoch: String = "e1",
    ) {
        val gone = removed.map { (kind, id) -> JSONObject().put("kind", kind).put("id", id) }
        server.changes += JSONObject().put("epoch", epoch).put("reset", reset).put("revision", revision).put("more", more)
            .put("items", JSONArray(items)).put("groups", JSONArray(groups)).put("removed", JSONArray(gone))
    }

    private fun receive() = runBlocking { Sync(library, server).receive() }

    private fun list(filter: Filter = Filter()) = runBlocking { library.items.matching(filter.query()).first() }

    private fun names(filter: Filter = Filter()) = list(filter).map { it.id }.toSet()

    @Test
    fun onlyWhatIsNewIsAskedFor() {
        answer(500, listOf(link("a")), more = true)
        answer(620, listOf(link("b")), listOf(group("g", "Cuisine")))
        receive()
        answer(621, listOf(link("a", title = "Tarte")))
        receive()
        assertEquals(
            listOf("GET /changes?since=0", "GET /changes?since=500&epoch=e1", "GET /changes?since=620&epoch=e1"),
            server.calls,
        )
        assertEquals(setOf("a", "b"), names())
        assertEquals("Tarte", list().single { it.id == "a" }.title)
    }

    @Test
    fun removedElsewhere() {
        answer(3, listOf(link("a", group = "g"), link("b")), listOf(group("g", "Cuisine")))
        receive()
        library.thumbnail("b").writeText("x")
        answer(5, removed = listOf("group" to "g", "item" to "b"))
        receive()
        assertEquals("its items return to the Inbox", setOf("a"), names(Filter(group = INBOX)))
        assertTrue(runBlocking { library.groups.all().first() }.isEmpty())
        assertFalse(library.thumbnail("b").exists())
    }

    @Test
    fun aChangeWaitingHereIsKept() {
        answer(1, listOf(link("a", title = "Ancien")))
        receive()
        runBlocking { library.change(listOf("a")) { it.copy(title = "Ici") } }
        answer(2, listOf(link("a", title = "Ailleurs")))
        receive()
        assertEquals("Ici", list().single().title)
        // The server decides when it is sent: here the other change is more recent
        server.items["a"] = link("a", title = "Ailleurs")
        runBlocking { Sync(library, server).send() }
        assertEquals(Waiting.NO, list().single().waiting)
    }

    @Test
    fun everythingAgainAfterARestoredBackup() {
        answer(9, listOf(link("a"), link("lost")), listOf(group("g", "Cuisine"), group("old", "Vieux")))
        receive()
        runBlocking { library.saveLink(SharedLink("https://example.org/new", null)) }
        answer(0, reset = true, epoch = "e2")
        answer(1, listOf(link("a")), more = true, epoch = "e2")
        answer(2, listOf(link("c")), listOf(group("g", "Cuisine")), epoch = "e2")
        receive()
        assertEquals("GET /changes?since=1&epoch=e2", server.calls.last())
        val urls = list().map { it.url!!.substringAfterLast('/') }.toSet()
        assertEquals("what waits to be sent is kept", setOf("a", "c", "new"), urls)
        assertEquals(listOf("g"), runBlocking { library.groups.all().first() }.map { it.id })
    }

    @Test
    fun filtersAndSearch() {
        answer(
            1,
            listOf(
                link("a", title = "Crème brûlée", group = "g"), link("b", "https://example.org/100%_pur"),
                server.item("c", "image", "2026-01-02T00:00:00Z"),
                link("d").put("deleted_at", "2026-01-03T00:00:00Z"),
            ),
            listOf(group("g", "Desserts d'été")),
        )
        receive()
        assertEquals("newest first", "c", list().first().id)
        assertEquals(setOf("c"), names(Filter(type = "image")))
        assertEquals(setOf("b", "c"), names(Filter(group = INBOX)))
        assertEquals(setOf("a"), names(Filter(group = "g")))
        assertEquals(setOf("d"), names(Filter(trash = true)))
        assertEquals(setOf("a"), names(Filter(words = "BRULEE creme")))
        assertEquals("the name of the group counts", setOf("a"), names(Filter(words = "ete creme")))
        assertEquals(setOf("b"), names(Filter(words = "100%_")))
        assertEquals("% is not a joker", emptySet<String>(), names(Filter(words = "%_%")))
    }

    @Test
    fun anImageAddedInAGroup() {
        answer(1, groups = listOf(group("g", "Cuisine")))
        receive()
        runBlocking {
            val image = Item("i", "image", 1000, 1001, groupId = "g", mime = "image/png", waiting = Waiting.NEW)
            library.image("i").writeBytes("\u0089PNG\r\n\u001A\n pixels".toByteArray(Charsets.ISO_8859_1))
            library.items.put(image)
            Sync(library, server).send()
        }
        assertEquals("g", server.items.values.single().getString("group_id"))
        assertEquals(setOf("i"), names(Filter(group = "g")))
    }

    @Test
    fun oldImagesMakeRoom() = runBlocking {
        library.items.put(Item("waiting", "image", 1, waiting = Waiting.NEW))
        for ((age, name) in listOf("waiting", "old", "recent").withIndex()) {
            library.image(name).writeBytes(ByteArray(100))
            library.image(name).setLastModified(1_000_000L * (age + 1))
        }
        library.trim(250)
        assertTrue(library.image("waiting").exists())
        assertFalse(library.image("old").exists())
        assertTrue(library.image("recent").exists())
    }

    /** The database of the first version of the application, with an item not sent yet. */
    @Test
    fun updateFromTheFirstVersion() {
        val file = context.getDatabasePath("library-old.db").apply { parentFile!!.mkdirs() }
        val folder = "schemas/com.savefordidine.app.LibraryDatabase"
        val schema = JSONObject(File("$folder/1.json").readText()).getJSONObject("database")
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            for (table in schema.objects("entities")) {
                val name = table.getString("tableName")
                db.execSQL(table.getString("createSql").replace("\${TABLE_NAME}", name))
                for (index in table.optJSONArray("indices")?.let { JSONObject().put("i", it).objects("i") }.orEmpty()) {
                    db.execSQL(index.getString("createSql").replace("\${TABLE_NAME}", name))
                }
            }
            val queries = schema.getJSONArray("setupQueries")
            for (i in 0 until queries.length()) db.execSQL(queries.getString(i))
            db.version = 1
            val row = ContentValues().apply {
                put("id", "a")
                put("type", "url")
                put("url", "https://example.org/a")
                put("urlKey", "https://example.org/a")
                put("createdAt", 5)
                put("changedAt", 5)
                put("thumbnail", 0)
                put("search", "https://example.org/a")
                put("waiting", "NEW")
            }
            assertTrue(db.insert("items", null, row) >= 0)
        }
        val updated = Library(context, "old")
        runBlocking { Sync(updated, server).send() }
        assertEquals(Waiting.NO, runBlocking { updated.items.everything() }.single().waiting)
        assertEquals(1, server.items.size)
        updated.database.close()
    }
}
