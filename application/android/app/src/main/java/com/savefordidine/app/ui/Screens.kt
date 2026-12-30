package com.savefordidine.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.savefordidine.app.App
import com.savefordidine.app.BuildConfig
import com.savefordidine.app.Group
import com.savefordidine.app.Item
import com.savefordidine.app.LibraryViewModel
import com.savefordidine.app.Preferences
import com.savefordidine.app.R
import com.savefordidine.app.downloadFile
import com.savefordidine.app.isVideo
import com.savefordidine.app.openLink
import com.savefordidine.app.shareItems
import kotlinx.coroutines.launch
import java.io.File

/** A page of its own, with a bar and a way back. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Page(title: String, onBack: () -> Unit, snackbar: SnackbarHostState? = null, content: @Composable (Modifier) -> Unit) {
    val look = LocalLook.current
    BackHandler(onBack = onBack)
    StatusIcons(look.bar)
    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    navigationIcon = { BarIcon(R.drawable.ic_back, stringResource(R.string.back), onBack) },
                    colors = barColors(look),
                )
                if (look.bar == look.page) HorizontalDivider(color = look.line)
            }
        },
        snackbarHost = { snackbar?.let { SnackbarHost(it) } },
    ) { content(Modifier.padding(it)) }
}

/** Create, rename, reorder and delete groups. Needs a network. */
@Composable
fun GroupsScreen(library: LibraryViewModel, onBack: () -> Unit) {
    val look = LocalLook.current
    val groups by library.groups.collectAsState()
    val counts by library.counts.collectAsState()
    var naming by remember { mutableStateOf<Group?>(null) }
    var adding by rememberSaveable { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<Group?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val resources = LocalResources.current
    LaunchedEffect(library.message) {
        val message = library.message ?: return@LaunchedEffect
        snackbar.showSnackbar(message.text(resources), withDismissAction = true)
        library.message = null
    }
    Page(stringResource(R.string.manage_groups), onBack, snackbar) { modifier ->
        LazyColumn(modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp)) {
            item {
                Column(Modifier.padding(bottom = 12.dp), Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.groups_hint), color = look.muted)
                    MainButton(stringResource(R.string.new_group), !library.busy) { adding = true }
                    if (groups.isEmpty()) Text(stringResource(R.string.no_groups), color = look.muted)
                }
            }
            itemsIndexed(groups, key = { _, group -> group.id }) { index, group ->
                Column {
                    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(group.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text("${counts.groups[group.id] ?: 0}", color = look.muted)
                        }
                        if (index > 0) BarIcon(R.drawable.ic_up, stringResource(R.string.move_up, group.name)) { library.moveGroup(group, -1) }
                        if (index < groups.lastIndex) {
                            BarIcon(R.drawable.ic_down, stringResource(R.string.move_down, group.name)) { library.moveGroup(group, 1) }
                        }
                        BarIcon(R.drawable.ic_edit, stringResource(R.string.rename_named, group.name)) { naming = group }
                        BarIcon(R.drawable.ic_delete, stringResource(R.string.delete_group_named, group.name)) { deleting = group }
                    }
                    HorizontalDivider(color = look.line)
                }
            }
        }
    }
    if (adding) {
        NameDialog(stringResource(R.string.new_group), "", stringResource(R.string.create), library.busy, onSave = {
            library.addGroup(it) { adding = false }
        }) { adding = false }
    }
    naming?.let { group ->
        NameDialog(stringResource(R.string.rename_group), group.name, stringResource(R.string.save), library.busy, onSave = {
            library.renameGroup(group, it) { naming = null }
        }) { naming = null }
    }
    deleting?.let { group ->
        val count = counts.groups[group.id] ?: 0
        ConfirmDialog(
            stringResource(R.string.delete_group_named, group.name),
            if (count == 0) stringResource(R.string.delete_group_empty) else pluralStringResource(R.plurals.delete_group_items, count, count),
            stringResource(R.string.delete_group),
            danger = true,
            busy = library.busy,
            onConfirm = {
                library.deleteGroup(group)
                deleting = null
            },
        ) { deleting = null }
    }
}

