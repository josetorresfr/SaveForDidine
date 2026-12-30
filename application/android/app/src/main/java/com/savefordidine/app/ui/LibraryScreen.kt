package com.savefordidine.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.savefordidine.app.AccountViewModel
import com.savefordidine.app.App
import com.savefordidine.app.Counts
import com.savefordidine.app.Filter
import com.savefordidine.app.Group
import com.savefordidine.app.INBOX
import com.savefordidine.app.Item
import com.savefordidine.app.LibraryViewModel
import com.savefordidine.app.R
import com.savefordidine.app.Waiting
import com.savefordidine.app.isVideo
import com.savefordidine.app.openLink
import com.savefordidine.app.readable
import com.savefordidine.app.shareItems
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** "12 mars 2026", in the language of the application. */
@Composable
fun dateOf(ms: Long): String {
    val locale = LocalConfiguration.current.locales[0]
    val format = remember(locale) { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale) }
    return Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(format)
}

/** The title, or the address without its technical parts, or "Image of <date>", "Video of <date>". */
@Composable
fun nameOf(item: Item): String =
    item.title ?: item.url?.let(::readable) ?: stringResource(if (item.isVideo) R.string.video_of else R.string.image_of, dateOf(item.createdAt))

private fun siteOf(item: Item) = item.url?.let { readable(it).substringBefore('/') }

