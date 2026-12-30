package dev.aichan.companion.chat

import dev.aichan.companion.core.chat.ChatEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit

/** A failure whose message is written for the user. */
internal class Explained(message: String) : IOException(message)

private val client by lazy { OkHttpClient.Builder().readTimeout(60, TimeUnit.SECONDS).build() }

/**
 * Sends one request to a cloud chat [service] and reads its event stream. Cancelling the flow hangs up.
 * [parse] turns a line into an event, or null when it holds nothing to say; [explain] words a refusal.
 */
internal fun eventStream(
    service: String,
    request: suspend () -> Request,
    explain: (Response) -> String,
    parse: (String) -> ChatEvent?,
): Flow<ChatEvent> = callbackFlow {
    val call = try {
        client.newCall(request())
    } catch (e: IOException) {
        send(ChatEvent.Error(if (e is Explained) e.message!! else unreachable(service)))
        close()
        return@callbackFlow
    }
    launch {
        val end = try {
            call.execute().use { response ->
                if (!response.isSuccessful) return@use ChatEvent.Error(explain(response))
                val source = response.body.source()
                while (true) {
                    val event = parse(source.readUtf8Line() ?: break) ?: continue
                    if (event !is ChatEvent.Delta) return@use event
                    send(event)
                }
                cutOff(service) // the stream ended without its closing event
            }
        } catch (_: SerializationException) {
            cutOff(service)
        } catch (_: IOException) {
            ChatEvent.Error(unreachable(service))
        }
        send(end)
        this@callbackFlow.close()
    }
    awaitClose { call.cancel() }
}.flowOn(Dispatchers.IO)

internal fun cutOff(service: String) = ChatEvent.Error("$service's reply was cut off. Try again.")

internal fun unreachable(service: String) = "Could not reach $service. Check the internet connection and try again."
