package dev.parallax.desk

import com.google.api.client.googleapis.auth.oauth2.GoogleIdTokenVerifier
import com.google.api.client.http.javanet.NetHttpTransport
import com.google.api.client.json.gson.GsonFactory
import com.google.gson.JsonParser
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.TimeUnit

internal const val LOGIN = "/api/v1/auth/google"
internal const val CALLBACK = "$LOGIN/callback"
internal const val LOGOUT = "/api/v1/auth/logout"
internal const val STATE_SECONDS = 600
internal const val SESSION_SECONDS = 12 * 3600

internal class WebAccess(val bind: String = "127.0.0.1", val google: GoogleAuth? = null) {
    init {
        require(bind == "127.0.0.1" || bind == "0.0.0.0") { "Use 127.0.0.1 or 0.0.0.0 for PARALLAX_BIND." }
        require(bind == "127.0.0.1" || google != null) { "Set PARALLAX_ORIGIN and configure Google sign-in first." }
    }

    companion object {
        fun load(config: Path, env: Map<String, String> = System.getenv()): WebAccess {
            val bind = env["PARALLAX_BIND"] ?: "127.0.0.1"
            val origin = env["PARALLAX_ORIGIN"] ?: return WebAccess(bind)
            val dir = config.resolve("google")
            val owner = Files.readString(dir.resolve("owner-email")).trim()
            val client = runCatching {
                JsonParser.parseString(Files.readString(dir.resolve("client.json"))).asJsonObject.getAsJsonObject("web")
            }.getOrNull() ?: error("Supply Google web client credentials in google/client.json.")
            val id = client.text("client_id")
            val secret = client.text("client_secret")
            require(id.endsWith(".apps.googleusercontent.com") && secret.isNotBlank()) { "Invalid Google web client credentials." }
            require(client.getAsJsonArray("redirect_uris")?.any { it.asString == origin + CALLBACK } == true) {
                "Register the HTTPS callback in Google and download the updated client.json."
            }
            return WebAccess(bind, GoogleAuth(origin, owner, id, GoogleExchange(id, secret, origin + CALLBACK)))
        }
    }
}

internal class LoginAttempt(val verifier: String, val nonce: String, val expires: Long)
internal class Identity(val email: String, val verified: Boolean, val subject: String, val nonce: String)

internal fun interface ExchangeCode {
    fun exchange(code: String, verifier: String): Identity?
}

/** Google credentials and tokens stay on the server. Never follow an endpoint supplied in the client file. */
internal class GoogleExchange(
    clientId: String, private val secret: String, private val callback: String,
    private val endpoint: HttpUrl = "https://oauth2.googleapis.com/token".toHttpUrl()
) : ExchangeCode {
    private val id = clientId
    private val http = OkHttpClient.Builder().followRedirects(false).retryOnConnectionFailure(false)
        .callTimeout(15, TimeUnit.SECONDS).build()
    private val tokens = GoogleIdTokenVerifier.Builder(NetHttpTransport(), GsonFactory.getDefaultInstance())
        .setAudience(listOf(id)).setAcceptableTimeSkewSeconds(30).build()

    override fun exchange(code: String, verifier: String): Identity? {
        val form = FormBody.Builder().add("grant_type", "authorization_code").add("code", code)
            .add("client_id", id).add("client_secret", secret).add("redirect_uri", callback)
            .add("code_verifier", verifier).build()
        val jwt = http.newCall(Request.Builder().url(endpoint).post(form).build()).execute().use { response ->
            if (!response.isSuccessful) return null
            JsonParser.parseString(response.body!!.string()).asJsonObject.text("id_token")
        }
        if (jwt.isBlank()) return null
        // Google verifies the signature, issuer, audience and timestamps before any claims are used.
        val claims = tokens.verify(jwt)?.payload ?: return null
        if (claims.authorizedParty != null && claims.authorizedParty != id) return null
        return Identity(claims.email.orEmpty(), claims.emailVerified == true, claims.subject.orEmpty(),
            claims["nonce"] as? String ?: return null)
    }
}

/** One server and one owner. Restarting clears all pending exchanges and browser sessions. */
internal class GoogleAuth(
    val origin: String, private val owner: String, private val clientId: String,
    private val provider: ExchangeCode, private val now: () -> Long = System::currentTimeMillis
) {
    init {
        val url = origin.toHttpUrl()
        require(url.isHttps && url.toString() == "$origin/" && url.encodedPath == "/" &&
            url.username.isEmpty() && url.password.isEmpty() && url.query == null && url.fragment == null) {
            "PARALLAX_ORIGIN must be an HTTPS origin without a trailing slash."
        }
        require(Regex("""[a-zA-Z0-9.]+@gmail\.com""").matches(owner)) { "Configure one personal Gmail address." }
    }

    private val random = SecureRandom()
    private val encoder = Base64.getUrlEncoder().withoutPadding()
    private fun token() = encoder.encodeToString(ByteArray(32).also(random::nextBytes))
    private fun hash(value: String) = encoder.encodeToString(MessageDigest.getInstance("SHA-256").digest(value.toByteArray()))
    private val pending = linkedMapOf<String, LoginAttempt>()
    private val sessions = linkedMapOf<String, Long>()

    @Synchronized fun start(): HttpUrl {
        pending.values.removeIf { it.expires <= now() }
        if (pending.size >= 256) pending.remove(pending.keys.first())
        val state = token()
        val attempt = LoginAttempt(token(), token(), now() + STATE_SECONDS * 1000L)
        pending[state] = attempt
        return "https://accounts.google.com/o/oauth2/v2/auth".toHttpUrl().newBuilder()
            .addQueryParameter("client_id", clientId).addQueryParameter("redirect_uri", origin + CALLBACK)
            .addQueryParameter("response_type", "code").addQueryParameter("scope", "openid email")
            .addQueryParameter("prompt", "select_account").addQueryParameter("state", state)
            .addQueryParameter("nonce", attempt.nonce).addQueryParameter("code_challenge_method", "S256")
            .addQueryParameter("code_challenge", hash(attempt.verifier)).build()
    }

    fun finish(cookie: String?, state: String?, code: String?): String? {
        if (state == null || state != cookie) return null
        val attempt = synchronized(this) { pending.remove(state) } ?: return null
        if (attempt.expires <= now() || code.isNullOrBlank()) return null
        // An OAuth exception may include secrets or a provider response. Keep it out of replies and logs.
        val identity = try { provider.exchange(code, attempt.verifier) } catch (_: Exception) { null } ?: return null
        if (!identity.verified || identity.subject.isBlank() || identity.nonce != attempt.nonce ||
            !identity.email.equals(owner, ignoreCase = true)) return null
        val session = token()
        synchronized(this) {
            sessions.values.removeIf { it <= now() }
            if (sessions.size >= 32) sessions.remove(sessions.keys.first())
            sessions[hash(session)] = now() + SESSION_SECONDS * 1000L
        }
        return session
    }

    @Synchronized fun valid(session: String?): Boolean = session != null && (sessions[hash(session)] ?: 0) > now()
    @Synchronized fun logout(session: String) { sessions.remove(hash(session)) }
}
