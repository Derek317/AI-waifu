package dev.aichan.companion.chat

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.math.BigInteger
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.RSAPublicKeySpec
import java.util.Base64
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.coroutines.ContinuationInterceptor

/** One entry of the models that a ChatGPT account may use. */
data class ChatGptModel(val id: String, val name: String)

/** What the Chat model screen shows. Holds no secrets. */
data class ChatGptState(
    /** False until the stored sign-in was read. */
    val ready: Boolean = false,
    val signedIn: Boolean = false,
    /** Whether the user also allowed the use of the plan. Without that, no chat. */
    val planAllowed: Boolean = false,
    /** Of the account in use, or of the last one after signing out. */
    val email: String? = null,
    /** Whether this app was already signed in with an account, which the next sign-in then uses again. */
    val known: Boolean = false,
    val busy: Boolean = false,
    val message: String? = null,
)

/**
 * The user's own ChatGPT account, for chatting on their paid plan: "Sign in with ChatGPT", open-source flow.
 * One account at a time.
 *
 * Read on 29 December 2026: https://developers.openai.com/siwc/token-sharing-open-source/sign-in ,
 * .../profiles-and-sessions , .../errors-and-recovery , and the addresses in
 * https://auth.openai.com/.well-known/openid-configuration
 *
 * [read] and [write] keep one secret; both are slow, and [write] fails with an IOException.
 */
