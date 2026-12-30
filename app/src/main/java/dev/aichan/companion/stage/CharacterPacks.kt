package dev.aichan.companion.stage

import android.content.Context
import java.io.File
import java.util.Locale
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class PackText(val name: String = "", val tagline: String = "")

@Serializable
data class PackExpression(val id: String, val name: String = "", val nameZh: String = "", val description: String = "")

/** The parts of pack.json that the prompt builder and the UI need. */
@Serializable
data class CharacterPack(
    val id: String,
    val accent: String? = null,
    val i18n: Map<String, PackText> = emptyMap(),
    val expressions: List<PackExpression> = emptyList(),
) {
    /** Name and tagline for [locale]; English, then any language, then the id. */
    fun text(locale: Locale): PackText {
        val language = if (locale.language != "zh") {
            locale.language
        } else if (locale.script == "Hant" || (locale.script.isEmpty() && locale.country in setOf("TW", "HK", "MO"))) {
            "zh-TW"
        } else {
            "zh-CN"
        }
        return i18n[language] ?: i18n["en"] ?: i18n.values.firstOrNull() ?: PackText(id)
    }
}

/** Where a character's Live2D pack is: in the app's assets, or downloaded into [downloadDir]. */
object CharacterPacks {
    const val ORIGIN = "https://appassets.androidplatform.net"

    /** Downloaded pack `<id>` lives in `noBackupFilesDir/packs/<id>/` (pack.json, rig.json, parts/). */
    const val DOWNLOADS = "packs"

    internal val ID = Regex("[a-z0-9][a-z0-9_-]*")
    private val json = Json { ignoreUnknownKeys = true }

    fun downloadDir(context: Context) = File(context.noBackupFilesDir, DOWNLOADS)

    /** The URL to pass to [StageController.load], or null when the character is not installed. */
    fun baseUrl(context: Context, id: String): String? = when {
        !ID.matches(id) -> null
        bundled(context, id) != null -> "$ORIGIN/assets/characters/$id/live2d/"
        File(downloadDir(context), "$id/pack.json").isFile -> "$ORIGIN/$DOWNLOADS/$id/"
        else -> null
    }

    /** Null when the character is not installed or its pack.json is unreadable. */
    fun read(context: Context, id: String): CharacterPack? {
        if (!ID.matches(id)) return null
        val text = bundled(context, id)
            ?: runCatching { File(downloadDir(context), "$id/pack.json").readText() }.getOrNull()
        return text?.let(::parse)
    }

    internal fun parse(text: String): CharacterPack? =
        runCatching { json.decodeFromString<CharacterPack>(text) }.getOrNull()?.let { pack ->
            // GPT's pack calls her signature face "poise"; web/src/stage.js renames it in the same way.
            if (pack.expressions.isEmpty() || pack.expressions.any { it.id == "signature" }) return pack
            pack.copy(expressions = listOf(pack.expressions[0].copy(id = "signature")) + pack.expressions.drop(1))
        }

    private fun bundled(context: Context, id: String): String? = runCatching {
        context.assets.open("characters/$id/live2d/pack.json").bufferedReader().use { it.readText() }
    }.getOrNull()
}
