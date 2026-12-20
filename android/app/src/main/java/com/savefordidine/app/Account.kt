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
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.coroutines.Continuation
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private const val TAG = "Account"
private const val REDIRECT = "com.savefordidine.app:/oauth2redirect"

enum class Check { OK, UNREACHABLE, REFUSED }

/** What the phone remembers between two starts. [auth] holds the tokens. */
data class Session(
    val server: String,
    val name: String?,
    val signedInAt: Long,
    val checkedAt: Long?,
    val lastCheck: Check,
    val auth: AuthState,
) {
    fun toJson(): String = JSONObject()
        .put("server", server).put("name", name).put("signedInAt", signedInAt).put("checkedAt", checkedAt)
        .put("lastCheck", lastCheck.name).put("auth", auth.jsonSerialize()).toString()

    companion object {
        fun fromJson(text: String) = JSONObject(text).run {
            Session(
                getString("server"),
                if (has("name")) getString("name") else null,
                getLong("signedInAt"),
                if (has("checkedAt")) getLong("checkedAt") else null,
                Check.valueOf(getString("lastCheck")),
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

    private val connections = ConnectionBuilder { uri ->
        if (!isAllowed(uri.scheme, uri.host)) throw IOException("address refused")
        (URL(uri.toString()).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
            instanceFollowRedirects = false
        }
    }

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
        val (status, info) = withContext(Dispatchers.IO) { get("$server/api/v1/server") }
        if (status != 200 || info?.optString("product") != "savefordidine") throw NotOurServer()
        val issuer = Uri.parse(info.getString("issuer"))
        val configuration = suspendCancellableCoroutine { wait ->
            AuthorizationServiceConfiguration.fetchFromIssuer(issuer, { found, e -> wait.end(found, e) }, connections)
        }
        val request = AuthorizationRequest.Builder(
            configuration, info.getString("android_client_id"), ResponseTypeValues.CODE, Uri.parse(REDIRECT),
        ).setScopes("openid", "offline_access").setUiLocales(language).build() // PKCE, state and nonce are automatic
        return service.getAuthorizationRequestIntent(request)
    }

    /** Back from the browser. */
    suspend fun finishSignIn(server: String, answer: Intent) {
        val response = AuthorizationResponse.fromIntent(answer)
        val auth = AuthState(response, AuthorizationException.fromIntent(answer))
        if (response == null) throw auth.authorizationException ?: IOException("no answer")
        requestTokens(auth, response.createTokenExchangeRequest())
        lock.withLock { keep(Session(server, null, System.currentTimeMillis(), null, Check.UNREACHABLE, auth)) }
        check()
    }

    /** Proves that the phone is still signed in: renews the token if needed, then calls the server. */
    suspend fun check() = lock.withLock {
        val current = session.value ?: return@withLock
        val auth = current.auth
        val checked = try {
            if (auth.needsTokenRefresh) requestTokens(auth, auth.createTokenRefreshRequest())
            val (status, me) = withContext(Dispatchers.IO) { get("${current.server}/api/v1/me", auth.accessToken) }
            when (status) {
                200 -> current.copy(
                    name = me?.optString("name"), checkedAt = System.currentTimeMillis(), lastCheck = Check.OK,
                )
                401 -> {
                    auth.needsTokenRefresh = true // this token is no use, but the session may still be good
                    current.copy(lastCheck = Check.REFUSED)
                }
                else -> current.copy(lastCheck = Check.UNREACHABLE)
            }
        } catch (e: AuthorizationException) {
            // Only a clear refusal means "signed out": a network or server failure must not
            val refused = e == AuthorizationException.TokenRequestErrors.INVALID_GRANT
            current.copy(lastCheck = if (refused) Check.REFUSED else Check.UNREACHABLE)
        } catch (_: IOException) {
            current.copy(lastCheck = Check.UNREACHABLE)
        }
        Log.i(TAG, "check: ${checked.lastCheck}")
        keep(checked)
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

    private fun get(address: String, token: String? = null): Pair<Int, JSONObject?> {
        val connection = connections.openConnection(Uri.parse(address))
        try {
            token?.let { connection.setRequestProperty("Authorization", "Bearer $it") }
            val status = connection.responseCode
            if (status != 200) return status to null
            val text = connection.inputStream.use { it.readBytes().decodeToString() }
            return status to runCatching { JSONObject(text) }.getOrNull()
        } finally {
            connection.disconnect()
        }
    }

    private fun post(address: String, vararg form: Pair<String, String>) {
        val connection = connections.openConnection(Uri.parse(address))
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
