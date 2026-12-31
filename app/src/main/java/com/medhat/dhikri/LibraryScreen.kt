package com.medhat.dhikri

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File

private data class DownloadedQuranSurah(
    val title: String,
    val reciter: String,
    val files: List<String>
)

private fun loadDownloadedQuran(context: Context): List<DownloadedQuranSurah> {
    val manager = context.getSystemService(DownloadManager::class.java)
    val cursor = manager.query(DownloadManager.Query().setFilterByStatus(DownloadManager.STATUS_SUCCESSFUL))
        ?: return emptyList()
    val grouped = linkedMapOf<Pair<String, String>, MutableList<Pair<Int, String>>>()
    cursor.use { c ->
        val titleColumn = c.getColumnIndex(DownloadManager.COLUMN_TITLE)
        val descriptionColumn = c.getColumnIndex(DownloadManager.COLUMN_DESCRIPTION)
        val uriColumn = c.getColumnIndex(DownloadManager.COLUMN_LOCAL_URI)
        while (c.moveToNext()) {
            val title = if (titleColumn >= 0) c.getString(titleColumn).orEmpty() else ""
            if (!title.startsWith("تنزيل سورة")) continue
            val description = if (descriptionColumn >= 0) c.getString(descriptionColumn).orEmpty() else ""
            val local = if (uriColumn >= 0) c.getString(uriColumn).orEmpty() else ""
            val uri = Uri.parse(local)
            val file = uri.path?.let(::File)
            if (file?.isFile != true || file.length() <= 0L) continue
            val reciter = description.substringAfter("القارئ:", "").substringBefore("•").trim()
            val ayah = Regex("الآية\\s+(\\d+)").find(description)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: Int.MAX_VALUE
            val groupKey = title to reciter
            grouped.getOrPut(groupKey) { mutableListOf() }.add(ayah to uri.toString())
        }
    }
    return grouped.map { (key, value) ->
        DownloadedQuranSurah(key.first, key.second, value.sortedBy { it.first }.map { it.second })
    }.sortedWith(compareBy<DownloadedQuranSurah> { it.title }.thenBy { it.reciter })
}

