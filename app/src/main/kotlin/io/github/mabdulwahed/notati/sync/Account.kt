package io.github.mabdulwahed.notati.sync

import android.content.SharedPreferences
import android.net.Uri
import android.util.Base64
import androidx.core.content.edit
import kotlinx.serialization.json.*
import java.io.IOException
import java.security.MessageDigest
import java.security.SecureRandom

/** The sign-in is no longer valid, and only the user can renew it. */
class SignedOut : IOException("signed out")

/**
 * Signing in to a personal Microsoft account: the browser shows Microsoft's own page and comes back with a code (OAuth 2.0 with PKCE).
 * The app sees no password. What it gets reaches its own folder in OneDrive and nothing else there.
 */
class Account(private val prefs: SharedPreferences, private val authority: String = "https://login.microsoftonline.com/consumers/oauth2/v2.0", private val clock: () -> Long = System::currentTimeMillis) {
    val id get() = prefs.getString("id", null)
    val email get() = prefs.getString("email", null).orEmpty()
    val signedIn get() = prefs.contains("refresh")

    /** The page to open in the browser. */
    fun signInPage(): Uri {
        val (state, verifier) = random() to random()
        prefs.edit { putString("state", state); putString("verifier", verifier) }
        return Uri.parse("$authority/authorize").buildUpon()
            .appendQueryParameter("client_id", CLIENT).appendQueryParameter("response_type", "code").appendQueryParameter("response_mode", "query")
            .appendQueryParameter("redirect_uri", RETURN).appendQueryParameter("scope", SCOPE).appendQueryParameter("state", state)
            .appendQueryParameter("code_challenge", encode(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))).appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("prompt", "select_account").build()
    }

    /** Ends a sign-in with the link the browser came back with. False if it was given up or is not from here. Not for the main thread. */
    fun finish(link: Uri): Boolean {
        val state = prefs.getString("state", null) ?: return false
        if (!link.toString().startsWith(RETURN) || link.getQueryParameter("state") != state) return false
        val verifier = prefs.getString("verifier", "")!!
        prefs.edit { remove("state"); remove("verifier") }
        if (link.getQueryParameter("error") == "access_denied") return false
        val code = link.getQueryParameter("code") ?: throw IOException(link.getQueryParameter("error_description") ?: link.getQueryParameter("error") ?: "no code")
        keep(ask(mapOf("grant_type" to "authorization_code", "code" to code, "redirect_uri" to RETURN, "code_verifier" to verifier)))
        return true
    }

    /** What requests to OneDrive carry. Renewed shortly before its hour is over. Not for the main thread. */
    @Synchronized fun token(): String {
        val refresh = prefs.getString("refresh", null) ?: throw SignedOut()
        if (prefs.getLong("until", 0) - 5 * 60_000 > clock()) return prefs.getString("access", "")!!
        val answer = try { ask(mapOf("grant_type" to "refresh_token", "refresh_token" to refresh)) } catch (e: Refused) {
            if (e.code != "invalid_grant" && e.code != "interaction_required") throw e // busy: the sign-in is still good
            if (prefs.getString("refresh", null) == refresh) signOut()
            throw SignedOut()
        }
        if (prefs.getString("refresh", null) != refresh) throw SignedOut() // signed out meanwhile
        keep(answer)
        return prefs.getString("access", "")!!
    }

    /** OneDrive did not take this token though its hour is not over. The next one asked for is new. */
    @Synchronized fun refused(token: String) { if (prefs.getString("access", null) == token) prefs.edit { remove("until") } }

    /** `id` stays, to know if the next sign-in is to the same account. */
    fun signOut() = prefs.edit { for (key in listOf("refresh", "access", "until", "email")) remove(key) }

    private class Refused(val code: String?, message: String) : IOException(message)

    private fun ask(form: Map<String, String>): JsonObject {
        val body = (form + mapOf("client_id" to CLIENT, "scope" to SCOPE)).entries.joinToString("&") { (k, v) -> "$k=${Uri.encode(v)}" }
        return request("POST", "$authority/token", body = Sent.text("application/x-www-form-urlencoded", body)).use { answer ->
            val said = runCatching { Json.parseToJsonElement(answer.text()).jsonObject }.getOrNull()
            if (answer.status !in 200..299 || said == null) throw Refused(said?.text("error"), said?.text("error_description")?.lineSequence()?.first() ?: "${answer.status}")
            said
        }
    }

    private fun keep(said: JsonObject) = prefs.edit {
        putString("access", said.text("access_token"))
        putLong("until", clock() + (said["expires_in"]?.jsonPrimitive?.longOrNull ?: 3600) * 1000)
        said.text("refresh_token")?.let { putString("refresh", it) }
        said.text("id_token")?.let { token ->
            val claims = Json.parseToJsonElement(Base64.decode(token.split('.')[1], Base64.URL_SAFE).decodeToString()).jsonObject
            putString("id", claims.text("sub")); putString("email", claims.text("preferred_username") ?: claims.text("email") ?: claims.text("name"))
        }
    }

    companion object {
        /** The app's registration at Microsoft, which is public by design. */
        private const val CLIENT = "21cf10f9-cacd-4c41-aad1-da6b54245403"
        /** Also in the manifest and in the registration. */
        const val RETURN = "msal$CLIENT://auth"
        private const val SCOPE = "openid profile Files.ReadWrite.AppFolder User.Read offline_access"
        private fun encode(bytes: ByteArray) = Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        private fun random() = encode(ByteArray(32).also { SecureRandom().nextBytes(it) })
    }
}

internal fun JsonObject.text(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull
