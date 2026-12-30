package dev.aichan.companion.chat

import dev.aichan.companion.core.chat.ChatEvent
import dev.aichan.companion.core.chat.ChatMessage
import dev.aichan.companion.core.chat.Role
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLDecoder
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.security.interfaces.RSAPublicKey
import java.util.Base64
import java.util.concurrent.ConcurrentLinkedQueue

/** [ChatGptAccount] and [ChatGptProvider] against a stand-in for OpenAI. */
class ChatGptTest {
    private val server = MockWebServer()
    private val scope = CoroutineScope(Dispatchers.Default)
    private val keys = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
    private var stored: String? = null
    private var time = 1_800_000_000_000L
    private val account = account()

    private val forms = ConcurrentLinkedQueue<Map<String, String>>()
    private var claims = emptyMap<String, String>() // JSON values that replace the right ones
    private var scopes = "openid email chatgpt.tokens.use.direct"
    private var refreshReply: MockResponse? = null
    private var chatReply = MockResponse.Builder().body("").build()
    private var signer = keys.private
    private var nonce = ""
    private var issued = 0

    private val base get() = server.url("/").toString().trimEnd('/')
    private fun account() = ChatGptAccount(scope, { stored }, { stored = it }, base(), "${base()}/v1") { time }
    private fun base(): String {
        if (!server.started) server.start()
        return base
    }

