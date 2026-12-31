package com.medhat.dhikri

import android.content.Context
import android.net.Uri
import java.io.File
import org.json.JSONObject

/** One shared catalogue for reminders, the tasbih and future voice-enabled features. */
internal data class AdhkarAudioTrack(
    val id: Int,
    val title: String,
    val category: String,
    val reciter: String,
    val fileName: String,
    val replacementPath: String? = null,
    val tasbihVoice: Boolean = false
) {
    val url: String get() = "https://archive.org/download/makkah-live.-net-athkar-01/$fileName"
}

internal object SharedAudioLibrary {
    private const val PREFS = "dhikri_shared_audio"
    private const val META_KEY = "track_metadata"
    private val defaults = listOf(
        AdhkarAudioTrack(1, "أذكار الاستيقاظ من النوم", "الاستيقاظ", "مشاري العفاسي", "MakkahLive.Net_athkar_01.mp3"),
        AdhkarAudioTrack(2, "أذكار اليوم والليلة", "عام", "ناصر القطامي", "MakkahLive.Net_athkar_02.mp3"),
        AdhkarAudioTrack(3, "أذكار الصباح", "الصباح", "مشاري العفاسي", "MakkahLive.Net_athkar_03.mp3"),
        AdhkarAudioTrack(4, "أذكار المساء", "المساء", "مشاري العفاسي", "MakkahLive.Net_athkar_04.mp3"),
        AdhkarAudioTrack(5, "أذكار الصباح", "الصباح", "فارس عباد", "MakkahLive.Net_athkar_05.mp3"),
        AdhkarAudioTrack(6, "أذكار المساء", "المساء", "فارس عباد", "MakkahLive.Net_athkar_06.mp3"),
        AdhkarAudioTrack(7, "أذكار الصباح", "الصباح", "محمد جبريل", "MakkahLive.Net_athkar_07.mp3"),
        AdhkarAudioTrack(8, "أذكار المساء", "المساء", "محمد جبريل", "MakkahLive.Net_athkar_08.mp3"),
        AdhkarAudioTrack(9, "أذكار الصباح", "الصباح", "غير مذكور بالمصدر", "MakkahLive.Net_athkar_09.mp3"),
        AdhkarAudioTrack(10, "أذكار المساء", "المساء", "غير مذكور بالمصدر", "MakkahLive.Net_athkar_10.mp3"),
        AdhkarAudioTrack(11, "أذكار ما قبل النوم", "النوم", "مشاري العفاسي", "MakkahLive.Net_athkar_11.mp3")
    )
    private fun preferences(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun tracks(context: Context): List<AdhkarAudioTrack> {
        val metadata = runCatching { JSONObject(preferences(context).getString(META_KEY, "{}") ?: "{}") }
            .getOrDefault(JSONObject())
        val builtIn = defaults.map { base ->
            val item = metadata.optJSONObject(base.id.toString()) ?: JSONObject()
            base.copy(
                title = item.optString("title", base.title).ifBlank { base.title },
                category = item.optString("category", base.category).ifBlank { base.category },
                reciter = item.optString("reciter", base.reciter).ifBlank { base.reciter },
                replacementPath = item.optString("replacementPath").takeIf { it.isNotBlank() },
                tasbihVoice = item.optBoolean("tasbihVoice", false)
            )
        }
        val custom = metadata.keys().asSequence().mapNotNull { key ->
            val id = key.toIntOrNull() ?: return@mapNotNull null
            val item = metadata.optJSONObject(key) ?: return@mapNotNull null
            if (!item.optBoolean("custom", false)) return@mapNotNull null
            AdhkarAudioTrack(
                id = id,
                title = item.optString("title", "تسجيل ذكر مفرد"),
                category = item.optString("category", "ذكر مفرد"),
                reciter = item.optString("reciter", "غير محدد"),
                fileName = item.optString("fileName", "custom_$id.mp3"),
                replacementPath = item.optString("replacementPath").takeIf { it.isNotBlank() },
                tasbihVoice = item.optBoolean("tasbihVoice", true)
            )
        }.toList()
        return builtIn + custom
    }

    fun saveMetadata(context: Context, id: Int, title: String, reciter: String, category: String, tasbihVoice: Boolean) {
        require(title.isNotBlank()) { "اسم التسجيل مطلوب" }
        require(tracks(context).any { it.id == id }) { "رقم التسجيل غير معروف" }
        val prefs = preferences(context)
        val metadata = runCatching { JSONObject(prefs.getString(META_KEY, "{}") ?: "{}") }.getOrDefault(JSONObject())
        val item = metadata.optJSONObject(id.toString()) ?: JSONObject()
        item.put("title", title.trim()).put("reciter", reciter.trim().ifBlank { "غير محدد" })
            .put("category", category.trim().ifBlank { "عام" })
            .put("tasbihVoice", tasbihVoice)
        metadata.put(id.toString(), item)
        prefs.edit().putString(META_KEY, metadata.toString()).apply()
    }

    fun replaceAudio(context: Context, id: Int, source: Uri, displayName: String?): File {
        require(tracks(context).any { it.id == id }) { "رقم التسجيل غير معروف" }
        val folder = File(context.filesDir, "shared_adhkar_audio").apply { mkdirs() }
        val extension = displayName?.substringAfterLast('.', "mp3")?.lowercase()
            ?.takeIf { it.matches(Regex("[a-z0-9]{2,5}")) } ?: "mp3"
        val destination = File(folder, "track_${id}_${System.currentTimeMillis()}.$extension")
        context.contentResolver.openInputStream(source)?.use { input ->
            destination.outputStream().use { output -> input.copyTo(output) }
        } ?: error("تعذر قراءة التسجيل المحدد")
        require(destination.length() > 0L) { "ملف التسجيل فارغ" }
        val prefs = preferences(context)
        val metadata = runCatching { JSONObject(prefs.getString(META_KEY, "{}") ?: "{}") }.getOrDefault(JSONObject())
        val item = metadata.optJSONObject(id.toString()) ?: JSONObject()
        item.put("replacementPath", destination.absolutePath)
        metadata.put(id.toString(), item)
        prefs.edit().putString(META_KEY, metadata.toString()).apply()
        return destination
    }

    fun addCustomTrack(context: Context, source: Uri, displayName: String?, reciter: String): AdhkarAudioTrack {
        val prefs = preferences(context)
        val metadata = runCatching { JSONObject(prefs.getString(META_KEY, "{}") ?: "{}") }.getOrDefault(JSONObject())
        val nextId = (metadata.keys().asSequence().mapNotNull { it.toIntOrNull() }.maxOrNull() ?: 999).coerceAtLeast(999) + 1
        val sourceName = displayName.orEmpty()\n        val rawName = sourceName.substringBeforeLast('.', sourceName).trim().ifBlank { "تسجيل ذكر مفرد" }
        val extension = displayName?.substringAfterLast('.', "mp3")?.lowercase()
            ?.takeIf { it.matches(Regex("[a-z0-9]{2,5}")) } ?: "mp3"
        val folder = File(context.filesDir, "shared_adhkar_audio").apply { mkdirs() }
        val destination = File(folder, "custom_${nextId}_${System.currentTimeMillis()}.$extension")
        context.contentResolver.openInputStream(source)?.use { input ->
            destination.outputStream().use { output -> input.copyTo(output) }
        } ?: error("تعذر قراءة التسجيل المحدد")
        require(destination.length() > 0L) { "ملف التسجيل فارغ" }
        val track = JSONObject()
            .put("custom", true)
            .put("title", rawName)
            .put("reciter", reciter.trim().ifBlank { "غير محدد" })
            .put("category", "ذكر مفرد")
            .put("fileName", destination.name)
            .put("replacementPath", destination.absolutePath)
            .put("tasbihVoice", true)
        metadata.put(nextId.toString(), track)
        prefs.edit().putString(META_KEY, metadata.toString()).apply()
        return AdhkarAudioTrack(nextId, rawName, "ذكر مفرد", reciter.trim().ifBlank { "غير محدد" }, destination.name, destination.absolutePath, true)
    }

    fun tasbihTracks(context: Context): List<AdhkarAudioTrack> = tracks(context).filter { it.tasbihVoice }

    fun localFile(context: Context, track: AdhkarAudioTrack): File? {
        val replacement = track.replacementPath?.let { File(it) }
        if (replacement?.isFile == true && replacement.length() > 0L) return replacement
        val downloaded = File(context.getExternalFilesDir(null), "adhkar_audio/${track.fileName}")
        return downloaded.takeIf { it.isFile && it.length() > 0L }
    }

    /** Stable reference: reminders and voice features resolve the latest edited track at playback time. */
    fun audioUri(context: Context, track: AdhkarAudioTrack): String =
        Uri.Builder().scheme("dhikri-audio").authority("track").appendPath(track.id.toString()).build().toString()

    fun resolveUri(context: Context, raw: String): Uri {
        val incoming = Uri.parse(raw)
        if (incoming.scheme != "dhikri-audio" || incoming.host != "track") return incoming
        val id = incoming.lastPathSegment?.toIntOrNull() ?: return incoming
        val track = tracks(context).firstOrNull { it.id == id } ?: return incoming
        return localFile(context, track)?.let { Uri.fromFile(it) } ?: Uri.parse(track.url)
    }
}