class ChatGptAccount(
    private val scope: CoroutineScope,
    private val read: () -> String?,
    private val write: (String) -> Unit,
    private val authUrl: String = "https://auth.openai.com",
    private val apiUrl: String = API_URL,
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** Not a data class: its text would show the tokens. */
    @Serializable
    private class Login(
        val hostId: String,
        val clientId: String? = null,
        val subject: String? = null,
        val email: String? = null,
        val accessToken: String? = null,
        val refreshToken: String? = null,
        val expiresAt: Long = 0,
        val planAllowed: Boolean = false,
        /** Tells OpenAI which account to renew. Proves nothing by itself. */
        val idToken: String? = null,
    ) {
        fun signedOut() = Login(hostId, clientId, subject, email)
    }

    private val mutable = MutableStateFlow(ChatGptState())
    val state: StateFlow<ChatGptState> = mutable.asStateFlow()

    private val lock = Mutex() // around every use of [login]; also keeps two refreshes from using one token
    private var login: Login? = null
    private var signingIn: Job? = null

    private fun login(): Login = login ?: run {
        val stored = read()?.let {
            try {
                json.decodeFromString<Login>(it)
            } catch (_: SerializationException) {
                null
            }
        }
        (stored ?: Login("urn:uuid:${UUID.randomUUID()}")).also(::use)
    }

    private fun use(next: Login) {
        login = next
        mutable.update {
            it.copy(
                ready = true, signedIn = next.refreshToken != null, planAllowed = next.planAllowed,
                email = next.email, known = next.clientId != null,
            )
        }
    }

    private fun save(next: Login) {
        use(next) // first: if storing fails, the new token still works until the app is closed
        write(json.encodeToString(Login.serializer(), next))
    }

    suspend fun load(): ChatGptState = withContext(Dispatchers.IO) {
        lock.withLock { login() }
        state.value
    }

    /**
     * Starts a sign-in, which outlives the screen: the browser covers it meanwhile. [open] shows an address in the browser.
     * [another] forgets the account used before and lets the user choose anew.
     */
    fun signIn(another: Boolean, open: (String) -> Unit) {
        if (signingIn?.isCompleted == false) return
        mutable.update { it.copy(busy = true, message = null) }
        signingIn = scope.launch {
            val problem = try {
                withContext(Dispatchers.IO) { runSignIn(another, open) }
                null
            } catch (_: TimeoutCancellationException) {
                "The sign-in took too long. Try again."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Explained) {
                e.message
            } catch (_: IOException) {
                unreachable("ChatGPT")
            }
            mutable.update { it.copy(message = problem) }
        }.also { job -> job.invokeOnCompletion { mutable.update { it.copy(busy = false) } } }
    }

    fun cancelSignIn() {
        signingIn?.cancel()
    }

    private suspend fun runSignIn(another: Boolean, open: (String) -> Unit) {
        val before = lock.withLock { login().also(::save) } // the host ID must be kept before its first use
        val clientId = before.clientId.takeUnless { another }
        val state = random()
        val nonce = random()
        val verifier = random()
        ServerSocket(0, 8, InetAddress.getByName(LOOPBACK)).use { server ->
            val redirect = "http://$LOOPBACK:${server.localPort}$CALLBACK_PATH"
            val address = "$authUrl/api/accounts/authorize".toHttpUrl().newBuilder()
                .addQueryParameter("client_id", clientId ?: NEW_CLIENT)
                .addQueryParameter("ext_agent_host_id", before.hostId)
                .addQueryParameter("response_type", "code")
                .addQueryParameter("redirect_uri", redirect)
                .addQueryParameter("scope", SCOPES)
                .addQueryParameter("resource", RESOURCE)
                .addQueryParameter("state", state)
                .addQueryParameter("nonce", nonce)
                .addQueryParameter("code_challenge_method", "S256")
                .addQueryParameter("code_challenge", encode(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray())))
            if (clientId == null) {
                address.addQueryParameter("agent_name_hint", APP_NAME)
            } else {
                before.idToken?.let { address.addQueryParameter("id_token_hint", it) }
                before.email?.let { address.addQueryParameter("login_hint", it) }
                // Signed in, but the plan was not allowed: without this the question would not come again.
                if (before.refreshToken != null && !before.planAllowed) address.addQueryParameter("prompt", "consent")
            }
            withContext(scope.coroutineContext[ContinuationInterceptor]!!) { open(address.build().toString()) }
            val answer = withTimeout(SIGN_IN_MS) { awaitAnswer(server, state) }

            when (answer.queryParameter("error")) {
                null -> Unit
                "access_denied" -> throw Explained("ChatGPT was not connected, because the request was declined.")
                else -> throw Explained("ChatGPT did not complete the sign-in. Try again.")
            }
            val code = answer.queryParameter("code") ?: throw Explained("ChatGPT did not complete the sign-in. Try again.")
            val issued = answer.queryParameter("client_id")
            val client = clientId ?: issued?.takeIf { it.isNotBlank() && it != NEW_CLIENT }
            if (client == null || issued != null && issued != client) throw Explained("ChatGPT did not complete the sign-in. Try again.")
            // From here on the code is used up, so leaving half-way would lose the account.
            withContext(NonCancellable) {
                lock.withLock {
                    // Kept even if the next step fails, so that a new try does not register the app again.
                    val registered = if (clientId != null) before else Login(before.hostId, client).also(::save)
                    val tokens = try {
                        tokens(
                            "grant_type" to "authorization_code", "client_id" to client, "code" to code,
                            "code_verifier" to verifier, "redirect_uri" to redirect, "resource" to RESOURCE,
                        )
                    } catch (_: Refused) {
                        throw Explained("ChatGPT did not complete the sign-in. Try again.")
                    }
                    val identity = verify(tokens.text("id_token"), client, nonce)
                    val subject = identity.text("sub")
                    if (registered.subject != null && registered.subject != subject) {
                        throw Explained("That is a different ChatGPT account. Choose \"Use another account\" to change it.")
                    }
                    // Without the old ID token, so that the new one is kept.
                    save(Login(registered.hostId, registered.clientId).with(tokens, subject, identity.text("email")))
                }
            }
        }
    }

    private fun Login.with(tokens: JsonObject, subject: String?, email: String?): Login {
        val access = tokens.text("access_token")
        // Checked here because OkHttp's own message quotes the header.
        if (access.isNullOrEmpty() || access.any { it.code !in 33..126 }) throw Explained(UNEXPECTED)
        return Login(
            hostId, clientId, subject, email, access,
            refreshToken = tokens.text("refresh_token") ?: refreshToken,
            expiresAt = now() + ((tokens["expires_in"] as? JsonPrimitive)?.longOrNull ?: 3600) * 1000,
            planAllowed = tokens.text("scope")?.let { PLAN_SCOPE in it.split(' ') } ?: planAllowed,
            idToken = idToken ?: tokens.text("id_token"),
        )
    }

    /** Waits until the browser comes back with [state]. Anything else that knocks is turned away. */
    private suspend fun awaitAnswer(server: ServerSocket, state: String): HttpUrl {
        server.soTimeout = 300 // accept() cannot be cancelled, so it looks up now and then
        while (true) {
            currentCoroutineContext().ensureActive()
            val answer = try {
                server.accept().use { answer(it, server.localPort, state) }
            } catch (_: SocketTimeoutException) {
                null
            } catch (_: IOException) { // one broken connection
                null
            }
            if (answer != null) return answer
        }
    }

    private fun answer(socket: Socket, port: Int, state: String): HttpUrl? {
        socket.soTimeout = 2000 // browsers open spare connections and say nothing
        val head = StringBuilder()
        val input = socket.getInputStream().bufferedReader(Charsets.ISO_8859_1)
        while (!head.endsWith("\r\n\r\n")) {
            val next = input.read()
            if (next < 0 || head.length > 16_000) return null
            head.append(next.toChar())
        }
        val lines = head.lines()
        val (method, path) = lines.first().split(' ').takeIf { it.size == 3 } ?: return null
        val host = "$LOOPBACK:$port"
        val url = "http://$host$path".toHttpUrlOrNull()?.takeIf {
            method == "GET" && path.startsWith("/") && it.encodedPath == CALLBACK_PATH && it.queryParameter("state") == state &&
                lines.any { line -> line.equals("Host: $host", ignoreCase = true) }
        }
        val body = (if (url != null) RETURN_PAGE else "").toByteArray()
        socket.getOutputStream().run {
            write(
                ("HTTP/1.1 ${if (url != null) "200 OK" else "404 Not Found"}\r\nContent-Type: text/html; charset=utf-8\r\n" +
                    "Content-Length: ${body.size}\r\nCache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nConnection: close\r\n\r\n").toByteArray() + body,
            )
            flush()
        }
        return url
    }

    private fun tokens(vararg fields: Pair<String, String>): JsonObject {
        val (code, body) = post("$authUrl/api/accounts/oauth/token", *fields)
        if (code == 200) return body ?: throw Explained(UNEXPECTED)
        throw Refused(code, errorCode(body))
    }

    /** The answer of the token address when it is not tokens. [error] is a short code, never shown as it is. */
    private class Refused(code: Int, val error: String?) : IOException("error $code")

    private fun post(url: String, vararg fields: Pair<String, String>): Pair<Int, JsonObject?> {
        val form = FormBody.Builder().apply { fields.forEach { (name, value) -> add(name, value) } }.build()
        return client.newCall(Request.Builder().url(url).header("Accept", "application/json").post(form).build()).execute()
            .use { it.code to parse(it.body.string()) }
    }

    private fun get(url: String, token: String? = null): Pair<Int, JsonObject?> {
        val request = Request.Builder().url(url).header("Accept", "application/json")
        token?.let { request.header("Authorization", "Bearer $it") }
        return client.newCall(request.build()).execute().use { it.code to parse(it.body.string()) }
    }

    /** Checks signature, issuer, audience, time and nonce of an ID token, and returns what it says. */
    private fun verify(token: String?, clientId: String, nonce: String): JsonObject {
        val parts = token.orEmpty().split('.')
        val claims = try {
            if (parts.size != 3) return refuseIdentity()
            val head = parse(String(decode(parts[0]))) ?: return refuseIdentity()
            val keys = get("$authUrl/.well-known/jwks.json").second?.get("keys") as? JsonArray
            val key = keys?.filterIsInstance<JsonObject>()?.find { it.text("kid") == head.text("kid") && it.text("kty") == "RSA" }
            if (head.text("alg") != "RS256" || key == null) return refuseIdentity()
            val spec = RSAPublicKeySpec(BigInteger(1, decode(key.text("n")!!)), BigInteger(1, decode(key.text("e")!!)))
            val good = Signature.getInstance("SHA256withRSA").run {
                initVerify(KeyFactory.getInstance("RSA").generatePublic(spec))
                update("${parts[0]}.${parts[1]}".toByteArray())
                verify(decode(parts[2]))
            }
            if (!good) return refuseIdentity()
            parse(String(decode(parts[1]))) ?: return refuseIdentity()
        } catch (_: GeneralSecurityException) {
            return refuseIdentity()
        } catch (_: IllegalArgumentException) { // not Base64
            return refuseIdentity()
        } catch (_: NullPointerException) { // a key without its numbers
            return refuseIdentity()
        }
        val audience = claims["aud"].let { all -> if (all is JsonArray) all.toList() else listOf(all) }.map { (it as? JsonPrimitive)?.contentOrNull }
        val expires = (claims["exp"] as? JsonPrimitive)?.longOrNull ?: 0
        val ok = claims.text("iss") == authUrl && clientId in audience && claims.text("nonce") == nonce &&
            !claims.text("sub").isNullOrBlank() && expires * 1000 > now() - CLOCK_SKEW_MS
        return if (ok) claims else refuseIdentity()
    }

    private fun refuseIdentity(): Nothing =
        throw Explained("The sign-in could not be verified. Check that the phone's date and time are right, then try again.")

    /** A token for one request, renewed when it is about to run out. Fails with an IOException; an [Explained] one is for the user. */
    suspend fun token(): String = withContext(Dispatchers.IO) {
        // Not cancellable: a renewed token that is not stored would sign the user out.
        withContext(NonCancellable) {
            lock.withLock {
                val current = login()
                val refresh = current.refreshToken ?: throw Explained(SIGN_IN_FIRST)
                if (!current.planAllowed) throw Explained("Allow the use of your ChatGPT plan on the Chat model screen first.")
                if (current.expiresAt - now() > RENEW_MS) return@withLock current.accessToken!!
                val tokens = try {
                    tokens("grant_type" to "refresh_token", "client_id" to current.clientId!!, "refresh_token" to refresh, "resource" to RESOURCE)
                } catch (e: Refused) {
                    if (e.error !in SESSION_OVER) throw Explained("ChatGPT could not renew the sign-in just now. Try again in a moment.")
                    save(current.run { Login(hostId, clientId, subject, email, idToken = idToken) })
                    throw Explained("The ChatGPT sign-in has ended. Sign in again on the Chat model screen.")
                } catch (e: IOException) {
                    if (e is Explained || now() >= current.expiresAt) throw e
                    return@withLock current.accessToken!! // still good for a few minutes
                }
                val next = current.with(tokens, current.subject, current.email)
                try {
                    save(next)
                } catch (_: IOException) {
                    // It works until the app is closed; then the user has to sign in again.
                }
                if (!next.planAllowed) throw Explained("Allow the use of your ChatGPT plan on the Chat model screen first.")
                next.accessToken!!
            }
        }
    }

    /** The service refused the token: the next request renews it first, which also shows whether the sign-in is over. */
    suspend fun expire() = lock.withLock {
        login?.let { use(Login(it.hostId, it.clientId, it.subject, it.email, it.accessToken, it.refreshToken, 0, it.planAllowed, it.idToken)) } ?: Unit
    }

    /** The models this account may use, in the service's order. Fails like [token]. */
    suspend fun models(): List<ChatGptModel> = withContext(Dispatchers.IO) {
        val (code, body) = get("$apiUrl/models", token())
        if (code == 401) expire()
        if (code != 200) throw Explained(ChatGptProvider.explain(code, errorCode(body)))
        (body?.get("models") as? JsonArray ?: throw Explained(UNEXPECTED)).filterIsInstance<JsonObject>()
            .filter { it.text("visibility") == "list" }
            .mapNotNull { model -> model.text("slug")?.let { ChatGptModel(it, model.text("display_name") ?: it) } }
    }

    /** Ends the session at OpenAI and on this phone. */
    fun signOut() {
        if (state.value.busy) return
        mutable.update { it.copy(busy = true, message = null) }
        scope.launch {
            val problem = withContext(Dispatchers.IO + NonCancellable) {
                lock.withLock {
                    val current = login()
                    val ended = current.refreshToken == null || (1..2).any {
                        try {
                            post(
                                "$authUrl/api/accounts/oauth/revoke",
                                "token" to current.refreshToken, "token_type_hint" to "refresh_token", "client_id" to current.clientId!!,
                            ).first == 200
                        } catch (_: IOException) {
                            false
                        }
                    }
                    try {
                        save(current.signedOut())
                        if (ended) null else "You are signed out on this phone, but OpenAI could not be told. To be sure, disconnect AI 娘 in ChatGPT under Settings, Security and login."
                    } catch (e: IOException) {
                        e.message
                    }
                }
            }
            mutable.update { it.copy(busy = false, message = problem) }
        }
    }

    companion object {
        const val API_URL = "https://api.openai.com/v1"
        const val USAGE_URL = "https://chatgpt.com/settings/usage"

        /** Opens the app from the page the browser ends on: see MainActivity in the manifest. */
        private const val RETURN_LINK = "aichan://signed-in"
        private const val APP_NAME = "AI 娘"
        private const val RETURN_PAGE = "<!doctype html><meta name=viewport content=\"width=device-width\"><title>$APP_NAME</title>" +
            "<body style=\"font:18px sans-serif;text-align:center;padding:3em 1em\"><p>You can go back to $APP_NAME now." +
            "<p><a href=\"$RETURN_LINK\" style=\"display:inline-block;padding:1em 2em;border-radius:2em;background:#111;color:#fff;text-decoration:none\">Back to $APP_NAME</a>"

        private const val NEW_CLIENT = "dynamic_agent_client"
        private const val PLAN_SCOPE = "chatgpt.tokens.use.direct"
        private const val SCOPES = "openid profile email offline_access resource.invoke $PLAN_SCOPE"
        private const val RESOURCE = "https://api.openai.com/v1"
        private const val LOOPBACK = "127.0.0.1" // OpenAI accepts this, but not "localhost"
        private const val CALLBACK_PATH = "/auth/callback"
        private const val SIGN_IN_MS = 10 * 60_000L
        private const val RENEW_MS = 5 * 60_000L
        private const val CLOCK_SKEW_MS = 60_000L
        private const val SIGN_IN_FIRST = "Sign in with ChatGPT on the Chat model screen first."
        private const val UNEXPECTED = "ChatGPT sent an answer this app does not understand. Try again."
        private val SESSION_OVER = setOf(
            "invalid_grant", "invalid_refresh_token", "token_expired", "refresh_token_expired", "refresh_token_invalidated", "refresh_token_reused",
        )

        private val json = Json { ignoreUnknownKeys = true }

        // No redirects: they could carry a token elsewhere.
        private val client by lazy {
            OkHttpClient.Builder().readTimeout(30, TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false).build()
        }

        private fun random() = encode(ByteArray(48).also(SecureRandom()::nextBytes))
        private fun encode(bytes: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        private fun decode(text: String) = Base64.getUrlDecoder().decode(text)

        internal fun parse(text: String): JsonObject? = try {
            Json.parseToJsonElement(text) as? JsonObject
        } catch (_: SerializationException) {
            null
        }

        internal fun JsonObject.text(name: String): String? = (get(name) as? JsonPrimitive)?.contentOrNull

        /** `{"error": "code"}` or `{"error": {"code": "code"}}`. */
        internal fun errorCode(body: JsonObject?): String? = when (val error = body?.get("error")) {
            is JsonObject -> error.text("code")
            is JsonPrimitive -> error.contentOrNull
            else -> null
        }
    }
}
