package com.savefordidine.app

import android.app.Application
import androidx.core.content.edit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class App : Application() {
    val account by lazy { Account(this) }

    /** Outlives the share screen: pressing Back must not interrupt a save. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // Outside the encrypted session: the share screen cannot wait for it to be read
    private val settings by lazy { getSharedPreferences("settings", MODE_PRIVATE) }

    /** Library of the person signed in, or the one that waits for a first sign-in. */
    val library by lazy { MutableStateFlow(Library(this, settings.getString("account", "")!!)) }

    private val working = Mutex()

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
            Sync(library.value, Api(session.server, account::token)).send()
        }
    }
}
