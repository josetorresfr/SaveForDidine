package com.savefordidine.app

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.text.format.DateUtils
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResult
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import net.openid.appauth.AuthorizationException

class AccountViewModel(application: Application, private val saved: SavedStateHandle) : AndroidViewModel(application) {
    private val account = getApplication<App>().account
    val session = account.session
    var ready by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<Int?>(null)
        private set

    /** At each return to the application: this is what trial B observes. */
    fun refresh() = work(R.string.error_failed) {
        account.load()
        ready = true
        account.check()
    }

    fun signIn(typed: String, language: String, open: (Intent) -> Unit) = work(R.string.error_server) {
        val server = serverAddress(typed) ?: throw NotOurServer()
        saved["server"] = server // Android may stop the application while the browser is open
        open(account.signInPage(server, language))
    }

    fun signedIn(result: ActivityResult) {
        val server: String = saved["server"] ?: return
        val answer = result.data ?: return
        work(R.string.error_sign_in) { account.finishSignIn(server, answer) }
    }

    fun signOut() = work(R.string.error_failed) { account.signOut() }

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

@Composable
fun AccountPanel(account: AccountViewModel) {
    if (!account.ready) return
    val session by account.session.collectAsState()
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        session?.let { Status(it) }
        if (session == null || session?.lastCheck == Check.REFUSED) SignIn(account, session?.server.orEmpty())
        account.error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
        if (session != null) {
            Row {
                TextButton(account::refresh, enabled = !account.busy) { Text(stringResource(R.string.check_again)) }
                TextButton(account::signOut, enabled = !account.busy) { Text(stringResource(R.string.sign_out)) }
            }
        }
    }
}

@Composable
private fun Status(session: Session) {
    val context = LocalContext.current
    fun date(at: Long) =
        DateUtils.formatDateTime(context, at, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME)
    val title = when (session.lastCheck) {
        Check.REFUSED -> stringResource(R.string.session_ended)
        else -> stringResource(R.string.signed_in_as, session.name ?: "…")
    }
    Text(title, style = MaterialTheme.typography.titleMedium)
    if (session.lastCheck == Check.UNREACHABLE) Text(stringResource(R.string.server_unreachable))
    Text(stringResource(R.string.signed_in_since, date(session.signedInAt)))
    session.checkedAt?.let { Text(stringResource(R.string.last_check, date(it))) }
}

@Composable
private fun SignIn(account: AccountViewModel, server: String) {
    var typed by rememberSaveable { mutableStateOf(server) }
    val language = if (LocalResources.current.configuration.locales[0].language == "en") "en" else "fr"
    val browser = rememberLauncherForActivityResult(StartActivityForResult()) {
        if (it.resultCode == Activity.RESULT_OK || it.data != null) account.signedIn(it)
    }
    fun go() = account.signIn(typed, language, browser::launch)
    OutlinedTextField(
        typed,
        { typed = it },
        Modifier.fillMaxWidth(),
        label = { Text(stringResource(R.string.server_address)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            autoCorrectEnabled = false, keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go,
        ),
        keyboardActions = KeyboardActions(onGo = { if (!account.busy) go() }),
    )
    Button(::go, enabled = !account.busy && typed.isNotBlank()) { Text(stringResource(R.string.sign_in)) }
}
