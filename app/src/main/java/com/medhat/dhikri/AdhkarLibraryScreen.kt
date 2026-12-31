package com.medhat.dhikri

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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

@Composable
fun AdhkarLibraryScreen(modifier: Modifier = Modifier, onUseForReminder: (String, String) -> Unit = { _, _ -> }, initialMode: String = "النصوص") {
    val context = LocalContext.current
    val gold = Color(0xFFFFD98B)
    val card = Color(0xFF17352B)
    var mode by remember(initialMode) { mutableStateOf(initialMode) }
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
    var audioRefresh by remember { mutableIntStateOf(0) }
    val adhkarAudioTracks = remember(audioRefresh) { SharedAudioLibrary.tracks(context) }
    var editingTrack by remember { mutableStateOf<AdhkarAudioTrack?>(null) }
    var editingTitle by remember { mutableStateOf("") }
    var editingReciter by remember { mutableStateOf("") }
    var editingCategory by remember { mutableStateOf("") }
    var editingTasbihVoice by remember { mutableStateOf(false) }
    var newTrackReciter by remember { mutableStateOf("") }
    val replacementPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        val target = editingTrack
        if (uri != null && target != null) {
            runCatching {
                val displayName = context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME).coerceAtLeast(0)) else null
                }
                SharedAudioLibrary.replaceAudio(context, target.id, uri, displayName)
                audioRefresh++
                message = "تم استبدال ملف التسجيل ${target.id} وحفظه في المكتبة المشتركة."
            }.onFailure { message = "تعذر استبدال التسجيل: ${it.message}" }
        }
    }
    val customTrackPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                val displayName = context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME).coerceAtLeast(0)) else null
                }
                val track = SharedAudioLibrary.addCustomTrack(context, uri, displayName, newTrackReciter)
                audioRefresh++
                newTrackReciter = ""
                message = "تمت إضافة تسجيل ${track.title} إلى المكتبة كصوت ذكر مفرد، ويمكن ربطه بأي ذكر."
            }.onFailure { message = "تعذر إضافة التسجيل: ${it.message}" }
        }
    }
    var reviewStates by remember {
        mutableStateOf(adhkarAudioTracks.associate { track ->
            track.id.toString() to context.getSharedPreferences("adhkar_audio_review", Context.MODE_PRIVATE)
                .getString("review_${track.id}", "pending").orEmpty().ifBlank { "pending" }
        })
    }
    var reviewFilter by remember { mutableStateOf("الكل") }
    fun saveReview(trackId: Int, state: String) {
        context.getSharedPreferences("adhkar_audio_review", Context.MODE_PRIVATE)
            .edit().putString("review_$trackId", state).apply()
        reviewStates = reviewStates.toMutableMap().apply { put(trackId.toString(), state) }
    }
    fun reviewLabel(state: String) = when (state) {
        "approved" -> "صحيح ومعتمد"
        "needs_change" -> "يحتاج تعديل"
        else -> "لم تتم مراجعته"
    }

    if (editingTrack != null) {
        AlertDialog(
            onDismissRequest = { editingTrack = null },
            title = { Text("تعديل بيانات التسجيل رقم ${editingTrack!!.id}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(editingTitle, { editingTitle = it }, label = { Text("اسم التسجيل") }, singleLine = true)
                    OutlinedTextField(editingReciter, { editingReciter = it }, label = { Text("القارئ") }, singleLine = true)
                    OutlinedTextField(editingCategory, { editingCategory = it }, label = { Text("التصنيف") }, singleLine = true)
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Checkbox(checked = editingTasbihVoice, onCheckedChange = { editingTasbihVoice = it })
                        Column {
                            Text("تسجيل ذكر مفرد للسبحة", color = Color.White)
                            Text("فعّل هذا الخيار فقط لتسجيل قصير لذكر واحد، وليس لأذكار الصباح أو المساء الطويلة.", color = Color.LightGray, fontSize = 11.sp)
                        }
                    }
                    OutlinedButton(onClick = { replacementPicker.launch(arrayOf("audio/*")) }, modifier = Modifier.fillMaxWidth()) {
                        Text("استبدال ملف الصوت من الهاتف")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val target = editingTrack
                    if (target != null) {
                        runCatching {
                            SharedAudioLibrary.saveMetadata(context, target.id, editingTitle, editingReciter, editingCategory, editingTasbihVoice)
                            audioRefresh++
                            message = "تم حفظ بيانات التسجيل في المكتبة المشتركة."
                            editingTrack = null
                        }.onFailure { message = "تعذر حفظ البيانات: ${it.message}" }
                    }
                }) { Text("حفظ") }
            },
            dismissButton = { TextButton(onClick = { editingTrack = null }) { Text("إلغاء") } }
        )
    }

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
            Text("أضف تسجيلًا قصيرًا لذكر مفرد، ثم اختره من تبويب «صوت كل ذكر» لربطه بسبحان الله أو الاستغفار أو غيرهما.", color = Color.LightGray, fontSize = 12.sp)
            OutlinedTextField(
                value = newTrackReciter,
                onValueChange = { newTrackReciter = it },
                label = { Text("اسم القارئ للتسجيل الجديد (اختياري)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedButton(
                onClick = { customTrackPicker.launch(arrayOf("audio/*")) },
                modifier = Modifier.fillMaxWidth()
            ) { Text("＋ إضافة تسجيل ذكر مفرد من الهاتف") }
            Button(onClick = {
                val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                var queued = 0
                adhkarAudioTracks.forEach { track ->
                    val target = SharedAudioLibrary.localFile(context, track) ?: File(audioFolder, track.fileName)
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
            val approved = reviewStates.values.count { it == "approved" }
            val flagged = reviewStates.values.count { it == "needs_change" }
            Text("مراجعتك: $approved معتمد • $flagged يحتاج تعديل • ${adhkarAudioTracks.size - approved - flagged} لم تتم مراجعته", color = gold, fontSize = 12.sp)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("الكل", "لم تتم مراجعته", "معتمد", "يحتاج تعديل").forEach { filter ->
                    FilterChip(selected = reviewFilter == filter, onClick = { reviewFilter = filter }, label = { Text(filter) })
                }
            }
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(adhkarAudioTracks.filter { track ->
                    val state = reviewStates[track.id.toString()] ?: "pending"
                    when (reviewFilter) {
                        "لم تتم مراجعته" -> state == "pending"
                        "معتمد" -> state == "approved"
                        "يحتاج تعديل" -> state == "needs_change"
                        else -> true
                    }
                }, key = { it.id }) { track ->
                    val localFile = SharedAudioLibrary.localFile(context, track) ?: File(audioFolder, track.fileName)
                    val reviewState = reviewStates[track.id.toString()] ?: "pending"
                    Card(colors = CardDefaults.cardColors(containerColor = card), shape = RoundedCornerShape(16.dp)) {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text("التسجيل رقم ${track.id}", color = gold, fontSize = 11.sp)
                            Text(track.title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                            Text("حالة المراجعة: ${reviewLabel(reviewState)}", color = if (reviewState == "approved") Color(0xFF9BC6A4) else if (reviewState == "needs_change") Color(0xFFFFB4AB) else gold, fontSize = 12.sp)
                            Text(track.reciter, color = gold, fontSize = 13.sp)
                            Text(
                                when(track.category) { "الصباح" -> "قسم الصباح"; "المساء" -> "قسم المساء"; "النوم" -> "قسم النوم"; "الاستيقاظ" -> "قسم الاستيقاظ"; else -> "تسجيل عام" },
                                color = Color.LightGray, fontSize = 11.sp
                            )
                            Text(if (localFile.exists() && localFile.length() > 0) "محفوظ على الهاتف • يعمل دون إنترنت" else "متاح للتشغيل عبر الإنترنت والتنزيل", color = if (localFile.exists() && localFile.length() > 0) Color(0xFF9BC6A4) else Color.LightGray, fontSize = 11.sp)
                            OutlinedButton(onClick = {
                                editingTrack = track
                                editingTitle = track.title
                                editingReciter = track.reciter
                                editingCategory = track.category
                                editingTasbihVoice = track.tasbihVoice
                            }, modifier = Modifier.fillMaxWidth()) { Text("تعديل الاسم والقارئ والتصنيف أو استبدال التسجيل") }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = {
                                    val uri = SharedAudioLibrary.audioUri(context, track)
                                    Media3PlaybackService.start(context, uri, track.title + " - " + track.reciter, 1, context.getSharedPreferences("dhikri_settings", Context.MODE_PRIVATE).getInt("playback_volume", 80))
                                    message = if (localFile.exists()) "بدأ تشغيل النسخة المحفوظة" else "بدأ التشغيل عبر الإنترنت"
                                }) { Text("استماع ومراجعة") }
                                OutlinedButton(onClick = {
                                    val uri = SharedAudioLibrary.audioUri(context, track)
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
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedButton(onClick = { saveReview(track.id, "approved"); message = "تم اعتماد التسجيل ${track.id}" }, modifier = Modifier.weight(1f)) { Text("صحيح ومعتمد") }
                                OutlinedButton(onClick = { saveReview(track.id, "needs_change"); message = "التسجيل ${track.id} يحتاج تعديل" }, modifier = Modifier.weight(1f)) { Text("يحتاج تعديل") }
                                TextButton(onClick = { saveReview(track.id, "pending"); message = "أعيد إلى غير مُراجع" }) { Text("إلغاء") }
                            }
                        }
                    }
                }
            }
        }
        if (message.isNotBlank()) Text(message, color = Color(0xFF9BC6A4), fontSize = 12.sp)
        Text("اسمع كل تسجيل ثم اختر حالته. يمكنك إرسال رقم التسجيل وملاحظتك لي لتصحيح الاسم أو التصنيف أو استبداله. حالات المراجعة محفوظة على هاتفك.", color = Color.LightGray, fontSize = 10.sp)
        Text("المصدر: Makkah Live / Internet Archive. بيانات الاسم والقارئ الحالية أولية وليست تحققًا من محتوى الصوت.", color = Color.LightGray, fontSize = 10.sp)
    }
}
