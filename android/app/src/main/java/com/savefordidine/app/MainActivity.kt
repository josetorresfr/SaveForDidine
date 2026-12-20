package com.savefordidine.app

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.lifecycleScope
import com.savefordidine.app.ui.AccountScreen
import com.savefordidine.app.ui.AppTheme
import com.savefordidine.app.ui.GroupsScreen
import com.savefordidine.app.ui.ImageScreen
import com.savefordidine.app.ui.LibraryScreen
import com.savefordidine.app.ui.Look
import com.savefordidine.app.ui.SignInScreen
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.util.Locale

/** Shows the application in the language chosen in it, which may differ from the phone's. */
fun Context.inLanguage(language: String?): Context {
    if (language == null) return this
    val configuration = Configuration(resources.configuration).apply { setLocale(Locale.forLanguageTag(language)) }
    return createConfigurationContext(configuration)
}

class MainActivity : ComponentActivity() {
    private val account by viewModels<AccountViewModel>()
    private val library by viewModels<LibraryViewModel>()

    override fun attachBaseContext(base: Context) {
        val app = base.applicationContext as App
        super.attachBaseContext(base.inLanguage(app.preferences.value.language))
    }

    override fun onStart() {
        super.onStart()
        account.refresh()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Dark icons: the pages are light, and each screen sets its own afterwards
        enableEdgeToEdge(SystemBarStyle.light(0, 0), SystemBarStyle.light(0, 0))
        val app = application as App
        lifecycleScope.launch {
            // A new language means new words everywhere: the simplest is to draw the screen again
            app.preferences.map { it.language }.distinctUntilChanged().drop(1).collect { recreate() }
        }
        setContent {
            val preferences by app.preferences.collectAsState()
            val session by account.session.collectAsState()
            val current = session
            if (!account.ready) return@setContent
            if (current == null || current.ended) {
                val waiting by remember { app.library.value.items.waitingCount() }.collectAsState(0)
                AppTheme(Look.TURQUOISE) {
                    Surface(Modifier.fillMaxSize()) { SignInScreen(account, current?.server.orEmpty(), current != null, waiting) }
                }
                return@setContent
            }
            var screen by rememberSaveable { mutableStateOf("library") }
            var viewed by rememberSaveable { mutableStateOf<String?>(null) }
            val items by library.items.collectAsState()
            AppTheme(preferences.look) {
                Surface(Modifier.fillMaxSize()) {
                    val image = viewed?.let { id -> items?.find { it.id == id } }
                    when {
                        image != null -> ImageScreen(image) { viewed = null }
                        screen == "groups" -> GroupsScreen(library) { screen = "library" }
                        screen == "account" -> {
                            val waiting by remember { app.library.value.items.waitingCount() }.collectAsState(0)
                            AccountScreen(preferences, current.server, waiting, app::choose, account::signOut) { screen = "library" }
                        }
                        else -> LibraryScreen(library, account, current.server, { screen = "account" }, { screen = "groups" }) { viewed = it.id }
                    }
                }
            }
        }
    }
}

/** In the default browser, or in the matching application if Android proposes one. */
fun openLink(context: Context, address: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(address)))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, R.string.error_no_browser, Toast.LENGTH_LONG).show()
    }
}
