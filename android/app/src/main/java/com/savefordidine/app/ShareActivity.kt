package com.savefordidine.app

import android.app.Application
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private const val TAG = "TrialA"
private const val SHOW_AFTER_MS = 500L
private const val ERROR_MS = 4_000L

/** Receives what another application shares, keeps it, confirms, and returns at once. */
class ShareActivity : ComponentActivity() {
    private val share by viewModels<ShareViewModel>()

    override fun onCreate(savedInstanceState: Bundle?) {
        val created = SystemClock.elapsedRealtime()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        share.start(intent, startedAt(created))
        lifecycleScope.launch {
            // Most saves end before a screen could even be drawn: nothing is shown until it is worth it
            if (withTimeoutOrNull(SHOW_AFTER_MS) { share.result() } == null) showCard()
            val result = share.result()
            if (result == R.string.saved) {
                // A toast stays visible over the previous application, so nobody waits for it
                Toast.makeText(applicationContext, getString(result), Toast.LENGTH_SHORT).show()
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
        MaterialTheme {
            Box(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp), Alignment.BottomCenter) {
                Surface(shape = RoundedCornerShape(24.dp), shadowElevation = 6.dp) {
                    Text(
                        stringResource(message),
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

class ShareViewModel(application: Application) : AndroidViewModel(application) {
    /** The text to show: "saving" until the end is known. */
    val message = MutableStateFlow(R.string.saving)

    private var started = false
    private var startedAt = 0L
    private var savedId: String? = null

    /** Does nothing the second time, when the screen is created again after a rotation. */
    fun start(intent: Intent, startedAt: Long) {
        if (started) return
        started = true
        this.startedAt = startedAt
        val app = getApplication<App>()
        app.scope.launch {
            message.value = try {
                val id = save(app.storage, intent)
                if (id == null) {
                    R.string.error_no_link
                } else {
                    val ms = SystemClock.elapsedRealtime() - startedAt
                    Log.i(TAG, "saved in $ms ms")
                    savedId = id
                    launch { app.storage.items.setDuration(id, ms) }
                    R.string.saved
                }
            } catch (_: NotAnImage) {
                R.string.error_not_image
            } catch (_: ImageTooBig) {
                R.string.error_too_big
            } catch (e: Exception) {
                Log.w(TAG, "save failed", e)
                R.string.error_failed
            }
        }
    }

    suspend fun result(): Int = message.first { it != R.string.saving }

    fun closed() {
        val id = savedId ?: return
        val ms = SystemClock.elapsedRealtime() - startedAt
        Log.i(TAG, "closed in $ms ms")
        getApplication<App>().run { scope.launch { storage.items.setClosed(id, ms) } }
    }

    private suspend fun save(storage: Storage, intent: Intent): String? {
        @Suppress("DEPRECATION") // the typed version is unreliable on Android 13
        val image = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
        if (intent.type?.startsWith("image/") == true && image != null) return storage.saveImage(image)
        val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT) ?: return null
        return findLink(text.toString())?.let { storage.saveLink(it) }
    }
}
