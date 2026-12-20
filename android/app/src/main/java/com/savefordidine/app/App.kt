package com.savefordidine.app

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class App : Application() {
    val storage by lazy { Storage(this) }
    val account by lazy { Account(this) }

    /** Outlives the share screen: pressing Back must not interrupt a save. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
}
