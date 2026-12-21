package com.savefordidine.app

import android.app.Application
import android.content.Intent
import android.util.Log
import androidx.activity.result.ActivityResult
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import net.openid.appauth.AuthorizationException
import java.io.IOException

/** Signing in and out, and the synchronisation asked for by the screen. */
class AccountViewModel(application: Application, private val saved: SavedStateHandle) : AndroidViewModel(application) {
    private val app = getApplication<App>()
    val session = app.account.session
    var ready by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<Int?>(null)
        private set

    /** The last synchronisation failed: what is shown may be old. */
    var offline by mutableStateOf(false)
        private set

    init {
        viewModelScope.launch {
            app.account.load()
            ready = true
        }
    }

    /** At each return to the application. */
    fun refresh() = work(R.string.error_failed) { synchronise() }

    private suspend fun synchronise() {
        offline = try {
            app.synchronise()
            false
        } catch (_: IOException) {
            SyncWorker.start(app)
            true
        } catch (_: SignedOut) {
            false // the sign-in screen says it
        }
    }

    fun signIn(typed: String, language: String, open: (Intent) -> Unit) = work(R.string.error_server) {
        val server = serverAddress(typed) ?: throw NotOurServer()
        saved["server"] = server // Android may stop the application while the browser is open
        open(app.account.signInPage(server, language))
    }

    fun signedIn(result: ActivityResult) {
        val server: String = saved["server"] ?: return
        val answer = result.data ?: return
        work(R.string.error_sign_in) {
            app.account.finishSignIn(server, answer)
            synchronise()
        }
    }

    fun signOut() = work(R.string.error_failed) { app.signOut() }

    private fun work(message: Int, action: suspend () -> Unit) {
        busy = true
        error = null
        viewModelScope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val closed = e == AuthorizationException.GeneralErrors.USER_CANCELED_AUTH_FLOW
                if (!closed) {
                    Log.w("Account", "failed: $e")
                    error = message
                }
            } finally {
                busy = false
            }
        }
    }
}
