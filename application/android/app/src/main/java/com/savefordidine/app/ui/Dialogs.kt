package com.savefordidine.app.ui

import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Surface
import androidx.compose.material3.TopAppBar
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.savefordidine.app.Group
import com.savefordidine.app.Item
import com.savefordidine.app.R
import android.net.Uri

/** The main action of a dialog, in the brand colour, or in red when it deletes. */
@Composable
fun MainButton(text: String, enabled: Boolean = true, danger: Boolean = false, onClick: () -> Unit) {
    val look = LocalLook.current
    Button(
        onClick,
        Modifier.heightIn(min = 44.dp),
        enabled = enabled,
        shape = MaterialTheme.shapes.small,
        colors = if (danger) ButtonDefaults.buttonColors(look.danger, androidx.compose.ui.graphics.Color.White) else ButtonDefaults.buttonColors(),
    ) { Text(text) }
}

@Composable
fun OtherButton(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    TextButton(onClick, Modifier.heightIn(min = 44.dp), enabled = enabled) { Text(text) }
}

@Composable
fun ConfirmDialog(
    title: String,
    text: String,
    confirm: String,
    danger: Boolean = false,
    busy: Boolean = false,
    onConfirm: () -> Unit,
    onClose: () -> Unit,
) {
    AlertDialog(
        onClose,
        confirmButton = { MainButton(confirm, !busy, danger, onConfirm) },
        dismissButton = { OtherButton(stringResource(R.string.cancel), onClick = onClose) },
        title = { Text(title) },
        text = { Text(text) },
    )
}

/** A name to type: a new group, or a new name for one. */
@Composable
fun NameDialog(title: String, initial: String, confirm: String, busy: Boolean, onSave: (String) -> Unit, onClose: () -> Unit) {
    var name by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onClose,
        confirmButton = { MainButton(confirm, !busy && name.isNotBlank()) { onSave(name.trim()) } },
        dismissButton = { OtherButton(stringResource(R.string.cancel), onClick = onClose) },
        title = { Text(title) },
        text = {
            OutlinedTextField(
                name, { name = it.take(60) }, Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.group_name)) }, singleLine = true,
            )
        },
    )
}

/** One choice among several, each line tappable as a whole. */
@Composable
fun Choices(options: List<Pair<String?, String>>, chosen: String?, hints: Map<String?, String> = emptyMap(), onChoose: (String?) -> Unit) {
    Column(Modifier.selectableGroup()) {
        for ((value, name) in options) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .selectable(value == chosen, role = Role.RadioButton) { onChoose(value) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(value == chosen, null, Modifier.padding(end = 12.dp))
                Column {
                    Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    hints[value]?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = LocalLook.current.muted) }
                }
            }
        }
    }
}

private fun groupChoices(groups: List<Group>, inbox: String) = listOf<Pair<String?, String>>(null to inbox) + groups.map { it.id to it.name }

