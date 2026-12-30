package com.savefordidine.app

import android.app.Application
import android.content.SharedPreferences
import androidx.core.content.edit
import com.savefordidine.app.ui.Look
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException

/** What the person chose on the website or here. A null language is the one of the phone. */
data class Preferences(val look: Look = Look.TURQUOISE, val language: String? = null, val name: String? = null)

class App : Application() {
    val account by lazy { Account(this) }

    /** Outlives the share screen: pressing Back must not interrupt a save. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // Outside the encrypted session: the share screen cannot wait for it to be read
    private val settings by lazy { getSharedPreferences("settings", MODE_PRIVATE) }

    /** Library of the person signed in, or the one that waits for a first sign-in. */
    val library by lazy { MutableStateFlow(Library(this, settings.getString("account", "")!!)) }

    val preferences by lazy { MutableStateFlow(settings.readPreferences()) }

    /** Name of a newer version offered by the server (APK-6); null when there is none or it was put aside. */
    val newVersion = MutableStateFlow<String?>(null)
    private var versionChecked = false

    private val working = Mutex()
    private val downloads = Semaphore(4)

    /** Opens the library of the person who signed in, with what was shared before. */
    private suspend fun attach(session: Session) {
        val old = library.value
        if (old.key == session.key) return
        val mine = Library(this, session.key)
        if (old.key.isEmpty()) mine.adopt(old)
        use(mine)
        forget(old)
    }

    /** Items not sent yet stay on the phone, until the same person signs in again. */
    suspend fun signOut() = withContext(Dispatchers.IO) {
        account.signOut()
        working.withLock {
            val old = library.value
            use(Library(this@App, ""))
            forget(old)
            // The language stays: it may be the only one the next person reads
            keep(Preferences(language = preferences.value.language))
        }
    }

    private suspend fun forget(old: Library) {
        if (old.key.isNotEmpty() && old.items.waiting() == 0) old.delete()
    }

    private fun use(new: Library) {
        settings.edit(commit = true) { putString("account", new.key) }
        library.value = new
    }

    /** Throws an IOException when it must be tried again. */
    suspend fun synchronise() = withContext(Dispatchers.IO) {
        account.load()
        working.withLock {
            val session = account.session.value ?: return@withLock
            attach(session)
            val api = Api(session.server, account::token)
            val sync = Sync(library.value, api)
            var failure: IOException? = null
            try {
                sync.send()
            } catch (e: IOException) {
                failure = e // perhaps only one image: receiving may still work
            }
            sync.receive()
            keepPreferences(api.get("/me"))
            if (!versionChecked) checkVersion(api)
            library.value.trim()
            failure?.let { throw it }
        }
    }

    /** Once each time the application starts. A server without a published version answers NO_APK. */
    private suspend fun checkVersion(api: Remote) {
        try {
            val offered = api.get("/app/version")
            versionChecked = true
            if (offered.getInt("version_code") > BuildConfig.VERSION_CODE) newVersion.value = offered.getString("version_name")
        } catch (e: ApiError) {
            versionChecked = true
        }
    }

    private suspend fun api(): Remote {
        account.load()
        val session = account.session.value ?: throw SignedOut()
        return Api(session.server, account::token)
    }

    /** A change that the phone cannot make alone: groups, emptying the Trash. */
    suspend fun online(action: suspend (Remote, Sync) -> Unit) = withContext(Dispatchers.IO) {
        val api = api()
        val sync = Sync(library.value, api)
        action(api, sync)
        sync.receive()
    }

    suspend fun choose(name: String, value: String) = withContext(Dispatchers.IO) {
        keepPreferences(api().send("PATCH", "/me", JSONObject().put(name, value)))
    }

    /** The image or the video of an item, or its small picture. Fetched once, then kept on the phone. */
    suspend fun picture(item: Item, whole: Boolean): File = withContext(Dispatchers.IO) {
        val library = library.value
        val image = library.image(item.id)
        val part = if (!whole) "thumbnail" else if (item.isVideo) "video" else "image"
        val wanted = if (whole) image else library.thumbnail(item.id)
        val here = listOf(wanted, image).find { it.exists() }
        if (here != null) {
            here.setLastModified(System.currentTimeMillis()) // the oldest viewed are removed first
            return@withContext here
        }
        downloads.withPermit {
            if (!wanted.exists()) api().download("/items/${item.id}/$part", wanted)
        }
        wanted
    }

    private fun keepPreferences(me: JSONObject) =
        keep(Preferences(Look.of(me.text("theme")), me.text("language") ?: preferences.value.language, me.text("name")))

    private fun keep(new: Preferences) {
        if (new == preferences.value) return
        settings.edit(commit = true) {
            putString("look", new.look.id)
            putString("language", new.language)
            putString("name", new.name)
        }
        preferences.value = new
    }
}

private fun SharedPreferences.readPreferences() =
    Preferences(Look.of(getString("look", null)), getString("language", null), getString("name", null))
