package dev.aichan.companion.pet

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.util.LruCache
import dev.aichan.companion.stage.CharacterPacks
import org.json.JSONObject
import java.io.File

/**
 * Pose pictures of a character: a downloaded pack in noBackupFilesDir/packs/<id>/chibi/ wins over the
 * bundled assets/characters/<id>/chibi/. A character with neither is drawn as DeepSeek.
 */
object PoseStore {
    private const val FALLBACK = "deepseek"
    private val notPoses = setOf("avatar", "mini", "portrait", "portrait-card")

    private val cache = object : LruCache<String, Bitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }

    private fun folder(id: String) = "characters/$id/chibi"
    private fun downloaded(context: Context, id: String) = File(CharacterPacks.downloadDir(context), "$id/chibi")

    /** Pose name to file name. */
    private fun files(context: Context, id: String): Map<String, String> {
        val names = downloaded(context, id).list()?.takeIf { it.isNotEmpty() }
            ?: context.assets.list(folder(id)).orEmpty()
        return names.filter { it.endsWith(".webp") || it.endsWith(".png") }
            .associateBy { it.substringBeforeLast('.') }
            .filterKeys { it !in notPoses }
    }

    private fun resolve(context: Context, id: String) =
        if (files(context, id).isEmpty()) FALLBACK else id

    fun poses(context: Context, characterId: String): Set<String> =
        files(context, resolve(context, characterId)).keys

    /** Decoded straight to at most [maxWidth] x [maxHeight] pixels, or null if it cannot be read. */
    fun load(context: Context, characterId: String, pose: String, maxWidth: Int, maxHeight: Int): Bitmap? {
        val id = resolve(context, characterId)
        val key = "$id/$pose@${maxWidth}x$maxHeight"
        cache.get(key)?.let { return it }
        val file = files(context, id)[pose] ?: return null
        return runCatching {
            val local = File(downloaded(context, id), file)
            val source = if (local.isFile) {
                ImageDecoder.createSource(local)
            } else {
                ImageDecoder.createSource(context.assets, "${folder(id)}/$file")
            }
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                val w = info.size.width
                val h = info.size.height
                val scale = minOf(maxWidth.toFloat() / w, maxHeight.toFloat() / h, 1f)
                decoder.setTargetSize(maxOf(1, (w * scale).toInt()), maxOf(1, (h * scale).toInt()))
                // RemoteViews cannot parcel a hardware bitmap reliably.
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        }.getOrNull()?.also { cache.put(key, it) }
    }

    fun name(context: Context, characterId: String): String = runCatching {
        val local = File(downloaded(context, characterId), "character.json")
        val json = if (local.isFile) {
            local.readText()
        } else {
            context.assets.open("${folder(characterId)}/character.json").bufferedReader().use { it.readText() }
        }
        JSONObject(json).getString("name")
    }.getOrDefault(characterId)
}