/** On the whole screen, so that "Save" stays visible above the keyboard. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditDialog(
    item: Item,
    groups: List<Group>,
    onClose: () -> Unit,
    onSave: (title: String, note: String, group: String?) -> Unit,
    onDelete: () -> Unit,
) {
    val look = LocalLook.current
    val context = LocalContext.current
    var title by rememberSaveable { mutableStateOf(item.title.orEmpty()) }
    var note by rememberSaveable { mutableStateOf(item.note.orEmpty()) }
    var group by rememberSaveable { mutableStateOf(item.groupId) }
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(), color = look.page) {
            Column(Modifier.fillMaxSize().imePadding()) {
                TopAppBar(
                    { Text(stringResource(R.string.edit), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    navigationIcon = { BarIcon(R.drawable.ic_close, stringResource(R.string.cancel), onClose) },
                    actions = {
                        TextButton(
                            {
                                onSave(title, note, group)
                                onClose()
                            },
                            Modifier.heightIn(min = 44.dp),
                        ) { Text(stringResource(R.string.save), color = look.barInk) }
                    },
                    colors = barColors(look),
                    windowInsets = WindowInsets.statusBars,
                )
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(16.dp),
                    Arrangement.spacedBy(12.dp),
                ) {
                    Text(nameOf(item), style = MaterialTheme.typography.titleLarge, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    OutlinedTextField(
                        title, { title = it.take(500) }, Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.title)) }, singleLine = true,
                    )
                    OutlinedTextField(
                        note, { note = it.take(10_000) }, Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.note)) }, minLines = 3,
                    )
                    Text(stringResource(R.string.group), style = MaterialTheme.typography.titleSmall)
                    Choices(groupChoices(groups, stringResource(R.string.inbox)), group) { group = it }
                    HorizontalDivider(color = look.line)
                    item.url?.let { Text(it, color = look.muted, maxLines = 3, overflow = TextOverflow.Ellipsis) }
                    item.size?.let { size ->
                        val dimensions = if (item.width != null) "${item.width} × ${item.height} · " else ""
                        Text(dimensions + Formatter.formatShortFileSize(context, size), color = look.muted)
                    }
                    Text(stringResource(R.string.saved_on, dateOf(item.createdAt)), color = look.muted)
                    OutlinedButton(
                        {
                            onDelete()
                            onClose()
                        },
                        Modifier.heightIn(min = 44.dp),
                        shape = MaterialTheme.shapes.small,
                    ) { Text(stringResource(R.string.delete), color = look.danger) }
                }
            }
        }
    }
}

@Composable
fun MoveDialog(
    count: Int,
    groups: List<Group>,
    busy: Boolean,
    onMove: (Group?) -> Unit,
    onNew: (String) -> Unit,
    /** The group of the one item moved, null for the Inbox; "" when several are moved and none is marked. */
    current: String? = "",
    onClose: () -> Unit,
) {
    var name by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onClose,
        confirmButton = {},
        dismissButton = { OtherButton(stringResource(R.string.cancel), onClick = onClose) },
        title = { Text(pluralStringResource(R.plurals.move_count, count, count)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                Choices(groupChoices(groups, stringResource(R.string.inbox)), current) { id -> onMove(groups.find { it.id == id }) }
                HorizontalDivider(color = LocalLook.current.line)
                OutlinedTextField(
                    name, { name = it.take(60) }, Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.new_group)) }, singleLine = true,
                )
                MainButton(stringResource(R.string.create_and_move), !busy && name.isNotBlank()) { onNew(name.trim()) }
            }
        },
    )
}

/** A link typed or pasted, or images and videos from the phone. */
@Composable
fun AddDialog(onLink: (String) -> Boolean, onFiles: (List<Uri>) -> Unit, onClose: () -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    var refused by rememberSaveable { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(PickMultipleVisualMedia(50)) {
        onFiles(it)
        if (it.isNotEmpty()) onClose()
    }
    fun add() {
        if (onLink(text)) onClose() else refused = true
    }
    AlertDialog(
        onClose,
        confirmButton = { MainButton(stringResource(R.string.add), text.isNotBlank(), onClick = ::add) },
        dismissButton = { OtherButton(stringResource(R.string.cancel), onClick = onClose) },
        title = { Text(stringResource(R.string.add)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    text,
                    {
                        text = it
                        refused = false
                    },
                    Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.link)) },
                    isError = refused,
                    supportingText = if (refused) ({ Text(stringResource(R.string.error_NOT_A_LINK)) }) else null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                    singleLine = true,
                )
                Text(stringResource(R.string.or_files), style = MaterialTheme.typography.titleSmall)
                OutlinedButton(
                    { pick.launch(PickVisualMediaRequest(PickVisualMedia.ImageAndVideo)) },
                    Modifier.heightIn(min = 44.dp),
                    shape = MaterialTheme.shapes.small,
                ) { Text(stringResource(R.string.choose_files)) }
            }
        },
    )
}
