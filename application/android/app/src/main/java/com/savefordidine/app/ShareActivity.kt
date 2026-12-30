package com.savefordidine.app

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.lifecycleScope
import com.savefordidine.app.ui.AppTheme
import com.savefordidine.app.ui.LocalLook
import com.savefordidine.app.ui.OtherButton
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private const val TAG = "Share"
private const val SHOW_AFTER_MS = 500L
private const val ERROR_MS = 4_000L

/** Receives what another application shares, lets the person choose a group if there are any, keeps it, confirms, and returns. */
class ShareActivity : ComponentActivity() {
    private val share by viewModels<ShareViewModel>()

    override fun attachBaseContext(base: Context) {
        val app = base.applicationContext as App
        super.attachBaseContext(base.inLanguage(app.preferences.value.language))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val created = SystemClock.elapsedRealtime()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        share.start(intent, startedAt(created))
        lifecycleScope.launch {
            // Most saves end before a screen could even be drawn: nothing is shown until it is worth it
            val early = withTimeoutOrNull(SHOW_AFTER_MS) { merge(share.message.filterNotNull(), share.choices.filterNotNull()).first() }
            if (early !is Outcome) showCard()
            val result = share.result()
            if (result.cancelled) {
                Toast.makeText(applicationContext, R.string.share_cancelled, Toast.LENGTH_SHORT).show()
            } else if (result.saved) {
                // A toast stays visible over the previous application, so nobody waits for it
                Toast.makeText(applicationContext, result.text(this@ShareActivity), Toast.LENGTH_SHORT).show()
                share.closed()
            } else {
                showCard()
                delay(ERROR_MS)
            }
            finish()
        }
    }

    private fun showCard() = setContent {
        val message by share.message.collectAsState()
        val choices by share.choices.collectAsState()
        val preferences by (application as App).preferences.collectAsState()
        AppTheme(preferences.look) {
            choices?.let { groups ->
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.32f))) {
                    Box(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp), Alignment.BottomCenter) {
                        GroupPicker(groups, share::choose, share::cancel)
                    }
                }
                return@AppTheme
            }
            Box(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp), Alignment.BottomCenter) {
                Surface(shape = RoundedCornerShape(24.dp), shadowElevation = 6.dp) {
                    Text(
                        message?.text(LocalContext.current) ?: stringResource(R.string.saving),
                        Modifier.padding(24.dp, 16.dp).semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
            }
        }
    }

    private companion object {
        var processIsNew = true

        /** When Android had to start the application for this share, that time counts too. */
        fun startedAt(created: Long): Long {
            val processStart = Process.getStartElapsedRealtime()
            val cold = processIsNew && created - processStart < 10_000
            processIsNew = false
            return if (cold) processStart else created
        }
    }
}

/** The Inbox first, for no group, then each group: one tap saves there. */
@Composable
private fun GroupPicker(groups: List<Group>, onChoose: (String?) -> Unit, onCancel: () -> Unit) {
    BackHandler(onBack = onCancel)
    val look = LocalLook.current
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), shadowElevation = 6.dp) {
        Column(Modifier.padding(top = 20.dp, bottom = 8.dp)) {
            Text(
                stringResource(R.string.save_in_group),
                Modifier.padding(horizontal = 24.dp).padding(bottom = 8.dp).semantics { heading() },
                style = MaterialTheme.typography.titleLarge,
            )
            LazyColumn(Modifier.weight(1f, fill = false)) {
                item {
                    Choice(stringResource(R.string.inbox), stringResource(R.string.no_group), look.muted) { onChoose(null) }
                }
                items(groups, key = { it.id }) { group -> Choice(group.name) { onChoose(group.id) } }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), Arrangement.End) {
                OtherButton(stringResource(R.string.cancel), onClick = onCancel)
            }
        }
    }
}

@Composable
private fun Choice(name: String, hint: String? = null, hintColor: Color = Color.Unspecified, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        hint?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = hintColor) }
    }
}

/** What was shared, read before anything is saved. */
private sealed interface Content {
    class Files(val uris: List<Uri>) : Content
    class Link(val link: SharedLink) : Content
}