/** Look, language and signing out. The name and the password are changed on the website. */
@Composable
fun AccountScreen(
    preferences: Preferences,
    server: String,
    waiting: Int,
    onChoose: suspend (name: String, value: String) -> Unit,
    onSignOut: () -> Unit,
    onBack: () -> Unit,
) {
    val look = LocalLook.current
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var leaving by rememberSaveable { mutableStateOf(false) }
    var licences by rememberSaveable { mutableStateOf(false) }
    fun choose(name: String, value: String) = scope.launch {
        try {
            onChoose(name, value)
        } catch (e: Exception) {
            snackbar.showSnackbar(resources.getString(R.string.preference_error), withDismissAction = true)
        }
    }
    val language = preferences.language ?: resources.configuration.locales[0].language.takeIf { it == "en" } ?: "fr"
    Page(stringResource(R.string.account), onBack, snackbar) { modifier ->
        Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), Arrangement.spacedBy(12.dp)) {
            Text(
                preferences.name?.let { stringResource(R.string.welcome, it) } ?: stringResource(R.string.welcome_no_name),
                style = MaterialTheme.typography.headlineMedium,
            )
            Text(server, color = look.muted)
            Text(stringResource(R.string.theme), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.theme_hint), color = look.muted)
            Choices(
                Look.entries.map { it.id to stringResource(it.title) },
                preferences.look.id,
                Look.entries.associate { it.id to stringResource(it.hint) },
            ) { choose("theme", it!!) }
            Text(stringResource(R.string.language), style = MaterialTheme.typography.titleLarge)
            Choices(listOf("fr" to "Français", "en" to "English"), language) { choose("language", it!!) }
            Text(stringResource(R.string.identity), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.identity_hint), color = look.muted)
            OutlinedButton({ openLink(context, "$server/account") }, Modifier.heightIn(min = 44.dp), shape = MaterialTheme.shapes.small) {
                Text(stringResource(R.string.open_website))
            }
            HorizontalDivider(color = look.line)
            MainButton(stringResource(R.string.sign_out)) { leaving = true }
            HorizontalDivider(color = look.line)
            Text(stringResource(R.string.version, BuildConfig.VERSION_NAME), color = look.muted)
            OtherButton(stringResource(R.string.licences)) { licences = true }
        }
    }
    if (leaving) {
        ConfirmDialog(
            stringResource(R.string.sign_out_question),
            if (waiting == 0) stringResource(R.string.sign_out_safe) else pluralStringResource(R.plurals.sign_out_waiting, waiting, waiting),
            stringResource(R.string.sign_out),
            onConfirm = {
                leaving = false
                onSignOut()
            },
        ) { leaving = false }
    }
    if (licences) {
        val text = remember { context.assets.open("licenses.txt").use { it.readBytes().decodeToString() } }
        AlertDialog(
            { licences = false },
            confirmButton = { OtherButton(stringResource(R.string.close)) { licences = false } },
            title = { Text(stringResource(R.string.licences)) },
            text = { Text(text, Modifier.verticalScroll(rememberScrollState()), style = MaterialTheme.typography.bodySmall) },
        )
    }
}

@Composable
private fun Problem(text: Int, modifier: Modifier) =
    Text(stringResource(text), modifier.padding(24.dp), color = Color.White)

/** An image, with zoom, or a video on the whole screen, and buttons to send it or keep a copy in the phone's album. */
@Composable
fun FileScreen(item: Item, onClose: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as App
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val resources = LocalResources.current
    BackHandler(onBack = onClose)
    StatusIcons(Color.Black)
    val file by produceState<Result<File>?>(null, item.id) { value = runCatching { app.picture(item, whole = true) } }
    var unreadable by remember(item.id) { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        when (val found = file) {
            null -> CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color.White)
            else -> found.fold(
                {
                    when {
                        unreadable -> Problem(R.string.video_unreadable, Modifier.align(Alignment.Center))
                        item.isVideo -> VideoPlayer(it, nameOf(item), { unreadable = true }, Modifier.fillMaxSize().safeDrawingPadding())
                        else -> ZoomImage(it, nameOf(item), Modifier.fillMaxSize())
                    }
                },
                { Problem(R.string.file_unavailable, Modifier.align(Alignment.Center)) },
            )
        }
        Row(Modifier.safeDrawingPadding().fillMaxWidth().background(Color.Black.copy(alpha = 0.5f))) {
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.material3.LocalContentColor provides Color.White,
            ) {
                BarIcon(R.drawable.ic_close, stringResource(R.string.close), onClose)
                Box(Modifier.weight(1f))
                BarIcon(R.drawable.ic_share, stringResource(R.string.share)) { scope.launch { shareItems(context, app, listOf(item)) } }
                BarIcon(R.drawable.ic_download, stringResource(R.string.download)) {
                    scope.launch {
                        val done = runCatching { downloadFile(context, app.picture(item, whole = true), item) }.isSuccess
                        snackbar.showSnackbar(resources.getString(if (done) R.string.downloaded else R.string.error_failed))
                    }
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).safeDrawingPadding())
    }
}