    @Before
    fun answerLikeOpenAi() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.url.encodedPath) {
                "/.well-known/jwks.json" -> (keys.public as RSAPublicKey).let {
                    json("""{"keys":[{"kty":"RSA","kid":"k1","n":"${b64(it.modulus.toByteArray())}","e":"${b64(it.publicExponent.toByteArray())}"}]}""")
                }
                "/api/accounts/oauth/token" -> {
                    val form = form(request)
                    if (form["grant_type"] == "refresh_token" && refreshReply != null) refreshReply!! else {
                        issued++
                        json("""{"access_token":"access-$issued","refresh_token":"refresh-$issued","expires_in":3600,"scope":"$scopes","id_token":"${idToken(form["client_id"]!!)}"}""")
                    }
                }
                "/api/accounts/oauth/revoke" -> MockResponse.Builder().also { form(request) }.build()
                "/v1/models" -> json("""{"models":[{"slug":"gpt-6.3-astra","display_name":"Astra","visibility":"list"},{"slug":"x","display_name":"X","visibility":"hide"},{"slug":"gpt-6-luna","display_name":"Luna","visibility":"list"}]}""")
                "/v1/responses" -> chatReply
                else -> MockResponse.Builder().code(404).build()
            }
        }
    }

    @After
    fun stop() {
        scope.cancel()
        server.close()
    }

    private fun json(body: String, code: Int = 200) = MockResponse.Builder().code(code).body(body).build()
    private fun b64(bytes: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    private fun form(request: RecordedRequest) = request.body!!.utf8().split('&')
        .associate { it.substringBefore('=') to URLDecoder.decode(it.substringAfter('='), "UTF-8") }.also(forms::add)

    private fun idToken(client: String): String {
        val body = mapOf(
            "iss" to "\"$base\"", "aud" to "[\"$client\"]", "nonce" to "\"$nonce\"", "sub" to "\"user-1\"",
            "exp" to "${time / 1000 + 3600}", "email" to "\"me@example.com\"",
        ) + claims
        val signed = b64("""{"alg":"RS256","kid":"k1"}""".toByteArray()) + "." + b64(body.entries.joinToString(",", "{", "}") { "\"${it.key}\":${it.value}" }.toByteArray())
        return signed + "." + b64(Signature.getInstance("SHA256withRSA").run {
            initSign(signer)
            update(signed.toByteArray())
            sign()
        })
    }

    private fun visit(url: String): Pair<Int, String> = (URI(url).toURL().openConnection() as HttpURLConnection).run {
        responseCode to if (responseCode == 200) inputStream.reader().readText() else ""
    }

    private lateinit var opened: HttpUrl

    /** The user signs in: the browser comes back with [answer] added to the address the app asked for. */
    private fun signIn(another: Boolean = false, on: ChatGptAccount = account, answer: String = "&code=c&client_id=oaiapp_1", before: (String) -> Unit = {}): ChatGptState = runBlocking {
        on.load()
        on.signIn(another) { url ->
            opened = url.toHttpUrl()
            nonce = opened.queryParameter("nonce")!!
            val back = opened.queryParameter("redirect_uri")!!
            scope.async(Dispatchers.IO) {
                before(back)
                visit("$back?state=${opened.queryParameter("state")}$answer")
            }
        }
        withTimeout(10_000) { on.state.first { !it.busy } }
    }

    @Test
    fun `a first sign-in registers the app and allows the plan`() {
        val state = signIn()
        assertNull(state.message)
        assertTrue(state.signedIn && state.planAllowed && state.known)
        assertEquals("me@example.com", state.email)

        assertEquals("/api/accounts/authorize", opened.encodedPath)
        assertEquals("dynamic_agent_client", opened.queryParameter("client_id"))
        assertEquals("AI 娘", opened.queryParameter("agent_name_hint"))
        assertTrue(opened.queryParameter("ext_agent_host_id")!!.startsWith("urn:uuid:"))
        assertTrue(Regex("http://127\\.0\\.0\\.1:\\d+/auth/callback").matches(opened.queryParameter("redirect_uri")!!))
        val form = forms.single()
        assertEquals("oaiapp_1", form["client_id"])
        assertEquals(opened.queryParameter("redirect_uri"), form["redirect_uri"])
        val hash = MessageDigest.getInstance("SHA-256").digest(form["code_verifier"]!!.toByteArray())
        assertEquals(opened.queryParameter("code_challenge"), b64(hash))

        val again = account() // as after a restart
        assertTrue(runBlocking { again.load() }.signedIn)
        assertEquals("access-1", runBlocking { again.token() })
    }

    @Test
    fun `strangers who knock at the door are turned away`() {
        val state = signIn(before = { back ->
            assertEquals(404, visit("$back?state=wrong&code=evil&client_id=evil").first)
            assertEquals(404, visit(back.replace("/auth/callback", "/favicon.ico")).first)
        })
        assertTrue(state.signedIn)
        assertEquals("c", forms.single()["code"])
    }

    @Test
    fun `an identity that does not check out is refused`() {
        val wrong = listOf(
            "iss" to "\"https://evil.example\"", "aud" to "[\"other\"]", "nonce" to "\"old\"", "exp" to "${time / 1000 - 3600}", "sub" to "\"\"",
        )
        for (claim in wrong) {
            claims = mapOf(claim)
            val state = signIn(another = true)
            assertFalse(claim.first, state.signedIn)
            assertTrue(state.message!!, "could not be verified" in state.message)
        }
        claims = emptyMap()
        signer = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair().private
        assertFalse(signIn(another = true).signedIn)
        assertTrue(runCatching { runBlocking { account.token() } }.exceptionOrNull() is Explained)
    }

    @Test
    fun `declining is said plainly, and a sign-in without the plan cannot chat`() {
        val declined = signIn(answer = "&error=access_denied")
        assertFalse(declined.signedIn)
        assertTrue("declined" in declined.message!!)
        assertTrue(forms.isEmpty())

        scopes = "openid email"
        val half = signIn()
        assertTrue(half.signedIn)
        assertFalse(half.planAllowed)
        assertTrue(runCatching { runBlocking { account.token() } }.exceptionOrNull() is Explained)

        scopes = "openid chatgpt.tokens.use.direct"
        assertTrue(signIn(answer = "&code=c").planAllowed)
        assertEquals("consent", opened.queryParameter("prompt"))
        assertEquals(3, opened.queryParameter("id_token_hint")!!.split('.').size)
        assertEquals("oaiapp_1", opened.queryParameter("client_id"))
    }

    @Test
    fun `the token is renewed once, however many ask, and the new one is kept`() {
        signIn()
        time += 3_500_000
        val tokens = runBlocking { List(5) { async(Dispatchers.IO) { account.token() } }.awaitAll() }
        assertEquals(setOf("access-2"), tokens.toSet())
        assertEquals("refresh-1", forms.last()["refresh_token"])
        assertEquals(2, forms.size)
        time += 3_500_000
        assertEquals("access-3", runBlocking { account().token() })
        assertEquals("refresh-2", forms.last()["refresh_token"])
    }

    @Test
    fun `only a refusal that is final ends the sign-in`() {
        signIn()
        time += 4_000_000
        refreshReply = json("{}", 503)
        assertTrue(runCatching { runBlocking { account.token() } }.exceptionOrNull() is Explained)
        assertTrue(account.state.value.signedIn)
        refreshReply = json("""{"error":"invalid_grant"}""", 400)
        assertTrue("ended" in runCatching { runBlocking { account.token() } }.exceptionOrNull()!!.message!!)
        assertFalse(account.state.value.signedIn)
        assertFalse("refresh-1" in stored!!)
        assertTrue(signIn(answer = "&code=c").signedIn)
        assertEquals("oaiapp_1", opened.queryParameter("client_id"))
        assertTrue("id_token_hint" in opened.queryParameterNames)
    }

    @Test
    fun `signing out tells OpenAI and drops the tokens, but the app stays registered`() {
        signIn()
        val host = opened.queryParameter("ext_agent_host_id")
        account.signOut()
        runBlocking { withTimeout(5_000) { account.state.first { !it.busy } } }
        assertEquals("refresh-1", forms.last()["token"])
        assertFalse("access-1" in stored!! || "refresh-1" in stored!! || "eyJ" in stored!!) // nor an ID token

        claims = mapOf("sub" to "\"user-2\"")
        assertTrue("different" in signIn(answer = "&code=c").message!!)
        assertEquals("oaiapp_1", opened.queryParameter("client_id"))
        assertEquals("me@example.com", opened.queryParameter("login_hint"))
        assertTrue(signIn(another = true, answer = "&code=c&client_id=oaiapp_2").signedIn)
        assertEquals("dynamic_agent_client", opened.queryParameter("client_id"))
        assertEquals(host, opened.queryParameter("ext_agent_host_id"))
    }

    @Test
    fun `a sign-in can be cancelled`() = runBlocking {
        account.signIn(false) {}
        account.cancelSignIn()
        assertNull(withTimeout(5_000) { account.state.first { !it.busy } }.message)
    }

    private val history = listOf(ChatMessage(Role.USER, "hi"), ChatMessage(Role.ASSISTANT, "[happy]Hello!"), ChatMessage(Role.USER, "你好"))

    private fun event(type: String, rest: String = "") = "event: $type\ndata: {\"type\":\"$type\"$rest}\n\n"
    private fun delta(text: String) = event("response.output_text.delta", ",\"delta\":\"$text\"")

    private fun reply(body: String, code: Int = 200, model: String = ChatGptProvider.DEFAULT_MODEL): List<ChatEvent> {
        chatReply = MockResponse.Builder().code(code).chunkedBody(body, 3).build()
        return runBlocking { ChatGptProvider(account, model, "$base/v1").stream("Be kind.", history).toList() }
    }

    private fun lastRequest(): RecordedRequest = generateSequence { server.takeRequest(0, java.util.concurrent.TimeUnit.SECONDS) }.last()

    @Test
    fun `streams the words, and sends only what this service takes`() {
        signIn()
        val events = reply(event("response.created") + delta("[happy]你好") + delta("呀！") + event("response.completed"))
        assertEquals(listOf(ChatEvent.Delta("[happy]你好"), ChatEvent.Delta("呀！"), ChatEvent.Done), events)

        val request = lastRequest()
        assertEquals("Bearer access-1", request.headers["Authorization"])
        val body = Json.parseToJsonElement(request.body!!.utf8()).jsonObject
        assertEquals(setOf("model", "stream", "store", "instructions", "reasoning", "input"), body.keys)
        assertEquals("gpt-6-luna", body["model"]!!.jsonPrimitive.content)
        assertEquals("false", body["store"]!!.jsonPrimitive.content)
        assertEquals("Be kind.", body["instructions"]!!.jsonPrimitive.content)
        assertEquals("none", body["reasoning"]!!.jsonObject["effort"]!!.jsonPrimitive.content)
        assertEquals(listOf("user", "assistant", "user"), body["input"]!!.jsonArray.map { it.jsonObject["role"]!!.jsonPrimitive.content })

        reply(event("response.completed"), model = "gpt-6.3-astra")
        assertTrue("\"effort\":\"low\"" in lastRequest().body!!.utf8())
    }

    @Test
    fun `endings that are no endings, and refusals, are errors in plain words`() {
        signIn()
        val used = "\"code\":\"subscription_sharing_usage_limit_exceeded\",\"message\":\"secret\""
        val expected = listOf(
            (delta("Hi") to 200) to "cut off",
            (event("response.refusal.delta", ",\"delta\":\"secret\"") + event("response.completed") to 200) to "declined",
            (event("response.incomplete") to 200) to "cut off",
            (event("response.failed", ",\"response\":{\"error\":{$used}}") to 200) to "Manage usage",
            (event("error", ",$used") to 200) to "Manage usage",
            ("{\"error\":{$used}}" to 429) to "Manage usage",
            ("{\"detail\":\"secret\"}" to 403) to "403",
            ("{\"error\":{\"code\":\"subscription_sharing_user_not_eligible\"}}" to 403) to "cannot use its plan",
            ("{\"error\":{\"code\":\"subscription_sharing_unsupported_capability\"}}" to 400) to "another model",
            ("<html>" to 503) to "busy",
        )
        for ((reply, word) in expected) {
            val error = reply(reply.first, reply.second).last() as ChatEvent.Error
            assertTrue(error.message, word in error.message)
            assertFalse("secret" in error.message)
        }
    }

    @Test
    fun `a refused token is renewed for the next message`() {
        signIn()
        assertTrue(reply("{}", 401).single() is ChatEvent.Error)
        assertEquals(ChatEvent.Done, reply(event("response.completed")).last())
        assertEquals("Bearer access-2", lastRequest().headers["Authorization"])
    }

    @Test
    fun `a reply without end is stopped`() {
        signIn()
        val events = reply(delta("字".repeat(1500)).repeat(5) + event("response.completed"))
        assertEquals(listOf(ChatEvent.Delta::class, ChatEvent.Delta::class, ChatEvent.Done::class), events.map { it::class })
    }

    @Test
    fun `lists the models that are meant to be shown, and needs a sign-in`() {
        assertTrue((reply("").single() as ChatEvent.Error).message.startsWith("Sign in"))
        signIn()
        assertEquals(listOf("gpt-6.3-astra", "gpt-6-luna"), runBlocking { account.models() }.map { it.id })
        assertNotEquals(null, account.state.value.email)
    }
}