/** How a share ended, in words. */
class Outcome(
    private val message: Int,
    val saved: Boolean,
    private val count: Int = 0,
    private val failed: Int = 0,
    /** Left without choosing: nothing was saved, and that is not an error. */
    val cancelled: Boolean = false,
) {
    fun text(context: Context): String {
        val text = if (count > 1) {
            context.resources.getQuantityString(R.plurals.saved_files, count, count)
        } else {
            context.getString(message)
        }
        if (count == 0 || failed == 0) return text
        return text + " " + context.resources.getQuantityString(R.plurals.refused_files, failed, failed)
    }
}

class ShareViewModel(application: Application) : AndroidViewModel(application) {
    /** Null until the end is known. */
    val message = MutableStateFlow<Outcome?>(null)

    /** The groups to choose from, while the person chooses; null otherwise. */
    val choices = MutableStateFlow<List<Group>?>(null)

    private var started = false
    private var decided = false
    private var startedAt = 0L
    private var content: Content? = null

    /** Does nothing the second time, when the screen is created again after a rotation. */
    fun start(intent: Intent, startedAt: Long) {
        if (started) return
        started = true
        this.startedAt = startedAt
        val found = contentOf(intent)
        if (found == null) {
            decided = true
            message.value = Outcome(R.string.error_no_link, false)
            return
        }
        content = found
        val app = getApplication<App>()
        app.scope.launch {
            // Without groups there is nothing to choose: it is saved at once, in the Inbox
            val groups = app.library.value.groups.all().first()
            if (groups.isEmpty()) save(null) else choices.value = groups
        }
    }

    /** [groupId] null is the Inbox. Only the first choice counts. */
    fun choose(groupId: String?) {
        if (decided) return
        decided = true
        choices.value = null
        getApplication<App>().scope.launch { save(groupId) }
    }

    fun cancel() {
        if (decided) return
        decided = true
        choices.value = null
        Log.i(TAG, "cancelled")
        message.value = Outcome(R.string.share_cancelled, false, cancelled = true)
    }

    private suspend fun save(groupId: String?) {
        decided = true
        val app = getApplication<App>()
        val outcome = when (val found = content!!) {
            is Content.Files -> saveFiles(app.library.value, found.uris, groupId)
            is Content.Link -> saveLink(app.library.value, found.link, groupId)
        }
        Log.i(TAG, "${if (outcome.saved) "saved" else "refused"} in ${SystemClock.elapsedRealtime() - startedAt} ms")
        message.value = outcome
        if (outcome.saved) SyncWorker.start(app)
    }

    suspend fun result(): Outcome = message.filterNotNull().first()

    fun closed() {
        Log.i(TAG, "closed in ${SystemClock.elapsedRealtime() - startedAt} ms")
    }

    private fun contentOf(intent: Intent): Content? {
        // "*/*" when images and videos are shared together
        val type = intent.type.orEmpty()
        val hasFiles = type == "*/*" || type.startsWith("image/") || type.startsWith("video/")
        val files = if (hasFiles) filesOf(intent) else emptyList()
        if (files.isNotEmpty()) return Content.Files(files)
        return intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.let { findLink(it.toString()) }?.let(Content::Link)
    }

    private suspend fun saveLink(library: Library, link: SharedLink, groupId: String?): Outcome {
        return try {
            when (library.saveLink(link, groupId)) {
                Saved.NEW -> Outcome(R.string.saved, true)
                Saved.KNOWN -> Outcome(R.string.already_saved, true)
                Saved.RESTORED -> Outcome(R.string.restored, true)
            }
        } catch (e: Exception) {
            Log.w(TAG, "save failed", e)
            Outcome(R.string.error_failed, false)
        }
    }

    /** Each file is saved apart: a bad one does not prevent the others. */
    private suspend fun saveFiles(library: Library, files: List<Uri>, groupId: String?): Outcome {
        var error = R.string.error_failed
        var count = 0
        for (file in files) {
            try {
                library.saveFile(file, groupId)
                count++
            } catch (_: NotAccepted) {
                error = R.string.error_not_accepted
            } catch (_: TooBig) {
                error = R.string.error_too_big
            } catch (e: Exception) {
                Log.w(TAG, "save failed", e)
            }
        }
        return Outcome(if (count > 0) R.string.saved else error, count > 0, count, files.size - count)
    }

    @Suppress("DEPRECATION") // the typed versions are unreliable on Android 13
    private fun filesOf(intent: Intent): List<Uri> =
        if (intent.action == Intent.ACTION_SEND_MULTIPLE) {
            intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty().filterNotNull()
        } else {
            listOfNotNull(intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))
        }
}
