package com.savefordidine.app.ui

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.savefordidine.app.AccountViewModel
import com.savefordidine.app.R

@Composable
fun SignInScreen(account: AccountViewModel, server: String, ended: Boolean, waiting: Int) {
    var typed by rememberSaveable { mutableStateOf(server) }
    val language = if (LocalResources.current.configuration.locales[0].language == "en") "en" else "fr"
    val browser = rememberLauncherForActivityResult(StartActivityForResult()) {
        if (it.resultCode == Activity.RESULT_OK || it.data != null) account.signedIn(it)
    }
    fun go() = account.signIn(typed, language, browser::launch)
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
        Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        Alignment.CenterHorizontally,
    ) {
        // The whole portrait, never cropped; short enough to leave the form in sight
        Image(
            painterResource(R.drawable.portrait),
            null,
            Modifier.fillMaxWidth().heightIn(max = 360.dp),
            Alignment.Center,
            ContentScale.Fit,
        )
        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium)
        if (ended) Text(stringResource(R.string.session_ended))
        if (waiting > 0) Text(pluralStringResource(R.plurals.waiting_sign_in, waiting, waiting))
        OutlinedTextField(
            typed,
            { typed = it },
            Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.server_address)) },
            supportingText = { Text(stringResource(R.string.server_hint)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                autoCorrectEnabled = false, keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go,
            ),
            keyboardActions = KeyboardActions(onGo = { if (!account.busy) go() }),
        )
        account.error?.let {
            Text(
                stringResource(it),
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                color = MaterialTheme.colorScheme.error,
            )
        }
        Button(::go, enabled = !account.busy && typed.isNotBlank()) { Text(stringResource(R.string.sign_in)) }
    }
}
