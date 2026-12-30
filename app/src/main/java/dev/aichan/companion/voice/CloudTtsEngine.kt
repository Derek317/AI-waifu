package dev.aichan.companion.voice

import dev.aichan.companion.core.perform.Mood
import dev.aichan.companion.core.voice.Pcm
import dev.aichan.companion.core.voice.TtsEngine
import dev.aichan.companion.core.voice.VoiceSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** The user's own words in a clip, for a cloned voice. [clip]'s extension is its audio subtype. */
class Reference(val clip: File, val text: String)

class CloudAccount(val baseUrl: String, val model: String, val key: String?)

/**
 * A service with SiliconFlow's speech request, on the user's own key.
 * https://docs.siliconflow.com/en/api-reference/audio/create-speech
 */
class CloudTtsEngine(
    private val account: () -> CloudAccount,
    private val profile: Profile,
    private val reference: () -> Reference?,
    private val client: OkHttpClient = sharedClient,
) : TtsEngine {
    override val id = "cloud"

    override suspend fun isReady() = withContext(Dispatchers.IO) { account().key != null }

    override suspend fun synthesize(text: String, voice: VoiceSpec, mood: Mood): Pcm = withContext(Dispatchers.IO) {
        val account = account()
        val key = account.key ?: throw IOException("Add your key for the cloud voice first")
        val url = "${account.baseUrl.trimEnd('/')}/audio/speech".toHttpUrlOrNull()
            ?: throw IOException("The cloud voice address is not valid")
        // The key must not cross the network in the clear. MockWebServer is the only http user.
        if (!url.isHttps && url.host != "localhost") throw IOException("The cloud voice address must start with https://")

        val body = speechRequest(account.model, text, voice, profile.speed(mood), profile.style(mood, isChinese(text)), reference())
        val request = try {
            Request.Builder().url(url).header("Authorization", "Bearer $key")
                .post(body.toRequestBody("application/json".toMediaType())).build()
        } catch (_: IllegalArgumentException) { // its message may quote the key
            throw IOException("The key for the cloud voice has characters that cannot be sent")
        }
        client.newCall(request).await().use { response ->
            if (!response.isSuccessful) throw IOException(describe(response.code))
            decodeWav(response.body.bytes())
        }
    }

    internal companion object {
        val sharedClient: OkHttpClient by lazy { OkHttpClient.Builder().readTimeout(60, TimeUnit.SECONDS).build() }

        fun speechRequest(
            model: String,
            text: String,
            voice: VoiceSpec,
            moodSpeed: Float,
            style: String,
            reference: Reference?,
        ) = buildJsonObject {
            put("model", model)
            // Only CosyVoice takes an instruction; any other model would read it aloud.
            val instructed = style.isNotEmpty() && model.contains("CosyVoice", ignoreCase = true)
            put("input", if (instructed) "$style<|endofprompt|>$text" else text)
            if (reference == null) {
                put("voice", voice.voiceId)
            } else {
                // The two exclude each other; the guide's example leaves the voice empty:
                // https://docs.siliconflow.com/en/userguide/capabilities/text-to-speech
                put("voice", "")
                putJsonArray("references") {
                    addJsonObject {
                        val audio = Base64.getEncoder().encodeToString(reference.clip.readBytes())
                        put("audio", "data:audio/${reference.clip.extension};base64,$audio")
                        put("text", reference.text)
                    }
                }
            }
            put("response_format", "wav")
            put("sample_rate", 24000)
            put("stream", false)
            put("speed", (voice.baseSpeed * moodSpeed).coerceIn(0.25f, 4f))
        }.toString()

        fun describe(code: Int) = when (code) {
            400 -> "The cloud voice service refused the request (HTTP 400). Check the model, the voice name and any reference clip (under 30 seconds)."
            401, 403 -> "The cloud voice key was refused (HTTP $code). Check the key."
            402 -> "The cloud voice account is out of credit (HTTP 402)."
            404 -> "The cloud voice address or model was not found (HTTP 404)."
            429 -> "Too many requests to the cloud voice (HTTP 429). Wait a little and try again."
            else -> "The cloud voice service failed (HTTP $code)."
        }
    }
}

private suspend fun Call.await(): Response = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onResponse(call: Call, response: Response) =
            continuation.resume(response) { _, unused, _ -> unused.close() }

        override fun onFailure(call: Call, e: IOException) =
            continuation.resumeWithException(IOException("The cloud voice service could not be reached: ${e.message}", e))
    })
}
