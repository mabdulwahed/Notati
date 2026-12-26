package io.github.mabdulwahed.notati.sync

import io.github.mabdulwahed.notati.data.string
import kotlinx.serialization.json.*
import java.io.IOException
import java.net.URLDecoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/** Words that each device keeps in its own way. Those given together are written together, and a null takes one away. */
interface Kept {
    operator fun get(key: String): String?
    fun put(vararg changes: Pair<String, String?>)
}

/** The sign-in is no longer valid, and only the user can renew it. */
class SignedOut : IOException("signed out")

/**
 * Signing in to a personal Microsoft account: the browser shows Microsoft's own page and comes back with a code (OAuth 2.0 with PKCE).
 * The app sees no password. What it gets reaches its own folder in OneDrive and nothing else there.
 */
class Account(private val kept: Kept, private val authority: String = "https://login.microsoftonline.com/consumers/oauth2/v2.0", private val clock: () -> Long = System::currentTimeMillis) {
    val id get() = kept["id"]
    val email get() = kept["email"].orEmpty()
    val signedIn get() = kept["refresh"] != null

    /** The page to open in the browser. */
    fun signInPage(): String {
        val (state, verifier) = random() to random()
        kept.put("state" to state, "verifier" to verifier)
        return "$authority/authorize?" + form(
            "client_id" to CLIENT, "response_type" to "code", "response_mode" to "query", "redirect_uri" to RETURN, "scope" to SCOPE, "state" to state,
            "code_challenge" to encode(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray())), "code_challenge_method" to "S256", "prompt" to "select_account",
        )
    }

    /** Ends a sign-in with the link the browser came back with. False if it was given up or is not from here. Not for the main thread. */
    fun finish(link: String): Boolean {
        val state = kept["state"] ?: return false
        val said = link.substringAfter('?', "").substringBefore('#').split('&').associate { it.substringBefore('=') to URLDecoder.decode(it.substringAfter('=', ""), "UTF-8") }
        if (!link.startsWith(RETURN) || said["state"] != state) return false
        val verifier = kept["verifier"].orEmpty()
        kept.put("state" to null, "verifier" to null)
        if (said["error"] == "access_denied") return false
        val code = said["code"] ?: throw IOException(said["error_description"] ?: said["error"] ?: "no code")
        keep(ask("grant_type" to "authorization_code", "code" to code, "redirect_uri" to RETURN, "code_verifier" to verifier))
        return true
    }

    /** What requests to OneDrive carry. Renewed shortly before its hour is over. Not for the main thread. */
    @Synchronized fun token(): String {
        val refresh = kept["refresh"] ?: throw SignedOut()
        if ((kept["until"]?.toLongOrNull() ?: 0) - 5 * 60_000 > clock()) return kept["access"].orEmpty()
        val answer = try { ask("grant_type" to "refresh_token", "refresh_token" to refresh) } catch (e: Refused) {
            if (e.code != "invalid_grant" && e.code != "interaction_required") throw e // busy: the sign-in is still good
            if (kept["refresh"] == refresh) signOut()
            throw SignedOut()
        }
        if (kept["refresh"] != refresh) throw SignedOut() // signed out meanwhile
        keep(answer)
        return kept["access"].orEmpty()
    }

    /** OneDrive did not take this token though its hour is not over. The next one asked for is new. */
    @Synchronized fun refused(token: String) { if (kept["access"] == token) kept.put("until" to null) }

    /** `id` stays, to know if the next sign-in is to the same account. */
    fun signOut() = kept.put("refresh" to null, "access" to null, "until" to null, "email" to null)

    private class Refused(val code: String?, message: String) : IOException(message)

    private fun ask(vararg with: Pair<String, String>): JsonObject {
        val body = form(*with, "client_id" to CLIENT, "scope" to SCOPE)
        return request("POST", "$authority/token", body = Sent.text("application/x-www-form-urlencoded", body)).use { answer ->
            val said = runCatching { Json.parseToJsonElement(answer.text()).jsonObject }.getOrNull()
            if (answer.status !in 200..299 || said == null) throw Refused(said?.string("error"), said?.string("error_description")?.lineSequence()?.first() ?: "${answer.status}")
            said
        }
    }

    private fun keep(said: JsonObject) = kept.put(*buildList {
        add("access" to said.string("access_token"))
        add("until" to "${clock() + (said["expires_in"]?.jsonPrimitive?.longOrNull ?: 3600) * 1000}")
        said.string("refresh_token")?.let { add("refresh" to it) }
        said.string("id_token")?.let { token ->
            val claims = Json.parseToJsonElement(Base64.getUrlDecoder().decode(token.split('.')[1]).decodeToString()).jsonObject
            add("id" to claims.string("sub")); add("email" to (claims.string("preferred_username") ?: claims.string("email") ?: claims.string("name")))
        }
    }.toTypedArray())

    companion object {
        /** The app's registration at Microsoft, which is public by design. */
        private const val CLIENT = "21cf10f9-cacd-4c41-aad1-da6b54245403"
        /** Also in the manifest and in the registration, and what Windows opens Notati for. */
        const val RETURN = "msal$CLIENT://auth"
        private const val SCOPE = "openid profile Files.ReadWrite.AppFolder User.Read offline_access"
        private fun encode(bytes: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        private fun form(vararg with: Pair<String, String>) = with.joinToString("&") { (k, v) -> "$k=${encoded(v)}" }
        private fun random() = encode(ByteArray(32).also { SecureRandom().nextBytes(it) })
    }
}
