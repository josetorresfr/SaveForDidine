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
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.lifecycleScope
import com.savefordidine.app.ui.AppTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private const val TAG = "Share"
private const val SHOW_AFTER_MS = 500L
private const val ERROR_MS = 4_000L

/** Receives what another application shares, keeps it, confirms, and returns at once. */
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
            if (withTimeoutOrNull(SHOW_AFTER_MS) { share.result() } == null) showCard()
            val result = share.result()
            if (result.saved) {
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
        val preferences by (application as App).preferences.collectAsState()
        AppTheme(preferences.look) {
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

/** How a share ended, in words. */
class Outcome(private val message: Int, val saved: Boolean, private val count: Int = 0, private val failed: Int = 0) {
    fun text(context: Context): String {
        val text = if (count > 1) {
            context.resources.getQuantityString(R.plurals.saved_images, count, count)
        } else {
            context.getString(message)
        }
        if (count == 0 || failed == 0) return text
        return text + " " + context.resources.getQuantityString(R.plurals.refused_images, failed, failed)
    }
}

class ShareViewModel(application: Application) : AndroidViewModel(application) {
    /** Null until the end is known. */
    val message = MutableStateFlow<Outcome?>(null)

    private var started = false
    private var startedAt = 0L

    /** Does nothing the second time, when the screen is created again after a rotation. */
    fun start(intent: Intent, startedAt: Long) {
        if (started) return
        started = true
        this.startedAt = startedAt
        val app = getApplication<App>()
        app.scope.launch {
            val outcome = save(app.library.value, intent)
            Log.i(TAG, "${if (outcome.saved) "saved" else "refused"} in ${SystemClock.elapsedRealtime() - startedAt} ms")
            message.value = outcome
            if (outcome.saved) SyncWorker.start(app)
        }
    }

    suspend fun result(): Outcome = message.filterNotNull().first()

    fun closed() {
        Log.i(TAG, "closed in ${SystemClock.elapsedRealtime() - startedAt} ms")
    }

    private suspend fun save(library: Library, intent: Intent): Outcome {
        val images = if (intent.type?.startsWith("image/") == true) imagesOf(intent) else emptyList()
        if (images.isNotEmpty()) return saveImages(library, images)
        val link = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.let { findLink(it.toString()) }
            ?: return Outcome(R.string.error_no_link, false)
        return try {
            when (library.saveLink(link)) {
                Saved.NEW -> Outcome(R.string.saved, true)
                Saved.KNOWN -> Outcome(R.string.already_saved, true)
                Saved.RESTORED -> Outcome(R.string.restored, true)
            }
        } catch (e: Exception) {
            Log.w(TAG, "save failed", e)
            Outcome(R.string.error_failed, false)
        }
    }

    /** Each image is saved apart: a bad one does not prevent the others. */
    private suspend fun saveImages(library: Library, images: List<Uri>): Outcome {
        var error = R.string.error_failed
        var count = 0
        for (image in images) {
            try {
                library.saveImage(image)
                count++
            } catch (_: NotAnImage) {
                error = R.string.error_not_image
            } catch (_: ImageTooBig) {
                error = R.string.error_too_big
            } catch (e: Exception) {
                Log.w(TAG, "save failed", e)
            }
        }
        return Outcome(if (count > 0) R.string.saved else error, count > 0, count, images.size - count)
    }

    @Suppress("DEPRECATION") // the typed versions are unreliable on Android 13
    private fun imagesOf(intent: Intent): List<Uri> =
        if (intent.action == Intent.ACTION_SEND_MULTIPLE) {
            intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty().filterNotNull()
        } else {
            listOfNotNull(intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))
        }
}
