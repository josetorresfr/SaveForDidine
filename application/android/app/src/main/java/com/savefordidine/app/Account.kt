package com.savefordidine.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import net.openid.appauth.AppAuthConfiguration
import net.openid.appauth.AuthState
import net.openid.appauth.AuthorizationException
import net.openid.appauth.AuthorizationRequest
import net.openid.appauth.AuthorizationResponse
import net.openid.appauth.AuthorizationService
import net.openid.appauth.AuthorizationServiceConfiguration
import net.openid.appauth.ResponseTypeValues
import net.openid.appauth.TokenRequest
import net.openid.appauth.TokenResponse
import net.openid.appauth.connectivity.ConnectionBuilder
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import kotlin.coroutines.Continuation
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private const val TAG = "Account"
private const val REDIRECT = "com.savefordidine.app:/oauth2redirect"

/** What the phone remembers between two starts. [auth] holds the tokens. */
data class Session(
    val server: String,
    /** Identifier of the person in Keycloak. */
    val sub: String,
    val name: String?,
    /** Access was withdrawn, or the session has ended: the person must sign in again. */
    val ended: Boolean,
    val auth: AuthState,
) {
    /** Names the files of this person on this phone. */
    val key get() = sha256("$server $sub").take(16)

    fun toJson(): String = JSONObject()
        .put("server", server).put("sub", sub).put("name", name).put("ended", ended)
        .put("auth", auth.jsonSerialize()).toString()

    companion object {
        fun fromJson(text: String) = JSONObject(text).run {
            Session(
                getString("server"), getString("sub"), text("name"), getBoolean("ended"),
                AuthState.jsonDeserialize(getJSONObject("auth")),
            )
        }
    }
}

class NotOurServer : IOException()

/** Signs in through the browser, so the password is never seen here, and keeps the person signed in. */
class Account(context: Context) {
    private val vault = Vault(File(context.noBackupFilesDir, "session"))
    private val lock = Mutex()

    /** Null when nobody is signed in. Read [load] first. */
    val session = MutableStateFlow<Session?>(null)

    private val connections = ConnectionBuilder { connect(it.toString()) }

    private val service by lazy {
        AuthorizationService(
            context,
            AppAuthConfiguration.Builder()
                .setConnectionBuilder(connections)
                .setSkipIssuerHttpsCheck(BuildConfig.DEBUG)
                .build(),
        )
    }

    suspend fun load() = withContext(Dispatchers.IO) {
        lock.withLock {
            if (session.value == null) {
                session.value = vault.read()?.let { runCatching { Session.fromJson(it) }.getOrNull() }
            }
        }
    }

    /** Checks the address, then prepares the sign-in page to open in the browser. */
    suspend fun signInPage(server: String, language: String): Intent {
        val info = withContext(Dispatchers.IO) { describe(server) }
        val issuer = Uri.parse(info.getString("issuer"))
        val configuration = suspendCancellableCoroutine { wait ->
            AuthorizationServiceConfiguration.fetchFromIssuer(issuer, { found, e -> wait.end(found, e) }, connections)
        }
        val request = AuthorizationRequest.Builder(
            configuration, info.getString("android_client_id"), ResponseTypeValues.CODE, Uri.parse(REDIRECT),
        ).setScopes("openid", "offline_access").setUiLocales(language)
            // Otherwise the browser could sign in the previous person again, without asking
            .setPrompt(AuthorizationRequest.Prompt.LOGIN)
            .build() // PKCE, state and nonce are automatic
        return service.getAuthorizationRequestIntent(request)
    }

    /** Back from the browser. */
    suspend fun finishSignIn(server: String, answer: Intent) {
        val response = AuthorizationResponse.fromIntent(answer)
        val auth = AuthState(response, AuthorizationException.fromIntent(answer))
        if (response == null) throw auth.authorizationException ?: IOException("no answer")
        requestTokens(auth, response.createTokenExchangeRequest())
        val claims = auth.parsedIdToken ?: throw IOException("no identity")
        val name = claims.additionalClaims["given_name"] as? String
        lock.withLock { keep(Session(server, claims.subject, name, false, auth)) }
    }

    /** The token to show to the server, renewed when it is too old, or when the server [refused] it. */
    suspend fun token(refused: Boolean): String = lock.withLock {
        val current = session.value
        if (current == null || current.ended) throw SignedOut()
        val auth = current.auth
        if (refused) auth.needsTokenRefresh = true
        if (auth.needsTokenRefresh) {
            try {
                requestTokens(auth, auth.createTokenRefreshRequest())
            } catch (e: AuthorizationException) {
                // Only a clear refusal means "signed out": a network or server failure must not
                if (e != AuthorizationException.TokenRequestErrors.INVALID_GRANT) throw IOException(e)
                keep(current.copy(ended = true))
                throw SignedOut()
            }
            keep(current)
        }
        auth.accessToken ?: throw SignedOut()
    }

    /** Forgets the tokens, and ends the session on the server when it can be reached. */
    suspend fun signOut() = lock.withLock {
        val auth = session.value?.auth
        withContext(Dispatchers.IO) { vault.clear() }
        session.value = null
        val token = auth?.refreshToken ?: return@withLock
        val page = auth.authorizationServiceConfiguration?.discoveryDoc?.docJson?.optString("revocation_endpoint")
        val client = auth.lastAuthorizationResponse?.request?.clientId
        if (page.isNullOrEmpty() || client == null) return@withLock
        withContext(Dispatchers.IO) {
            try {
                post(page, "client_id" to client, "token" to token)
            } catch (e: IOException) {
                Log.w(TAG, "the session was not ended on the server: ${e.javaClass.simpleName}")
            }
        }
    }

    private suspend fun keep(new: Session) {
        withContext(Dispatchers.IO) { vault.write(new.toJson()) }
        session.value = new
    }

    private suspend fun requestTokens(auth: AuthState, request: TokenRequest) {
        val tokens: TokenResponse = suspendCancellableCoroutine { wait ->
            service.performTokenRequest(request) { tokens, e -> wait.end(tokens, e) }
        }
        auth.update(tokens, null)
    }

    private fun <T : Any> Continuation<T>.end(found: T?, e: AuthorizationException?) =
        if (found != null) resume(found) else resumeWithException(e ?: IOException("no answer"))

    /** Public information of a SaveForDidine server. */
    private fun describe(server: String): JSONObject {
        val connection = connect("$server/api/v1/server")
        try {
            if (connection.responseCode != 200) throw NotOurServer()
            val text = connection.inputStream.use { it.readBytes().decodeToString() }
            val info = runCatching { JSONObject(text) }.getOrNull()
            return info?.takeIf { it.text("product") == "savefordidine" } ?: throw NotOurServer()
        } finally {
            connection.disconnect()
        }
    }

    private fun post(address: String, vararg form: Pair<String, String>) {
        val connection = connect(address)
        try {
            connection.doOutput = true
            val body = form.joinToString("&") { (name, value) -> "$name=${URLEncoder.encode(value, "UTF-8")}" }
            connection.outputStream.use { it.write(body.toByteArray()) }
            if (connection.responseCode != 200) throw IOException("status ${connection.responseCode}")
        } finally {
            connection.disconnect()
        }
    }
}
