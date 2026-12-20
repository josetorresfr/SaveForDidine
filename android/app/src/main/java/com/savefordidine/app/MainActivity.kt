package com.savefordidine.app

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.format.DateUtils
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.savefordidine.app.ui.AppTheme
import com.savefordidine.app.ui.LocalLook
import com.savefordidine.app.ui.Picture
import com.savefordidine.app.ui.SignInScreen
import com.savefordidine.app.ui.StatusIcons
import com.savefordidine.app.ui.ZoomImage

class MainActivity : ComponentActivity() {
    private val account by viewModels<AccountViewModel>()

    override fun onStart() {
        super.onStart()
        account.refresh()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Dark icons: the pages are light, and the bar of the list sets its own
        enableEdgeToEdge(SystemBarStyle.light(0, 0), SystemBarStyle.light(0, 0))
        val app = application as App
        setContent {
            AppTheme {
                Surface(Modifier.fillMaxSize()) {
                    val session by account.session.collectAsState()
                    val library by app.library.collectAsState()
                    val items by remember(library) { library.items.newest() }.collectAsState(null)
                    val current = session
                    if (account.ready) {
                        if (current == null || current.ended) {
                            val waiting = items?.count { it.waiting != Waiting.NO } ?: 0
                            SignInScreen(account, current?.server.orEmpty(), current != null, waiting)
                        } else {
                            ListScreen(account, library, items)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ListScreen(account: AccountViewModel, library: Library, items: List<Item>?) {
    val context = LocalContext.current
    val look = LocalLook.current
    var viewed by remember { mutableStateOf<Item?>(null) }
    var leaving by rememberSaveable { mutableStateOf(false) }
    StatusIcons(if (viewed == null) look.bar else Color.Black)
    Scaffold(
        topBar = {
            TopAppBar(
                { Text(stringResource(R.string.app_name)) },
                actions = {
                    TextButton({ leaving = true }) { Text(stringResource(R.string.sign_out), color = look.barInk) }
                },
                colors = TopAppBarDefaults.topAppBarColors(look.bar, titleContentColor = look.barInk),
            )
        },
    ) { inside ->
        PullToRefreshBox(account.busy, account::refresh, Modifier.padding(inside).fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize()) {
                if (account.offline) {
                    item { Text(stringResource(R.string.server_unreachable), Modifier.padding(16.dp, 12.dp)) }
                }
                if (items?.isEmpty() == true) {
                    item { Text(stringResource(R.string.empty), Modifier.padding(16.dp)) }
                }
                items(items.orEmpty(), key = { it.id }) { item ->
                    ItemRow(item, library) {
                        if (item.url != null) openLink(context, item.url) else viewed = item
                    }
                }
            }
        }
    }
    viewed?.let { item ->
        BackHandler { viewed = null }
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            ZoomImage(library.image(item.id), stringResource(R.string.image), Modifier.fillMaxSize())
        }
    }
    if (leaving) {
        val waiting = items.orEmpty().count { it.waiting != Waiting.NO }
        AlertDialog(
            { leaving = false },
            confirmButton = {
                TextButton({
                    leaving = false
                    account.signOut()
                }) { Text(stringResource(R.string.sign_out)) }
            },
            dismissButton = { TextButton({ leaving = false }) { Text(stringResource(R.string.cancel)) } },
            title = { Text(stringResource(R.string.sign_out_question)) },
            text = {
                Text(
                    if (waiting == 0) {
                        stringResource(R.string.sign_out_safe)
                    } else {
                        pluralStringResource(R.plurals.sign_out_waiting, waiting, waiting)
                    },
                )
            },
        )
    }
}

@Composable
private fun ItemRow(item: Item, library: Library, open: () -> Unit) {
    val context = LocalContext.current
    val look = LocalLook.current
    val site = item.url?.let { readable(it).substringBefore('/') }
    Row(
        Modifier.fillMaxWidth().clickable(onClick = open).padding(16.dp, 8.dp),
        Arrangement.spacedBy(12.dp),
        Alignment.CenterVertically,
    ) {
        val shape = Modifier.size(80.dp, 60.dp).clip(MaterialTheme.shapes.medium)
        Picture(item.id, site?.take(1)?.uppercase().orEmpty(), shape) {
            library.image(item.id).takeIf { it.exists() }
        }
        Column {
            Text(
                item.title ?: item.url?.let(::readable) ?: stringResource(R.string.image),
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val state = when {
                item.problem != null -> stringResource(R.string.refused)
                item.waiting != Waiting.NO -> stringResource(R.string.waiting)
                else -> null
            }
            val date = DateUtils.formatDateTime(context, item.createdAt, DateUtils.FORMAT_ABBREV_ALL)
            Text(
                listOfNotNull(site, date, state).joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
                color = if (item.problem != null) look.danger else look.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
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