@Composable
fun BarIcon(icon: Int, description: String, onClick: () -> Unit) {
    IconButton(onClick) { Icon(painterResource(icon), description) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    library: LibraryViewModel,
    account: AccountViewModel,
    server: String,
    onAccount: () -> Unit,
    onGroups: () -> Unit,
    onFile: (Item) -> Unit,
) {
    val look = LocalLook.current
    val context = LocalContext.current
    val app = context.applicationContext as App
    val filter by library.filter.collectAsState()
    val items by library.items.collectAsState()
    val groups by library.groups.collectAsState()
    val counts by library.counts.collectAsState()
    val names = remember(groups) { groups.associate { it.id to it.name } }
    var searching by rememberSaveable { mutableStateOf(filter.words.isNotEmpty()) }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var moving by rememberSaveable { mutableStateOf<String?>(null) }
    var asking by rememberSaveable { mutableStateOf<String?>(null) }
    val selecting = library.chosen.isNotEmpty()
    val snackbar = remember { SnackbarHostState() }
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()

    LaunchedEffect(library.message) {
        val message = library.message ?: return@LaunchedEffect
        val undo = message.undo
        val answer = snackbar.showSnackbar(
            message.text(resources),
            actionLabel = if (undo != null) resources.getString(R.string.undo) else null,
            withDismissAction = true,
            duration = if (undo != null) SnackbarDuration.Long else SnackbarDuration.Short,
        )
        if (answer == SnackbarResult.ActionPerformed) undo?.invoke()
        library.message = null
    }

    BackHandler(selecting) { library.clearSelection() }
    BackHandler(!selecting && searching) {
        searching = false
        library.search("")
    }
    BackHandler(!selecting && !searching && filter != Filter()) { library.show(Filter()) }
    StatusIcons(if (selecting) look.ink else look.bar)

    val title = when {
        filter.trash -> stringResource(R.string.trash)
        filter.group == INBOX -> stringResource(R.string.inbox)
        filter.group != null -> names[filter.group] ?: ""
        else -> stringResource(R.string.all)
    }

    Scaffold(
        topBar = {
            Column {
                when {
                    selecting -> SelectionBar(library, filter.trash, onMove = { asking = "move" }) {
                        val chosen = items.orEmpty().filter { it.id in library.chosen }
                        scope.launch { shareItems(context, app, chosen) }
                    }
                    searching -> SearchBar(filter.words, library::search) {
                        searching = false
                        library.search("")
                    }
                    else -> TopAppBar(
                        { Text(stringResource(R.string.app_name)) },
                        actions = {
                            BarIcon(R.drawable.ic_search, stringResource(R.string.search)) { searching = true }
                            BarIcon(R.drawable.ic_account, stringResource(R.string.account), onAccount)
                        },
                        colors = barColors(look),
                    )
                }
                if (!searching) Places(filter, groups, counts, library::show, onGroups)
                val newVersion by app.newVersion.collectAsState()
                newVersion?.takeIf { !selecting && !searching }?.let { name ->
                    NewVersion(name, onInstall = { openLink(context, "$server/download") }) { app.newVersion.value = null }
                }
                if (look.bar == look.page) HorizontalDivider(color = look.line)
            }
        },
        floatingActionButton = {
            if (!filter.trash && !selecting) {
                FloatingActionButton(
                    { asking = "add" },
                    shape = RoundedCornerShape(look.control),
                    containerColor = look.brand,
                    contentColor = look.brandInk,
                ) { Icon(painterResource(R.drawable.ic_add), stringResource(R.string.add)) }
            }
        },
        snackbarHost = {
            SnackbarHost(snackbar) {
                Snackbar(it, shape = RoundedCornerShape(look.card), containerColor = look.ink, contentColor = look.page)
            }
        },
    ) { inside ->
        PullToRefreshBox(account.busy, account::refresh, Modifier.padding(inside).fillMaxSize()) {
            val header: @Composable () -> Unit = {
                Header(
                    if (filter.words.isNotEmpty()) stringResource(R.string.results_for, filter.words) else title,
                    filter, account.offline, items?.isNotEmpty() == true, library::show,
                ) { asking = "empty" }
            }
            val card: @Composable (Item) -> Unit = { item ->
                ItemCard(
                    item,
                    if (filter.group == null) names[item.groupId] else null,
                    item.id in library.chosen,
                    selecting,
                    onOpen = { if (item.url != null) openLink(context, item.url) else onFile(item) },
                    onSelect = { library.select(item.id) },
                    onMove = if (filter.trash) null else ({ moving = item.id }),
                    onEdit = if (filter.trash) null else ({ editing = item.id }),
                )
            }
            val shown = items
            when {
                shown == null -> Unit
                shown.isEmpty() -> LazyColumn(Modifier.fillMaxSize()) {
                    item { header() }
                    item { Nothing(filter, counts.all == 0) }
                }
                else -> Items(look, shown, header, card)
            }
        }
    }

    editing?.let { id ->
        val item = items?.find { it.id == id }
        if (item == null) {
            editing = null
        } else {
            EditDialog(
                item, groups, onClose = { editing = null },
                onSave = { title, note, group -> library.edit(id, title, note, group) },
                onDelete = { library.delete(listOf(id)) },
            )
        }
    }
    moving?.let { id ->
        val item = items?.find { it.id == id }
        if (item == null) {
            moving = null
        } else {
            MoveDialog(
                1, groups, library.busy, current = item.groupId,
                onMove = { group ->
                    if (group?.id != item.groupId) library.move(listOf(id), group)
                    moving = null
                },
                onNew = { name -> library.addGroup(name, listOf(id)) { moving = null } },
            ) { moving = null }
        }
    }
    when (asking) {
        "add" -> AddDialog(onLink = library::addLink, onFiles = library::addFiles) { asking = null }
        "move" -> MoveDialog(
            library.chosen.size, groups, library.busy,
            onMove = { group ->
                library.move(library.chosen, group)
                asking = null
            },
            onNew = { name -> library.addGroup(name, library.chosen) { asking = null } },
        ) { asking = null }
        "empty" -> ConfirmDialog(
            stringResource(R.string.empty_the_trash), stringResource(R.string.empty_trash_question),
            stringResource(R.string.delete_for_ever), danger = true, busy = library.busy,
            onConfirm = { library.emptyTrash { asking = null } },
        ) { asking = null }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun barColors(look: Look) = TopAppBarDefaults.topAppBarColors(
    containerColor = look.bar,
    titleContentColor = look.barInk,
    actionIconContentColor = look.barInk,
    navigationIconContentColor = look.barInk,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SelectionBar(library: LibraryViewModel, trash: Boolean, onMove: () -> Unit, onShare: () -> Unit) {
    val look = LocalLook.current
    val ids = library.chosen
    TopAppBar(
        { Text(pluralStringResource(R.plurals.selected_count, ids.size, ids.size)) },
        navigationIcon = { BarIcon(R.drawable.ic_close, stringResource(R.string.clear_selection), library::clearSelection) },
        actions = {
            if (trash) {
                BarIcon(R.drawable.ic_restore, stringResource(R.string.restore)) { library.restore(ids) }
            } else {
                BarIcon(R.drawable.ic_share, stringResource(R.string.share), onShare)
                BarIcon(R.drawable.ic_move, stringResource(R.string.move), onMove)
                BarIcon(R.drawable.ic_delete, stringResource(R.string.delete)) { library.delete(ids) }
            }
            BarIcon(R.drawable.ic_select_all, stringResource(R.string.select_all), library::selectAll)
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = look.ink,
            titleContentColor = look.page,
            actionIconContentColor = look.page,
            navigationIconContentColor = look.page,
        ),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SearchBar(words: String, onChange: (String) -> Unit, onClose: () -> Unit) {
    val look = LocalLook.current
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    TopAppBar(
        {
            TextField(
                words,
                onChange,
                Modifier.fillMaxWidth().focusRequester(focus),
                placeholder = { Text(stringResource(R.string.search)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    focusedTextColor = look.barInk,
                    unfocusedTextColor = look.barInk,
                    focusedPlaceholderColor = look.barInk,
                    unfocusedPlaceholderColor = look.barInk,
                    cursorColor = look.barInk,
                    focusedIndicatorColor = look.barInk,
                    unfocusedIndicatorColor = look.barInk,
                ),
            )
        },
        navigationIcon = { BarIcon(R.drawable.ic_back, stringResource(R.string.close), onClose) },
        actions = {
            if (words.isNotEmpty()) BarIcon(R.drawable.ic_close, stringResource(R.string.clear)) { onChange("") }
        },
        colors = barColors(look),
    )
}

/** All, Inbox, the groups and the Trash, on one line that scrolls. */
@Composable
private fun Places(filter: Filter, groups: List<Group>, counts: Counts, onShow: (Filter) -> Unit, onGroups: () -> Unit) {
    val look = LocalLook.current
    val here = when {
        filter.trash -> "trash"
        else -> filter.group ?: "all"
    }
    LazyRow(
        Modifier.fillMaxWidth().background(look.bar),
        contentPadding = PaddingValues(12.dp, 4.dp, 12.dp, 8.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        item { Place(here == "all", stringResource(R.string.all), counts.all) { onShow(Filter()) } }
        item { Place(here == INBOX, stringResource(R.string.inbox), counts.inbox) { onShow(Filter(INBOX)) } }
        items(groups, key = { it.id }) { group ->
            Place(here == group.id, group.name, counts.groups[group.id] ?: 0) { onShow(Filter(group.id)) }
        }
        item { Place(false, stringResource(R.string.manage_groups), null, R.drawable.ic_groups, onGroups) }
        item { Place(here == "trash", stringResource(R.string.trash), counts.trash, R.drawable.ic_delete) { onShow(Filter(trash = true)) } }
    }
}

@Composable
private fun Place(current: Boolean, name: String, count: Int?, icon: Int? = null, onClick: () -> Unit) {
    val look = LocalLook.current
    val here = stringResource(R.string.current_place)
    Surface(
        onClick,
        Modifier.heightIn(min = 44.dp).semantics { if (current) stateDescription = here },
        shape = RoundedCornerShape(look.control),
        color = if (current) look.select else Color.Transparent,
        contentColor = if (current) look.selectInk else look.barInk,
    ) {
        Row(Modifier.padding(12.dp, 10.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            icon?.let { Icon(painterResource(it), null, Modifier.size(18.dp)) }
            Text(
                name,
                Modifier.widthIn(max = 160.dp),
                style = if (current) MaterialTheme.typography.titleSmall else MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            count?.let { Text("$it", style = MaterialTheme.typography.labelMedium) }
        }
    }
}

/** A newer version is on the server: the website's download page explains how to install it. */
@Composable
private fun NewVersion(name: String, onInstall: () -> Unit, onLater: () -> Unit) {
    val look = LocalLook.current
    Surface(color = look.select, contentColor = look.selectInk) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.new_version, name), Modifier.weight(1f).padding(vertical = 8.dp))
            TextButton(onInstall, Modifier.heightIn(min = 44.dp)) {
                Text(stringResource(R.string.install), color = look.selectInk, style = MaterialTheme.typography.titleSmall)
            }
            BarIcon(R.drawable.ic_close, stringResource(R.string.later), onLater)
        }
    }
}

@Composable
private fun Header(
    title: String, filter: Filter, offline: Boolean, any: Boolean, onShow: (Filter) -> Unit, onEmpty: () -> Unit,
) {
    val look = LocalLook.current
    Column(Modifier.padding(16.dp, 12.dp, 16.dp, 4.dp), Arrangement.spacedBy(8.dp)) {
        if (offline) Text(stringResource(R.string.server_unreachable), color = look.muted)
        Text(title, style = MaterialTheme.typography.headlineMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (filter.trash) {
            Text(stringResource(R.string.trash_hint), color = look.muted)
            if (any) {
                TextButton(onEmpty, Modifier.heightIn(min = 44.dp)) {
                    Icon(painterResource(R.drawable.ic_delete), null, Modifier.size(18.dp), tint = look.danger)
                    Text(stringResource(R.string.empty_the_trash), Modifier.padding(start = 8.dp), color = look.danger)
                }
            }
        } else {
            // Scrolls when large text makes the four choices wider than the screen
            Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(4.dp)) {
                for ((type, name) in listOf(null to R.string.type_all, "url" to R.string.type_url, "image" to R.string.type_image, "video" to R.string.type_video)) {
                    val current = filter.type == type
                    Surface(
                        { onShow(filter.copy(type = type)) },
                        Modifier.heightIn(min = 44.dp).semantics { selected = current },
                        shape = RoundedCornerShape(look.control),
                        color = if (current) look.select else Color.Transparent,
                        contentColor = if (current) look.selectInk else look.ink,
                    ) {
                        Box(Modifier.padding(14.dp, 10.dp)) {
                            Text(
                                stringResource(name),
                                style = if (current) MaterialTheme.typography.titleSmall else MaterialTheme.typography.labelMedium,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Nothing(filter: Filter, libraryEmpty: Boolean) {
    val look = LocalLook.current
    val text = when {
        filter.trash -> R.string.empty_trash
        filter.words.isNotEmpty() -> 0
        libraryEmpty -> R.string.empty
        filter.group == INBOX -> R.string.empty_inbox
        else -> R.string.empty_here
    }
    Text(
        if (text == 0) stringResource(R.string.nothing_found, filter.words) else stringResource(text),
        Modifier.fillMaxWidth().padding(24.dp, 40.dp),
        color = look.muted,
        textAlign = TextAlign.Center,
    )
}

/** The layout of each theme: even grid, compact list, or prints of different heights. */
@Composable
private fun Items(look: Look, items: List<Item>, header: @Composable () -> Unit, card: @Composable (Item) -> Unit) {
    val bottom = PaddingValues(start = 12.dp, end = 12.dp, bottom = 96.dp)
    when (look) {
        Look.GARDEN -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
            item(contentType = "header") { header() }
            items(items, key = { it.id }, contentType = { "item" }) { card(it) }
        }
        Look.TURQUOISE -> LazyVerticalGrid(
            GridCells.Adaptive(150.dp), Modifier.fillMaxSize(), contentPadding = bottom,
            verticalArrangement = Arrangement.spacedBy(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }, contentType = "header") { header() }
            items(items, key = { it.id }, contentType = { "item" }) { card(it) }
        }
        Look.ALBUM -> LazyVerticalStaggeredGrid(
            StaggeredGridCells.Adaptive(150.dp), Modifier.fillMaxSize(), contentPadding = bottom,
            verticalItemSpacing = 14.dp, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(span = StaggeredGridItemSpan.FullLine, contentType = "header") { header() }
            items(items, key = { it.id }, contentType = { "item" }) { card(it) }
        }
    }
}

/** Photo album: prints of three heights, following the shape of the image. */
private fun printHeight(item: Item): Dp {
    val ratio = if (item.width != null && item.height != null && item.height > 0) item.width.toFloat() / item.height else 1.6f
    return when {
        ratio > 1.2f -> 128.dp
        ratio > 0.8f -> 176.dp
        else -> 232.dp
    }
}

@Composable
private fun ItemCard(
    item: Item,
    group: String?,
    selected: Boolean,
    selecting: Boolean,
    onOpen: () -> Unit,
    onSelect: () -> Unit,
    onMove: (() -> Unit)?,
    onEdit: (() -> Unit)?,
) {
    val look = LocalLook.current
    val app = LocalContext.current.applicationContext as App
    val name = nameOf(item)
    val site = siteOf(item)
    val state = when {
        item.problem != null -> stringResource(R.string.refused)
        item.waiting != Waiting.NO -> stringResource(R.string.waiting)
        else -> null
    }
    val details = listOfNotNull(site ?: stringResource(if (item.isVideo) R.string.video else R.string.image), group, dateOf(item.createdAt), state)
        .joinToString(" · ")
    val chosen = stringResource(R.string.item_selected)
    val open = stringResource(R.string.open)
    val select = stringResource(R.string.select)
    val shape = RoundedCornerShape(look.card)
    val click = Modifier
        .combinedClickable(
            onClickLabel = if (selecting) select else open,
            onLongClickLabel = select,
            role = Role.Button,
            onLongClick = onSelect,
            onClick = if (selecting) onSelect else onOpen,
        )
        .semantics {
            this.selected = selected
            if (selected) stateDescription = chosen
        }
    val picture: @Composable (Modifier) -> Unit = { modifier ->
        Box(modifier) {
            // A link has a picture once the server has read it from the site
            val has = item.url == null || item.thumbnail
            Picture("${item.id}/$has", site?.take(1)?.uppercase().orEmpty(), Modifier.fillMaxSize()) {
                if (has) runCatching { app.picture(item, whole = false) }.getOrNull() else null
            }
            if (item.isVideo) PlayMark(Modifier.align(Alignment.Center))
            if (selecting) Check(selected, Modifier.align(Alignment.TopStart).padding(8.dp))
        }
    }
    val words: @Composable (Modifier) -> Unit = { modifier ->
        Row(modifier, verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f).padding(top = 8.dp, bottom = 8.dp)) {
                Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    details,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (item.problem != null) look.danger else look.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            // Visible on every card: moving one item must not need the long press that selects
            if (onMove != null && !selecting) {
                IconButton(onMove) {
                    Icon(painterResource(R.drawable.ic_move), stringResource(R.string.move_named, name), tint = look.muted)
                }
            }
            if (onEdit != null && !selecting) {
                IconButton(onEdit) {
                    Icon(painterResource(R.drawable.ic_edit), stringResource(R.string.edit_named, name), tint = look.muted)
                }
            }
        }
    }
    val outline = if (selected) BorderStroke(3.dp, look.brand) else null
    when (look) {
        Look.GARDEN -> Column {
            Row(
                Modifier.fillMaxWidth().then(click).background(if (selected) look.select else Color.Transparent)
                    .padding(start = 12.dp, top = 6.dp, bottom = 6.dp),
                Arrangement.spacedBy(16.dp),
                Alignment.CenterVertically,
            ) {
                picture(Modifier.size(96.dp, 64.dp).clip(shape))
                words(Modifier.weight(1f))
            }
            HorizontalDivider(color = look.line)
        }
        Look.TURQUOISE -> Surface(Modifier.fillMaxWidth(), shape = shape, color = Color.White, border = outline) {
            Column(click) {
                picture(Modifier.fillMaxWidth().height(128.dp))
                // a minimum only: larger text makes the card taller instead of cutting it
                words(Modifier.padding(start = 12.dp).heightIn(min = 88.dp))
            }
        }
        Look.ALBUM -> Surface(
            Modifier.fillMaxWidth().shadow(6.dp, shape),
            shape = shape,
            color = Color.White,
            border = outline,
        ) {
            Column(click.padding(8.dp)) {
                picture(Modifier.fillMaxWidth().height(printHeight(item)))
                words(Modifier.padding(start = 4.dp))
            }
        }
    }
}

@Composable
private fun PlayMark(modifier: Modifier) = Surface(
    modifier.size(40.dp), shape = CircleShape, color = Color.Black.copy(alpha = 0.6f), contentColor = Color.White,
) { Icon(painterResource(R.drawable.ic_play), null, Modifier.padding(10.dp)) }

/** Not shown by colour alone: a tick. */
@Composable
private fun Check(on: Boolean, modifier: Modifier) {
    val look = LocalLook.current
    Surface(
        modifier.size(26.dp),
        shape = RoundedCornerShape(6.dp),
        color = if (on) look.brand else Color.White,
        border = BorderStroke(2.dp, if (on) look.brand else look.ink),
    ) {
        if (on) Icon(painterResource(R.drawable.ic_check), null, Modifier.padding(3.dp), tint = look.brandInk)
    }
}
