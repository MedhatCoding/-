package com.medhat.dhikri

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import java.io.File

internal data class QuranReciter(
    val id: String,
    val nameAr: String,
    val cdnFolder: String
)

internal object QuranAudioCatalog {
    private val surahAyahCounts = intArrayOf(
        7,286,200,176,120,165,206,75,129,109,123,111,43,52,99,128,111,110,98,135,
        112,78,118,64,77,227,93,88,69,60,34,30,73,54,45,83,182,88,75,85,
        54,53,89,59,37,35,38,29,18,45,60,49,62,55,78,96,29,22,24,13,
        14,11,11,18,12,12,30,52,52,44,28,28,20,56,40,31,50,40,46,42,
        29,19,36,25,22,17,19,26,30,20,15,21,11,8,8,19,5,8,8,11,
        11,8,3,9,5,4,7,3,6,3,5,4,5,6
    )
    val reciters = listOf(
        QuranReciter("ar.alafasy", "مشاري راشد العفاسي", "64"),
        QuranReciter("ar.abdulbasitmurattal", "عبد الباسط عبد الصمد", "64"),
        QuranReciter("ar.mahermuaiqly", "ماهر المعيقلي", "128"),
        QuranReciter("ar.husary", "محمود خليل الحصري", "64"),
        QuranReciter("ar.minshawi", "محمد صديق المنشاوي", "128"),
        QuranReciter("ar.abdurrahmaansudais", "عبد الرحمن السديس", "64"),
        QuranReciter("ar.saoodshuraym", "سعود الشريم", "64"),
        QuranReciter("ar.shaatree", "أبو بكر الشاطري", "128"),
        QuranReciter("ar.hudhaify", "علي الحذيفي", "128"),
        QuranReciter("ar.ahmedajamy", "أحمد العجمي", "128"),
        QuranReciter("ar.yasseraldosari", "ياسر الدوسري", "quran-project-4")
    )

    fun surahAudioUrls(context: Context, reciter: QuranReciter, surah: Int): List<String> {
        require(surah in 1..114) { "Invalid surah: $surah" }
        return (1..surahAyahCounts[surah - 1]).map { ayah ->
            localAyahIfDownloaded(context, reciter, surah, ayah)?.toString()
                ?: ayahUrl(reciter, globalAyahNumber(surah, ayah))
        }
    }

    private fun globalAyahNumber(surah: Int, ayah: Int): Int {
        var global = ayah
        for (index in 0 until surah - 1) global += surahAyahCounts[index]
        return global
    }

    fun ayahUrl(reciter: QuranReciter, globalAyah: Int): String {
        if (reciter.id == "ar.yasseraldosari") {
            var remaining = globalAyah
            var surah = 1
            while (surah <= surahAyahCounts.size && remaining > surahAyahCounts[surah - 1]) {
                remaining -= surahAyahCounts[surah - 1]
                surah++
            }
            require(surah <= 114 && remaining in 1..surahAyahCounts[surah - 1]) { "Invalid global ayah: $globalAyah" }
            return "https://the-quran-project.github.io/Quran-Audio/Data/4/${surah}_${remaining}.mp3"
        }
        return "https://cdn.islamic.network/quran/audio/${reciter.cdnFolder}/${reciter.id}/$globalAyah.mp3"
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences("dhikri_settings", Context.MODE_PRIVATE)

    private fun key(reciter: QuranReciter, surah: Int, ayah: Int) =
        "quran_download_${reciter.id}_${surah}_${ayah}"

    private fun file(context: Context, reciter: QuranReciter, surah: Int, ayah: Int): File? {
        val directory = context.getExternalFilesDir("quran_audio") ?: return null
        return File(directory, "${reciter.id.replace('.', '_')}_${surah}_${ayah}.mp3")
    }

    fun localAyahIfDownloaded(context: Context, reciter: QuranReciter, surah: Int, ayah: Int): Uri? {
        val id = prefs(context).getLong(key(reciter, surah, ayah), -1L)
        if (id < 0L) return null
        val manager = context.getSystemService(DownloadManager::class.java)
        val cursor = manager.query(DownloadManager.Query().setFilterById(id)) ?: return null
        val successful = cursor.use {
            it.moveToFirst() && it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)) == DownloadManager.STATUS_SUCCESSFUL
        }
        val local = file(context, reciter, surah, ayah)
        return if (successful && local?.isFile == true && local.length() > 1000L) Uri.fromFile(local) else null
    }

    private fun isQueuedOrDownloaded(context: Context, reciter: QuranReciter, surah: Int, ayah: Int): Boolean {
        val id = prefs(context).getLong(key(reciter, surah, ayah), -1L)
        if (id < 0L) return false
        val manager = context.getSystemService(DownloadManager::class.java)
        val cursor = manager.query(DownloadManager.Query().setFilterById(id)) ?: return false
        return cursor.use {
            if (!it.moveToFirst()) false else {
                val status = it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                status == DownloadManager.STATUS_PENDING ||
                    status == DownloadManager.STATUS_RUNNING ||
                    status == DownloadManager.STATUS_PAUSED ||
                    status == DownloadManager.STATUS_SUCCESSFUL
            }
        }
    }

    fun enqueueSurah(
        context: Context,
        reciter: QuranReciter,
        surah: Int,
        firstGlobalAyah: Int,
        ayahCount: Int,
        surahName: String
    ): Int {
        val manager = context.getSystemService(DownloadManager::class.java)
        var queued = 0
        for (ayah in 1..ayahCount) {
            if (isQueuedOrDownloaded(context, reciter, surah, ayah)) continue
            val request = DownloadManager.Request(Uri.parse(ayahUrl(reciter, firstGlobalAyah + ayah - 1)))
                .setTitle("تنزيل سورة $surahName")
                .setDescription("القارئ: ${reciter.nameAr} • الآية $ayah من $ayahCount")
                .setMimeType("audio/mpeg")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setAllowedOverMetered(true)
                .setAllowedOverRoaming(false)
                .setDestinationInExternalFilesDir(
                    context,
                    "quran_audio",
                    "${reciter.id.replace('.', '_')}_${surah}_${ayah}.mp3"
                )
            val id = manager.enqueue(request)
            prefs(context).edit().putLong(key(reciter, surah, ayah), id).apply()
            queued++
        }
        return queued
    }
}
