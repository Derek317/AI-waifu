package dev.aichan.companion.voice

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import dev.aichan.companion.chat.ModelStore
import dev.aichan.companion.core.state.CompanionBus
import dev.aichan.companion.core.voice.VoiceSpec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.util.Collections
import java.util.WeakHashMap

/** Everything about her voice, shared by the whole app: `Voices.get(context)`. */
class Voices private constructor(context: Context) {
    private val app = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private fun asset(name: String) = app.assets.open("catalog/$name").use { it.readBytes().decodeToString() }

    val settings = VoiceSettings(app)
    val catalog = VoiceCatalog.parse(asset("voices.json"))
    val model = VoiceModelStore(
        File(app.noBackupFilesDir, "voice-models"),
        VoiceModelCatalog.parse(asset("voice-models.json")).models.single(),
    )
    val irodoriStore = IrodoriStore(File(app.noBackupFilesDir, "voice-models"), IrodoriFiles.parse(asset("voice-models.json")))
    val irodoriFits by lazy {
        memory().let { ModelStore.ramGb(if (Build.VERSION.SDK_INT >= 34) it.advertisedMem else it.totalMem) } >= IrodoriModel.MIN_RAM_GB
    }
    private val kokoro = KokoroModel(model)
    private val irodoriVoices = IrodoriVoices.parse(asset("voices.json"))
    private val irodori = IrodoriModel({ irodoriStore.folder != null }, start = ::startIrodori)
    private val system = SystemTts(app)
    private val downloads = mutableMapOf<EngineId, Job>()
    private val queues = Collections.synchronizedMap(WeakHashMap<SpeechQueue, Unit>())

    /** The selected engine for [characterId], then the system voice to fall back on. */
    fun speakers(characterId: String): List<Speaker> = when {
        speaksJapanese -> listOf(EngineId.IRODORI) // the system voice would read Japanese with a Chinese or English one
        else -> listOf(settings.engine, EngineId.SYSTEM).distinct() - EngineId.IRODORI
    }.map { speaker(characterId, it) }

    /** Whether her words must be turned into Japanese for the voice. Until the model is here, the system voice speaks. */
    val speaksJapanese get() = settings.engine == EngineId.IRODORI && irodoriFits && irodori.isInstalled

    private fun startIrodori(): Process {
        val model = irodoriStore.folder?.listFiles()?.singleOrNull() ?: throw IOException("The Irodori voice model is not downloaded")
        if (memory().run { availMem - threshold } < IrodoriModel.NEEDED_BYTES) throw IOException("There is not enough free memory for the Irodori voice right now")
        val program = File(app.applicationInfo.nativeLibraryDir, "libirodori.so")
        if (!program.exists()) throw IOException("The Irodori voice does not run on this phone")
        val folder = File(app.noBackupFilesDir, "irodori").apply { mkdirs() }
        val voices = irodoriVoices.characters.flatMap { id ->
            val file = File(folder, "$id.voice.gguf")
            app.assets.open("irodori/${file.name}").use { from -> file.outputStream().use(from::copyTo) }
            listOf("--add-voice", "$id=${file.path}")
        }
        return ProcessBuilder(listOf(program.path, "worker", model.path, "--threads", "4", "--low-memory") + voices)
            .redirectError(File("/dev/null")).start()
    }

    private fun memory() =
        ActivityManager.MemoryInfo().also { app.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }

    fun baseSpeed(characterId: String, engine: EngineId) =
        settings.speed(characterId, engine) ?: catalog.profile(characterId, engine).baseSpeed

    private fun speaker(characterId: String, id: EngineId): Speaker {
        val profile = catalog.profile(characterId, id)
        val engine = when (id) {
            EngineId.SYSTEM -> SystemTtsEngine(system, profile)
            EngineId.KOKORO -> SherpaKokoroEngine(kokoro, profile)
            EngineId.CLOUD -> CloudTtsEngine(
                account = { CloudAccount(settings.cloudBaseUrl, settings.cloudModel, settings.cloudKey) },
                profile = profile,
                reference = { reference(characterId) },
            )
            EngineId.IRODORI -> IrodoriEngine(irodori, irodoriVoices)
        }
        val voiceId = when {
            id != EngineId.CLOUD -> profile.voiceId
            // SiliconFlow names a preset voice "<model>:<voice>".
            else -> settings.cloudVoice(characterId).ifEmpty { "${settings.cloudModel}:${profile.voiceId}" }
        }
        return Speaker(engine, VoiceSpec(engine.id, voiceId, baseSpeed(characterId, id)))
    }

    private fun reference(characterId: String): Reference? {
        val clip = settings.clip(characterId) ?: return null
        return settings.clipText(characterId).ifEmpty { null }?.let { Reference(clip, it) }
    }

    /** A queue that follows the engine, voice and speed settings as they change, one segment at a time. */
    fun newQueue(
        listener: SpeechQueue.Listener,
        characterId: () -> String = { CompanionBus.snapshot.value.characterId },
    ) = SpeechQueue(scope, AudioTrackSink(app), listener) { speakers(characterId()) }.also { queues[it] = Unit }

    fun selectEngine(engine: EngineId) {
        settings.engine = engine
        // Their memory is better left to the chat model.
        if (engine != EngineId.KOKORO) scope.launch { kokoro.release() }
        if (engine != EngineId.IRODORI) scope.launch { irodori.release() }
    }

    /** Runs on when the screen closes. Progress and failure are in [VoiceModelStore.state] and [IrodoriStore.state]. */
    @Synchronized
    fun downloadModel(engine: EngineId) {
        if (downloads[engine]?.isActive == true) return
        downloads[engine] = scope.launch { if (engine == EngineId.IRODORI) irodoriStore.install() else model.install() }
    }

    @Synchronized
    fun cancelDownload(engine: EngineId) {
        downloads[engine]?.cancel()
    }

    suspend fun deleteModel(engine: EngineId) {
        synchronized(this) { downloads[engine] }?.cancelAndJoin()
        if (engine == EngineId.IRODORI) {
            irodori.release()
            irodoriStore.delete()
        } else {
            kokoro.release()
            model.delete()
        }
    }

    companion object {
        @Volatile private var instance: Voices? = null

        /** Frees the on-device voice model, if one is loaded. [silence] also drops queued speech, which would load it again. */
        suspend fun releaseModel(silence: Boolean) {
            val voices = instance ?: return
            if (silence) synchronized(voices.queues) { voices.queues.keys.toList() }.forEach(SpeechQueue::interrupt)
            voices.kokoro.release()
            voices.irodori.release()
        }

        fun get(context: Context): Voices =
            instance ?: synchronized(this) { instance ?: Voices(context).also { instance = it } }
    }
}