@Composable
internal fun LibraryScreen(
    modifier: Modifier = Modifier,
    onUseForReminder: (String, String) -> Unit = { _, _ -> }
) {
    val context = LocalContext.current
    var section by remember { mutableStateOf("التسجيلات") }
    val gold = Color(0xFFFFD98B)
    Column(modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("المكتبة", color = gold, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text("كل تسجيلاتك وتنزيلات القرآن، مع ربط صوت مستقل بكل ذكر.", color = Color.LightGray, fontSize = 12.sp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            listOf("التسجيلات", "تنزيلات القرآن", "صوت كل ذكر").forEach { label ->
                FilterChip(
                    selected = section == label,
                    onClick = { section = label },
                    label = { Text(label, maxLines = 1) }
                )
            }
        }
        when (section) {
            "التسجيلات" -> AdhkarLibraryScreen(Modifier.weight(1f), initialMode = "التسجيلات", onUseForReminder = onUseForReminder)
            "تنزيلات القرآن" -> QuranDownloadsLibrary(Modifier.weight(1f))
            else -> DhikrVoiceAssignmentLibrary(Modifier.weight(1f))
        }
    }
}

@Composable
private fun QuranDownloadsLibrary(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    val downloads = remember(refresh) { loadDownloadedQuran(context) }
    Column(modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("السور المحفوظة على الهاتف", color = Color(0xFFFFD98B), fontWeight = FontWeight.Bold)
            TextButton(onClick = { refresh++ }) { Text("تحديث") }
        }
        if (downloads.isEmpty()) {
            Text("لم يتم العثور على تنزيلات قرآن مكتملة بعد. نزّل سورة من صفحة القرآن، وستظهر هنا بعد اكتمال التنزيل.", color = Color.White, lineHeight = 24.sp)
        } else {
            Text("تم العثور على ${downloads.size} سورة/مجموعة تنزيل.", color = Color(0xFF9BC6A4), fontSize = 12.sp)
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(downloads, key = { it.title }) { item ->
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF17352B)), shape = RoundedCornerShape(14.dp)) {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(item.title.removePrefix("تنزيل "), color = Color(0xFFFFD98B), fontWeight = FontWeight.Bold)
                            Text("القارئ: ${item.reciter.ifBlank { "غير محدد" }} • ${item.files.size} ملف صوتي", color = Color.LightGray, fontSize = 12.sp)
                            Button(
                                onClick = {
                                    runCatching {
                                        Media3PlaybackService.startPlaylist(context, item.files, item.title.removePrefix("تنزيل ") + " • " + item.reciter, 80)
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("تشغيل السورة المحمّلة كاملة") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DhikrVoiceAssignmentLibrary(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("dhikri_settings", Context.MODE_PRIVATE) }
    val phrases = listOf(
        "سُبْحَانَ اللَّهِ",
        "الْحَمْدُ لِلَّهِ",
        "اللَّهُ أَكْبَرُ",
        "أَسْتَغْفِرُ اللَّهَ",
        "لَا إِلَهَ إِلَّا اللَّهُ",
        "لَا حَوْلَ وَلَا قُوَّةَ إِلَّا بِاللَّهِ",
        "اللَّهُمَّ صَلِّ وَسَلِّمْ عَلَى نَبِيِّنَا مُحَمَّدٍ"
    )
    var selectedPhrase by remember { mutableStateOf(phrases.first()) }
    var selectedTrackId by remember { mutableIntStateOf(-1) }
    var refresh by remember { mutableIntStateOf(0) }
    val shortTracks = remember(refresh) { SharedAudioLibrary.tasbihTracks(context) }
    val currentUri = prefs.getString("tasbih_voice_uri_" + selectedPhrase.hashCode(), "").orEmpty()
    LaunchedEffect(selectedPhrase, refresh) {
        selectedTrackId = shortTracks.firstOrNull {
            SharedAudioLibrary.audioUri(context, it) == currentUri
        }?.id ?: -1
    }
    Column(modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("اختيار صوت لكل ذكر", color = Color(0xFFFFD98B), fontWeight = FontWeight.Bold, fontSize = 17.sp)
        Text("اختر الذكر ثم اربطه بتسجيل قارئ. سيُستخدم التسجيل المختار مع كل ضغطة في السبحة.", color = Color.White, fontSize = 12.sp, lineHeight = 21.sp)
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(phrases) { phrase ->
                FilterChip(
                    selected = selectedPhrase == phrase,
                    onClick = { selectedPhrase = phrase },
                    label = { Text(phrase, maxLines = 2) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
        Text("التسجيل المختار: " + (shortTracks.firstOrNull { it.id == selectedTrackId }?.let { it.title + " — " + it.reciter } ?: "لا يوجد"), color = Color(0xFFFFD98B), fontSize = 12.sp)
        if (shortTracks.isEmpty()) {
            Text("لا توجد تسجيلات ذكر مفرد محددة بعد. افتح «التسجيلات»، ثم عدّل تسجيلًا قصيرًا مناسبًا وفعّل «تسجيل ذكر مفرد للسبحة». التسجيلات الطويلة للصباح والمساء لا تُعرض هنا حتى لا تُشغّل كاملة مع كل ضغطة.", color = Color(0xFFFFD6A5), fontSize = 12.sp, lineHeight = 21.sp)
        } else {
            shortTracks.forEach { track ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(Modifier.weight(1f)) {
                        Text(track.title, color = Color.White)
                        Text(track.reciter, color = Color.LightGray, fontSize = 11.sp)
                    }
                    RadioButton(selected = selectedTrackId == track.id, onClick = { selectedTrackId = track.id })
                }
            }
            Button(
                onClick = {
                    val track = shortTracks.firstOrNull { it.id == selectedTrackId }
                    if (track != null) {
                        val uri = SharedAudioLibrary.audioUri(context, track)
                        prefs.edit()
                            .putString("tasbih_voice_uri_" + selectedPhrase.hashCode(), uri)
                            .putString("tasbih_voice_name_" + selectedPhrase.hashCode(), track.title + " - " + track.reciter)
                            .apply()
                        refresh++
                    }
                },
                enabled = selectedTrackId != -1,
                modifier = Modifier.fillMaxWidth()
            ) { Text("حفظ صوت هذا الذكر") }
            OutlinedButton(
                onClick = {
                    prefs.edit()
                        .remove("tasbih_voice_uri_" + selectedPhrase.hashCode())
                        .remove("tasbih_voice_name_" + selectedPhrase.hashCode())
                        .apply()
                    selectedTrackId = -1
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("إلغاء الصوت المخصص لهذا الذكر") }
        }
    }
}
