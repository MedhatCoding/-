package com.medhat.dhikri

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject
import java.io.File

private data class AdhkarAudioTrack(
    val id: Int,
    val title: String,
    val category: String,
    val reciter: String,
    val fileName: String
) {
    val url: String get() = "https://archive.org/download/makkah-live.-net-athkar-01/$fileName"
}

private val adhkarAudioTracks = listOf(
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

@Composable
fun AdhkarLibraryScreen(modifier: Modifier = Modifier, onUseForReminder: (String, String) -> Unit = { _, _ -> }) {
    val context = LocalContext.current
    val gold = Color(0xFFFFD98B)
    val card = Color(0xFF17352B)
    var mode by remember { mutableStateOf("النصوص") }
    var selectedCategory by remember { mutableStateOf("أذكار الصباح") }
    var message by remember { mutableStateOf("") }
    val categories = remember {
        runCatching {
            val json = context.assets.open("adhkar/athkar.json").bufferedReader().use { it.readText() }
            val obj = JSONObject(json)
            (0 until obj.length()).map { obj.names()!!.getString(it) } +
                listOf("أدعية من القرآن", "أدعية من السنة", "الرقية الشرعية", "أسماء الله الحسنى")
        }.getOrDefault(listOf("أذكار الصباح", "أذكار المساء", "أدعية من القرآن", "أدعية من السنة", "الرقية الشرعية", "أسماء الله الحسنى"))
    }
    val entries = remember(selectedCategory) {
        runCatching {
            val path = when (selectedCategory) {
                "أدعية من القرآن" -> "adhkar/quran_duas.json"
                "أدعية من السنة" -> "adhkar/sunnah_duas.json"
                "الرقية الشرعية" -> "adhkar/ruqiya.json"
                "أسماء الله الحسنى" -> "adhkar/allah_names.json"
                else -> "adhkar/athkar.json"
            }
            val raw = context.assets.open(path).bufferedReader().use { it.readText() }
            val array = if (selectedCategory in listOf("أدعية من القرآن", "أدعية من السنة", "الرقية الشرعية", "أسماء الله الحسنى")) {
                org.json.JSONArray(raw)
            } else {
                JSONObject(raw).optJSONArray(selectedCategory) ?: org.json.JSONArray()
            }
            (0 until array.length()).map { i ->
                val item = array.getJSONObject(i)
                val text = if (selectedCategory == "أسماء الله الحسنى") item.optString("name") + "\\n" + item.optString("text") else item.optString("text")
                Triple(text, item.optInt("counter", 1), item.optString("id"))
            }
        }.getOrDefault(emptyList())
    }
    val audioFolder = remember { File(context.getExternalFilesDir(null), "adhkar_audio").apply { mkdirs() } }

    Column(modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("مكتبة الأذكار", color = gold, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text("النصوص مصنفة حسب المناسبة، والتسجيلات الصوتية منفصلة ويمكن تنزيلها للاستماع دون إنترنت.", color = Color.White, fontSize = 12.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = mode == "النصوص", onClick = { mode = "النصوص" }, label = { Text("الأذكار المكتوبة") })
            FilterChip(selected = mode == "التسجيلات", onClick = { mode = "التسجيلات" }, label = { Text("التسجيلات الصوتية") })
        }
        if (mode == "النصوص") {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                categories.forEach { category ->
                    FilterChip(selected = selectedCategory == category, onClick = { selectedCategory = category }, label = { Text(category, maxLines = 1) })
                }
            }
            Text("${entries.size} ذكرًا في قسم «$selectedCategory»", color = gold, fontSize = 13.sp)
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(entries) { entry ->
                    Card(colors = CardDefaults.cardColors(containerColor = card), shape = RoundedCornerShape(16.dp)) {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(entry.first, color = Color.White, fontSize = 17.sp, lineHeight = 29.sp)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("عدد التكرار: ${entry.second}", color = gold, fontSize = 12.sp)
                                TextButton(onClick = {
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("الذكر", entry.first))
                                    message = "تم نسخ الذكر"
                                }) { Text("نسخ") }
                            }
                        }
                    }
                }
            }
        } else {
            Button(onClick = {
                val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                var queued = 0
                adhkarAudioTracks.forEach { track ->
                    val target = File(audioFolder, track.fileName)
                    if (!target.exists()) {
                        runCatching {
                            val request = DownloadManager.Request(Uri.parse(track.url))
                                .setTitle(track.title + " - " + track.reciter)
                                .setDescription("تنزيل تسجيل الأذكار للاستماع الشخصي دون إنترنت")
                                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                                .setDestinationInExternalFilesDir(context, "adhkar_audio", track.fileName)
                                .setAllowedOverMetered(true)
                                .setAllowedOverRoaming(false)
                            dm.enqueue(request)
                            queued++
                        }
                    }
                }
                message = if (queued == 0) "كل التسجيلات التي حددت للتنزيل موجودة بالفعل" else "بدأ تنزيل $queued تسجيلات. تابع تقدمها من إشعارات الهاتف."
            }, modifier = Modifier.fillMaxWidth()) { Text("تنزيل كل التسجيلات المتاحة (11)") }
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(adhkarAudioTracks) { track ->
                    val localFile = File(audioFolder, track.fileName)
                    Card(colors = CardDefaults.cardColors(containerColor = card), shape = RoundedCornerShape(16.dp)) {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(track.title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                            Text(track.reciter, color = gold, fontSize = 13.sp)
                            Text(
                                when(track.category) { "الصباح" -> "قسم الصباح"; "المساء" -> "قسم المساء"; "النوم" -> "قسم النوم"; "الاستيقاظ" -> "قسم الاستيقاظ"; else -> "تسجيل عام" },
                                color = Color.LightGray, fontSize = 11.sp
                            )
                            Text(if (localFile.exists() && localFile.length() > 0) "محفوظ على الهاتف • يعمل دون إنترنت" else "متاح للتشغيل عبر الإنترنت والتنزيل", color = if (localFile.exists() && localFile.length() > 0) Color(0xFF9BC6A4) else Color.LightGray, fontSize = 11.sp)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = {
                                    val uri = if (localFile.exists() && localFile.length() > 0) Uri.fromFile(localFile).toString() else track.url
                                    Media3PlaybackService.start(context, uri, track.title + " - " + track.reciter, 1, context.getSharedPreferences("dhikri_settings", Context.MODE_PRIVATE).getInt("playback_volume", 80))
                                    message = if (localFile.exists()) "تشغيل النسخة المحفوظة دون إنترنت" else "بدأ التشغيل عبر الإنترنت"
                                }) { Text("تشغيل") }
                                OutlinedButton(onClick = {
                                    val uri = if (localFile.exists() && localFile.length() > 0) Uri.fromFile(localFile).toString() else track.url
                                    context.getSharedPreferences("dhikri_settings", Context.MODE_PRIVATE).edit()
                                        .putString("tasbih_default_voice_uri", uri)
                                        .putString("tasbih_default_voice_name", track.reciter)
                                        .apply()
                                    message = "تم تعيين هذا الصوت كصوت افتراضي للسبحة. يمكنك تخصيص صوت مختلف لكل ذكر."
                                }) { Text("صوت السبحة") }
                                OutlinedButton(onClick = {
                                    val uri = if (localFile.exists() && localFile.length() > 0) Uri.fromFile(localFile).toString() else track.url
                                    onUseForReminder(uri, track.title + " - " + track.reciter)
                                    message = "تم اختيار التسجيل للتذكير. ارجع للرئيسية لحفظ موعده."
                                }) { Text("للتذكير") }
                                OutlinedButton(onClick = {
                                    if (localFile.exists() && localFile.length() > 0) message = "التسجيل محفوظ بالفعل"
                                    else {
                                        val request = DownloadManager.Request(Uri.parse(track.url))
                                            .setTitle(track.title + " - " + track.reciter)
                                            .setDescription("تنزيل للاستماع الشخصي دون إنترنت")
                                            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                                            .setDestinationInExternalFilesDir(context, "adhkar_audio", track.fileName)
                                        (context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(request)
                                        message = "بدأ تنزيل التسجيل؛ ستصلك رسالة عند اكتماله"
                                    }
                                }) { Text(if (localFile.exists()) "تم التنزيل" else "تنزيل") }
                            }
                        }
                    }
                }
            }
        }
        if (message.isNotBlank()) Text(message, color = Color(0xFF9BC6A4), fontSize = 12.sp)
        Text("مصدر التسجيلات: Makkah Live / Internet Archive. التنزيل مخصص للاستماع الشخصي؛ لا يعاد نشر الملفات.", color = Color.LightGray, fontSize = 10.sp)
    }
}
