package com.medhat.dhikri

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.Manifest
import android.content.pm.PackageManager
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.net.Uri
import java.io.File
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.AudioAttributes as Media3AudioAttributes
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import android.media.AudioManager
import android.media.ToneGenerator
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

private data class TasbihSession(val minute:Int,val count:Int)

private object TasbihPlan {
    private const val KEY="offline_tasbih_plan"
    private fun prefs(c:Context)=c.getSharedPreferences("dhikri_settings",Context.MODE_PRIVATE)
    fun read(c:Context):List<TasbihSession> {
        val a=runCatching { JSONArray(prefs(c).getString(KEY,"[]")) }.getOrNull()?:JSONArray()
        return (0 until a.length()).mapNotNull { i -> runCatching { a.getJSONObject(i).let { TasbihSession(it.getInt("minute"),it.getInt("count")) } }.getOrNull() }
    }
    fun create(c:Context,goal:Int,audioUri:String,audioName:String):List<TasbihSession> {
        fun clock(s:String):Int? { val p=s.split(":");if(p.size!=2)return null;val h=p[0].toIntOrNull()?:return null;val m=p[1].toIntOrNull()?:return null;return if(h in 0..23&&m in 0..59) h*60+m else null }
        val start=clock(prefs(c).getString("morning","07:00")?:"07:00")?:420
        var end=clock(prefs(c).getString("sleep","23:00")?:"23:00")?:1380
        if(end<=start)end=start+960
        val n=minOf(10,goal).coerceAtLeast(1)
        val sessions=(0 until n).map { i -> TasbihSession(start+(end-start)*(i+1)/(n+1),goal/n+if(i<goal%n)1 else 0) }
        val a=JSONArray();sessions.forEach { a.put(JSONObject().put("minute",it.minute).put("count",it.count)) }
        prefs(c).edit().putString(KEY,a.toString())
            .putString("tasbih_plan_audio_uri",audioUri)
            .putString("tasbih_plan_audio_name",audioName)
            .apply()
        sessions.forEachIndexed { i,s -> schedule(c,i,s) }
        return sessions
    }
    private fun schedule(c:Context,index:Int,s:TasbihSession) {
        val i=Intent(c,TasbihSessionReceiver::class.java).setAction("com.medhat.dhikri.TASBIH").putExtra("index",index).putExtra("count",s.count)
        val pi=PendingIntent.getBroadcast(c,71000+index,i,PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val at=Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY,s.minute/60);set(Calendar.MINUTE,s.minute%60);set(Calendar.SECOND,0);set(Calendar.MILLISECOND,0);if(timeInMillis<=System.currentTimeMillis())add(Calendar.DAY_OF_YEAR,1) }.timeInMillis
        val am=c.getSystemService(AlarmManager::class.java)
        if(Build.VERSION.SDK_INT>=31&&!am.canScheduleExactAlarms())am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,at,pi)
        else runCatching { am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,at,pi) }.onFailure { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,at,pi) }
    }
    fun nextDay(c:Context,index:Int,count:Int) {
        val s=read(c).getOrNull(index)?:return
        val i=Intent(c,TasbihSessionReceiver::class.java).setAction("com.medhat.dhikri.TASBIH").putExtra("index",index).putExtra("count",count)
        val pi=PendingIntent.getBroadcast(c,71000+index,i,PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val at=Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR,1);set(Calendar.HOUR_OF_DAY,s.minute/60);set(Calendar.MINUTE,s.minute%60);set(Calendar.SECOND,0);set(Calendar.MILLISECOND,0) }.timeInMillis
        val am=c.getSystemService(AlarmManager::class.java)
        if(Build.VERSION.SDK_INT>=31&&!am.canScheduleExactAlarms())am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,at,pi)
        else runCatching { am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,at,pi) }.onFailure { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,at,pi) }
    }
}

class TasbihSessionReceiver:BroadcastReceiver() {
    override fun onReceive(context:Context,intent:Intent) {
        if(intent.action!="com.medhat.dhikri.TASBIH")return
        val index=intent.getIntExtra("index",-1);val count=intent.getIntExtra("count",0)
        if(index<0||count<=0)return
        val nm=context.getSystemService(NotificationManager::class.java)
        if(Build.VERSION.SDK_INT>=26)nm.createNotificationChannel(NotificationChannel("tasbih_plan","ورد التسبيح",NotificationManager.IMPORTANCE_DEFAULT))
        val open=PendingIntent.getActivity(context,72000,Intent(context,MainActivity::class.java),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val b=if(Build.VERSION.SDK_INT>=26)android.app.Notification.Builder(context,"tasbih_plan") else android.app.Notification.Builder(context)
        nm.notify(72000+index,b.setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle("موعد ورد التسبيح")
            .setContentText("حان وقت إنجاز "+count+" تسبيحة من وردك اليومي").setContentIntent(open).setAutoCancel(true).build())
        val settings=context.getSharedPreferences("dhikri_settings",Context.MODE_PRIVATE)
        val voiceUri=settings.getString("tasbih_plan_audio_uri","").orEmpty()
        val voiceName=settings.getString("tasbih_plan_audio_name","تسجيل الذكر").orEmpty()
        if(voiceUri.isNotBlank()) {
            runCatching { Media3PlaybackService.start(context,voiceUri,"ورد التسبيح • "+voiceName,1,settings.getInt("playback_volume",80)) }
        }
        TasbihPlan.nextDay(context,index,count)
    }
}

private fun normalizeTasbihDigits(s:String):String {
    val a="٠١٢٣٤٥٦٧٨٩";val b="۰۱۲۳۴۵۶۷۸۹"
    return s.map { ch -> when { ch in a -> ('0'.code+a.indexOf(ch)).toChar();ch in b -> ('0'.code+b.indexOf(ch)).toChar();else -> ch } }.joinToString("")
}

@Composable
internal fun OfflineAssistantScreen(modifier:Modifier=Modifier) {
    val context=androidx.compose.ui.platform.LocalContext.current
    var command by remember { mutableStateOf("عايز كل يوم 100 تسبيحة على مدار اليوم") }
    var goal by remember { mutableIntStateOf(100) }
    var sessions by remember { mutableStateOf(TasbihPlan.read(context)) }
    var result by remember { mutableStateOf("") }
    var selectedVoiceUri by remember { mutableStateOf(context.getSharedPreferences("dhikri_settings",Context.MODE_PRIVATE).getString("tasbih_plan_audio_uri","").orEmpty()) }
    var selectedVoiceName by remember { mutableStateOf(context.getSharedPreferences("dhikri_settings",Context.MODE_PRIVATE).getString("tasbih_plan_audio_name","").orEmpty()) }
    var showVoicePicker by remember { mutableStateOf(false) }
    var recognizer by remember { mutableStateOf<SpeechRecognizer?>(null) }
    fun parseArabicGoal(raw: String): Int? {
        val normalized = normalizeTasbihDigits(raw)
            .lowercase()
            .replace("أ", "ا").replace("إ", "ا").replace("آ", "ا")
            .replace("ة", "ه").replace("ى", "ي")
            .replace(Regex("[،,.!?؟:؛]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        Regex("\\d{1,5}").find(normalized)?.value?.toIntOrNull()?.let { return it }

        val words = mapOf(
            "الف" to 1000, "واحد" to 1, "واحده" to 1, "واحده" to 1,
            "اثنين" to 2, "اتنين" to 2, "اثنان" to 2, "اتنان" to 2,
            "ثلاثه" to 3, "تلاته" to 3, "اربعه" to 4, "اربعه" to 4,
            "خمسه" to 5, "سته" to 6, "سبعه" to 7, "تمانيه" to 8, "ثمانيه" to 8, "تسعه" to 9,
            "عشره" to 10, "حداشر" to 11, "احد عشر" to 11, "اتناشر" to 12, "اثنا عشر" to 12,
            "تلتاشر" to 13, "ثلاثه عشر" to 13, "اربعتاشر" to 14, "خمستاشر" to 15,
            "عشرين" to 20, "عشرون" to 20, "تلاتين" to 30, "ثلاثين" to 30, "ثلاثون" to 30,
            "اربعين" to 40, "اربعون" to 40, "خمسين" to 50, "خمسون" to 50,
            "ستين" to 60, "ستون" to 60, "سبعين" to 70, "سبعون" to 70,
            "تمانين" to 80, "ثمانين" to 80, "ثمانون" to 80, "تسعين" to 90, "تسعون" to 90,
            "ميه" to 100, "مئه" to 100, "مائه" to 100, "مائه" to 100, "مئتين" to 200,
            "ميتين" to 200, "ثلاثميه" to 300, "تلتميه" to 300, "اربعمئه" to 400,
            "اربعمائه" to 400, "خمسمئه" to 500, "خمسمائه" to 500,
            "ستمئه" to 600, "سبعمئه" to 700, "ثمانمئه" to 800, "تسعمئه" to 900
        )
        val tokens = normalized.split(" ").filter { it.isNotBlank() && it !in setOf("و", "كل", "يوم", "يوميا", "عايز", "عاوزه", "اعمل", "اعمللي", "محتاج", "محتاجه", "عدد", "مره", "مرات", "تسبيحه", "تسبيحات", "تسبيح", "ذكر", "اذكار", "ورد", "على", "مدار", "اليوم") }
        var total = 0
        var pending = 0
        for (token in tokens) {
            val value = words[token] ?: continue
            if (value == 1000) {
                total += (pending.coerceAtLeast(1)) * 1000
                pending = 0
            } else if (value >= 100) {
                total += pending * value
                pending = 0
            } else {
                pending += value
            }
        }
        val parsed = total + pending
        return parsed.takeIf { it in 1..10000 }
    }

    fun executeCommand(raw: String) {
        val s = raw.trim()
        val normalized = s.lowercase()
            .replace("أ", "ا").replace("إ", "ا").replace("آ", "ا")
            .replace("ة", "ه").replace("ى", "ي")
        val isDhikrRequest = listOf(
            "تسبيح", "تسبيحه", "تسبيحات", "سبحه", "ورد", "ذكر", "اذكار",
            "استغفار", "استغفر", "صلاه على النبي", "الصلاه على النبي",
            "سبحان الله", "الحمد لله", "الله اكبر", "لا اله الا الله"
        ).any { normalized.contains(it) }
        val parsed = parseArabicGoal(s)
        if (!isDhikrRequest) {
            result = "أنا مساعد الورد والتسبيح. أقدر أجهز لك جدولًا يوميًا للذكر. مثال: عايز 100 تسبيحة يوميًا، أو 200 استغفار على مدار اليوم."
        } else if (parsed == null) {
            result = "فهمت أنك تريد وردًا للذكر، لكن لم أحدد العدد. اكتب أو قل عددًا من 1 إلى 10000، مثل: 100 استغفار يوميًا."
        } else {
            goal = parsed
            sessions = TasbihPlan.create(context, goal, selectedVoiceUri, selectedVoiceName)
            result = "تم تنفيذ طلبك: توزيع $goal ذكرًا على ${sessions.size} جلسات يومية، وحفظ المواعيد من وقت الاستيقاظ إلى وقت النوم."
        }
    }

    fun startArabicRecognition() {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            result = "خدمة التعرف على الكلام غير متاحة على الهاتف. فعّل أو حدّث خدمة Google للتعرف على الكلام من إعدادات الهاتف."
            return
        }
        runCatching {
            recognizer?.cancel()
            recognizer?.destroy()
            val sr = if (Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) {
                SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
            } else {
                SpeechRecognizer.createSpeechRecognizer(context)
            }
            recognizer = sr
            sr.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: android.os.Bundle?) { result = "اتكلم الآن..." }
                override fun onBeginningOfSpeech() { result = "أسمعك..." }
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() { result = "جاري تحويل كلامك إلى نص..." }
                override fun onError(error: Int) {
                    result = when (error) {
                        SpeechRecognizer.ERROR_AUDIO -> "تعذر الوصول إلى الميكروفون. تأكد أن تطبيقًا آخر لا يستخدمه."
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "إذن الميكروفون غير ممنوح. اسمح للتطبيق باستخدام الميكروفون من إعدادات الهاتف."
                        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "خدمة التعرف على الكلام لم تستجب. تحقق من الإنترنت أو حدّث حزمة اللغة العربية."
                        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "لم ألتقط كلامًا واضحًا. اضغط تحدث وقل الطلب بجملة قصيرة."
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "خدمة الصوت مشغولة. انتظر لحظة ثم حاول مرة أخرى."
                        else -> "تعذر التعرف على الكلام (رمز الخطأ $error)."
                    }
                }
                override fun onResults(results: android.os.Bundle?) {
                    val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    if (!spoken.isNullOrBlank()) {
                        command = spoken
                        executeCommand(spoken)
                    } else result = "لم يتم التقاط كلام واضح. حاول مرة أخرى."
                }
                override fun onPartialResults(partialResults: android.os.Bundle?) {}
                override fun onEvent(eventType: Int, params: android.os.Bundle?) {}
            })
            val speechIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar-EG")
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "ar-EG")
                .putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, false)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            sr.startListening(speechIntent)
        }.onFailure {
            result = "تعذر بدء الميكروفون: ${it.message ?: it.javaClass.simpleName}"
        }
    }
    val micPermission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if(granted) startArabicRecognition() else result="لم يتم السماح باستخدام الميكروفون."
    }
    DisposableEffect(Unit) { onDispose { recognizer?.destroy() } }
    if (showVoicePicker) {
        val voices = SharedAudioLibrary.tasbihTracks(context)
        AlertDialog(
            onDismissRequest = { showVoicePicker = false },
            title = { Text("صوت ورد التسبيح") },
            text = {
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    if (voices.isEmpty()) Text("لا توجد تسجيلات ذكر مفرد. أضف تسجيلًا قصيرًا واعتمده من مكتبة الأذكار أولًا.", color = Color.White)
                    voices.forEach { track ->
                        TextButton(onClick = {
                            selectedVoiceUri = SharedAudioLibrary.audioUri(context,track)
                            selectedVoiceName = track.title+" - "+track.reciter
                            showVoicePicker = false
                        },modifier=Modifier.fillMaxWidth()) {
                            Column(Modifier.fillMaxWidth()) {
                                Text(track.title,color=Color.White)
                                Text(track.reciter,color=Color(0xFFD8B66B),fontSize=11.sp)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick={showVoicePicker=false}) { Text("إغلاق") } }
        )
    }
    Column(modifier.fillMaxSize().padding(14.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Text("مساعد الورد الذكي",fontSize=25.sp,fontWeight=FontWeight.Bold,color=Color(0xFFFFD98B))
        Text("اكتب أو قل طلبك بالعربية لإنشاء ورد تسبيح يومي موزع بين وقت الاستيقاظ والنوم. تُفهم الأعداد بالأرقام أو بالكلمات.",color=Color.White)
        OutlinedTextField(command,{command=it},modifier=Modifier.fillMaxWidth(),minLines=2,label={Text("اكتب طلبك بالعربي")})
        OutlinedButton(onClick={
            if(context.checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED) startArabicRecognition()
            else micPermission.launch(Manifest.permission.RECORD_AUDIO)
        },modifier=Modifier.fillMaxWidth()){Text("🎙 تحدث بالعربية")}
        OutlinedButton(onClick={showVoicePicker=true},modifier=Modifier.fillMaxWidth()) {
            Text(if(selectedVoiceName.isBlank()) "اختيار صوت مفرد من المكتبة المشتركة" else "صوت الورد: "+selectedVoiceName)
        }
        Button(onClick={executeCommand(command)},modifier=Modifier.fillMaxWidth()){Text("تنفيذ الأمر وإنشاء الجدول")}
        if(result.isNotBlank())Text(result,color=Color(0xFF9BC6A4))
        if(sessions.isNotEmpty())Card(colors=CardDefaults.cardColors(containerColor=Color(0xFF17352B))) {
            Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                Text("جدول الورد اليومي",fontSize=19.sp,color=Color(0xFFFFD98B),fontWeight=FontWeight.Bold)
                Text("الهدف: "+goal+" تسبيحة",color=Color.White)
                sessions.forEachIndexed { index,s ->
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                        Text("الجلسة "+(index+1)+" · "+("%02d:%02d".format(s.minute/60,s.minute%60)),color=Color.White)
                        Text(s.count.toString()+" تسبيحة",color=Color(0xFFFFD98B),fontWeight=FontWeight.Bold)
                    }
                }
                Text("تظهر إشعارات في المواعيد. أوقات التوزيع تتبع إعدادات الاستيقاظ والنوم.",color=Color.LightGray,fontSize=12.sp)
            }
        }
    }
}

@Composable
internal fun TasbihScreen(modifier:Modifier=Modifier) {
    val context=androidx.compose.ui.platform.LocalContext.current
    val prefs=context.getSharedPreferences("dhikri_settings",Context.MODE_PRIVATE)
    var count by remember { mutableIntStateOf(prefs.getInt("tasbih_count",0).coerceAtLeast(0)) }
    var target by remember { mutableIntStateOf(prefs.getInt("tasbih_target",33).coerceIn(1,10000)) }
    var targetDraft by remember { mutableStateOf(prefs.getInt("tasbih_target",33).toString()) }
    val initialPhrase=prefs.getString("tasbih_phrase","سُبْحَانَ اللَّهِ")?:"سُبْحَانَ اللَّهِ"
    var phrase by remember { mutableStateOf(initialPhrase) }
    var customPhrase by remember { mutableStateOf("") }
    var voiceUri by remember { mutableStateOf(prefs.getString("tasbih_voice_uri_"+initialPhrase.hashCode(),"")?:"") }
    var voiceName by remember { mutableStateOf(prefs.getString("tasbih_voice_name_"+initialPhrase.hashCode(),"")?:"") }
    var speechEnabled by remember { mutableStateOf(prefs.getBoolean("tasbih_speech_enabled",true)) }
    var tapEnabled by remember { mutableStateOf(prefs.getBoolean("tasbih_tap_enabled",true)) }
    var successEnabled by remember { mutableStateOf(prefs.getBoolean("tasbih_success_enabled",true)) }
    var voicePlayer by remember { mutableStateOf<ExoPlayer?>(null) }
    var tapTone by remember { mutableStateOf<ToneGenerator?>(null) }
    var successTone by remember { mutableStateOf<ToneGenerator?>(null) }
    var audioMessage by remember { mutableStateOf("") }
    var showSharedAudioPicker by remember { mutableStateOf(false) }
    val voicePicker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri:Uri? ->
        if(uri!=null) {
            runCatching {
                val folder=File(context.filesDir,"tasbih_voice").apply { mkdirs() }
                val rawName=runCatching { context.contentResolver.query(uri,null,null,null,null)?.use { cursor -> if(cursor.moveToFirst()) cursor.getString(cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME).coerceAtLeast(0)) else null } }.getOrNull()?.takeIf { it.isNotBlank() } ?: "dhikr_audio"
                val safeName=rawName.replace(Regex("[^A-Za-z0-9._-]"),"_")
                val file=File(folder,System.currentTimeMillis().toString()+"_"+safeName)
                context.contentResolver.openInputStream(uri)?.use { input -> file.outputStream().use { output -> input.copyTo(output) } } ?: error("تعذر قراءة التسجيل")
                voiceUri=Uri.fromFile(file).toString()
                voiceName=rawName
                prefs.edit().putString("tasbih_voice_uri_"+phrase.hashCode(),voiceUri).putString("tasbih_voice_name_"+phrase.hashCode(),voiceName).apply()
                audioMessage="تم حفظ تسجيل الذكر داخل التطبيق، وسيعمل دون إنترنت."
            }.onFailure { audioMessage="تعذر حفظ التسجيل: "+it.message }
        }
    }
    DisposableEffect(context) {
        var createdPlayer: ExoPlayer? = null
        runCatching {
            ExoPlayer.Builder(context.applicationContext).build().also { player ->
                player.setAudioAttributes(
                    Media3AudioAttributes.Builder()
                        .setUsage(C.USAGE_ASSISTANCE_ACCESSIBILITY)
                        .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
                        .build(),
                    true
                )
                createdPlayer = player
                voicePlayer = player
            }
        }.onFailure {
            voicePlayer = null
            audioMessage = "تعذر تهيئة مشغل صوت السبحة على هذا الجهاز. يمكنك استخدام العداد دون الصوت."
        }
        tapTone=runCatching { ToneGenerator(AudioManager.STREAM_MUSIC,28) }.getOrNull()
        successTone=runCatching { ToneGenerator(AudioManager.STREAM_MUSIC,65) }.getOrNull()
        onDispose {
            runCatching { createdPlayer?.release() }
            voicePlayer=null
            runCatching { tapTone?.release() }
            tapTone=null
            runCatching { successTone?.release() }
            successTone=null
        }
    }
    if (showSharedAudioPicker) {
        val sharedTracks = SharedAudioLibrary.tasbihTracks(context)
        AlertDialog(
            onDismissRequest = { showSharedAudioPicker = false },
            title = { Text("مكتبة التسجيلات المشتركة") },
            text = {
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (sharedTracks.isEmpty()) {
                        Text("لا توجد تسجيلات ذكر مفرد معتمدة للسبحة بعد. افتح المزيد ← مكتبة الأذكار ← التسجيلات، وعدّل تسجيلًا قصيرًا مناسبًا ثم فعّل خيار «تسجيل ذكر مفرد للسبحة». لا تستخدم تسجيلات الصباح أو المساء الطويلة هنا.", color = Color.White)
                    }
                    sharedTracks.forEach { track ->
                        TextButton(
                            onClick = {
                                voiceUri = SharedAudioLibrary.audioUri(context, track)
                                voiceName = track.title + " - " + track.reciter
                                prefs.edit()
                                    .putString("tasbih_voice_uri_" + phrase.hashCode(), voiceUri)
                                    .putString("tasbih_voice_name_" + phrase.hashCode(), voiceName)
                                    .apply()
                                showSharedAudioPicker = false
                                audioMessage = "تم ربط السبحة بالتسجيل المشترك؛ أي تعديل عليه من مكتبة الأذكار سيظهر عند اختياره مجددًا."
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.fillMaxWidth()) {
                                Text(track.title, color = Color.White)
                                Text(track.category + " • " + track.reciter, color = Color(0xFFD8B66B), fontSize = 11.sp)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showSharedAudioPicker = false }) { Text("إغلاق") } }
        )
    }

    val choices=listOf(
        "سُبْحَانَ اللَّهِ",
        "الْحَمْدُ لِلَّهِ",
        "اللَّهُ أَكْبَرُ",
        "أَسْتَغْفِرُ اللَّهَ",
        "لَا إِلَهَ إِلَّا اللَّهُ",
        "لَا حَوْلَ وَلَا قُوَّةَ إِلَّا بِاللَّهِ",
        "اللَّهُمَّ صَلِّ وَسَلِّمْ عَلَى نَبِيِّنَا مُحَمَّدٍ"
    )
    val roundProgress=tasbihProgress(count,target)
    val roundCount=if(count>0 && count%target==0) target else count%target
    Column(modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF100D08),Color(0xFF211A0D),Color(0xFF0B0B09)))).verticalScroll(rememberScrollState()).padding(14.dp),
        horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Text("السُّبْحَة",fontSize=25.sp,fontWeight=FontWeight.Bold,color=Color(0xFFF1D18A))
        Text(phrase,fontSize=18.sp,color=Color(0xFFFFE8B5),textAlign=TextAlign.Center)
        Text("$count / $target",fontSize=34.sp,fontWeight=FontWeight.Bold,color=Color.White)
        LinearProgressIndicator(progress={roundProgress},modifier=Modifier.fillMaxWidth(),color=Color(0xFFD8B66B),trackColor=Color(0xFF51452C))
        if(count>0 && count%target==0) {
            Text("اكتمل الهدف! أحسنت.",color=Color(0xFF9BC6A4),fontWeight=FontWeight.Bold)
        } else {
            Text("الجولة الحالية: $roundCount من $target",color=Color(0xFFD8B66B),fontSize=12.sp)
        }
        Box(Modifier.fillMaxWidth().height(220.dp),contentAlignment=Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val c=Offset(size.width/2,size.height/2);val r=size.minDimension*.34f
                for(i in 0 until 17) {
                    val a=Math.PI*2*i/17-Math.PI/2
                    val x=c.x+(kotlin.math.cos(a)*r).toFloat();val y=c.y+(kotlin.math.sin(a)*r).toFloat()
                    drawCircle(Brush.radialGradient(listOf(Color(0xFF91AFFF),Color(0xFF173B91),Color(0xFF07143E)),center=Offset(x-4,y-4),radius=23.dp.toPx()),17.dp.toPx(),Offset(x,y))
                    drawCircle(Color(0xFFB9C9FF).copy(alpha=.65f),2.dp.toPx(),Offset(x-5.dp.toPx(),y-6.dp.toPx()))
                }
            }
            Box(Modifier.size(148.dp).shadow(18.dp,CircleShape).background(Brush.radialGradient(listOf(Color(0xFF4C70D2),Color(0xFF102B75),Color(0xFF07133A))),CircleShape)
                .clickable {
                    count++
                    prefs.edit().putInt("tasbih_count",count).apply()
                    if(tapEnabled) tapTone?.startTone(ToneGenerator.TONE_PROP_BEEP,45)
                    if(speechEnabled && voiceUri.isNotBlank()) {
                        voicePlayer?.let { player ->
                            runCatching {
                                player.setMediaItem(MediaItem.fromUri(SharedAudioLibrary.resolveUri(context,voiceUri)))
                                player.prepare()
                                player.play()
                            }.onFailure { audioMessage = "تعذر تشغيل تسجيل الذكر: ${it.message ?: "خطأ صوتي"}" }
                        }
                    }
                    if(isTasbihTargetReached(count,target) && successEnabled) {
                        successTone?.startTone(ToneGenerator.TONE_PROP_ACK,420)
                    }
                },contentAlignment=Alignment.Center) {
                Column(horizontalAlignment=Alignment.CenterHorizontally) {
                    Text(count.toString(),fontSize=39.sp,fontWeight=FontWeight.Bold,color=Color.White)
                    Text("اضغط للتسبيح",fontSize=12.sp,color=Color(0xFFFFE8B5))
                }
            }
        }
        Text("الهدف في الجولة",color=Color(0xFFD8B66B))
        Row(horizontalArrangement=Arrangement.spacedBy(5.dp)) {
            listOf(33,100,500,1000).forEach { n ->
                FilterChip(selected=target==n,onClick={target=n;targetDraft=n.toString();prefs.edit().putInt("tasbih_target",n).apply()},label={Text(n.toString())})
            }
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically) {
            OutlinedTextField(targetDraft,{targetDraft=it.filter(Char::isDigit).take(5)},modifier=Modifier.weight(1f),singleLine=true,label={Text("هدف مخصص (1–10000)")})
            Button(onClick={
                val value=targetDraft.toIntOrNull()
                if(value!=null && value in 1..10000) { target=value;prefs.edit().putInt("tasbih_target",value).apply();audioMessage="تم تحديث الهدف." }
                else audioMessage="الهدف يجب أن يكون من 1 إلى 10000."
            }) { Text("تعيين") }
        }
        Text("اختر الذكر",color=Color(0xFFD8B66B))
        Column(Modifier.fillMaxWidth().heightIn(max=190.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(2.dp)) {
            choices.forEach { item ->
                TextButton(onClick={phrase=item;voiceUri=prefs.getString("tasbih_voice_uri_"+item.hashCode(),"")?:"";voiceName=prefs.getString("tasbih_voice_name_"+item.hashCode(),"")?:"";prefs.edit().putString("tasbih_phrase",item).apply()},modifier=Modifier.fillMaxWidth()) {
                    Text((if(phrase==item)"✓  " else "")+item,color=if(phrase==item)Color(0xFFFFD98B) else Color.White)
                }
            }
        }
        OutlinedTextField(customPhrase,{customPhrase=it},modifier=Modifier.fillMaxWidth(),singleLine=true,label={Text("أضف ذكرًا مخصصًا")})
        OutlinedButton(onClick={
            val value=customPhrase.trim()
            if(value.isNotBlank()) { phrase=value;voiceUri=prefs.getString("tasbih_voice_uri_"+value.hashCode(),"")?:"";voiceName=prefs.getString("tasbih_voice_name_"+value.hashCode(),"")?:"";prefs.edit().putString("tasbih_phrase",value).apply();customPhrase="";audioMessage="تم حفظ الذكر المخصص." }
        },modifier=Modifier.fillMaxWidth()) { Text("استخدام الذكر المخصص") }
        Card(colors=CardDefaults.cardColors(containerColor=Color(0xFF17352B)),modifier=Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                Text("الصوت",color=Color(0xFFFFD98B),fontWeight=FontWeight.Bold,fontSize=17.sp)
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
                    Text("تشغيل التسجيل مع كل ضغطة",color=Color.White)
                    Switch(checked=speechEnabled,onCheckedChange={speechEnabled=it;prefs.edit().putBoolean("tasbih_speech_enabled",it).apply()})
                }
                Text(if(voiceUri.isBlank())"لا يوجد تسجيل محدد لهذا الذكر" else "التسجيل المختار: $voiceName",color=Color(0xFFD8B66B),fontSize=12.sp)
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    Button(onClick={voicePicker.launch(arrayOf("audio/*"))},modifier=Modifier.weight(1f)){Text("اختيار صوت قارئ")}
                    OutlinedButton(onClick={
                        voiceUri="";voiceName=""
                        prefs.edit().remove("tasbih_voice_uri_"+phrase.hashCode()).remove("tasbih_voice_name_"+phrase.hashCode()).apply()
                        audioMessage="تم إلغاء التسجيل لهذا الذكر."
                    }) { Text("إلغاء التسجيل") }
                }
                OutlinedButton(onClick = { showSharedAudioPicker = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("اختيار تسجيل من مكتبة الأذكار المشتركة")
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
                    Text("صوت سبحة هادئ مع كل ضغطة",color=Color.White)
                    Switch(checked=tapEnabled,onCheckedChange={tapEnabled=it;prefs.edit().putBoolean("tasbih_tap_enabled",it).apply()})
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
                    Text("صوت نجاح عند اكتمال الهدف",color=Color.White)
                    Switch(checked=successEnabled,onCheckedChange={successEnabled=it;prefs.edit().putBoolean("tasbih_success_enabled",it).apply()})
                }
                OutlinedButton(onClick={
                    if(voiceUri.isNotBlank()) {
                        voicePlayer?.let { player ->
                            player.stop()
                            player.clearMediaItems()
                            player.setMediaItem(MediaItem.fromUri(SharedAudioLibrary.resolveUri(context,voiceUri)))
                            player.prepare()
                            player.play()
                        }
                    } else audioMessage="اختر تسجيلًا صوتيًا لهذا الذكر أولًا."
                },modifier=Modifier.fillMaxWidth()) { Text("تجربة التسجيل") }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick={tapTone?.startTone(ToneGenerator.TONE_PROP_BEEP,45)},modifier=Modifier.weight(1f)) { Text("تجربة صوت الضغطة") }
                    OutlinedButton(onClick={successTone?.startTone(ToneGenerator.TONE_PROP_ACK,420)},modifier=Modifier.weight(1f)) { Text("تجربة النجاح") }
                }
                if(audioMessage.isNotBlank()) Text(audioMessage,color=Color(0xFF9BC6A4),fontSize=12.sp)
            }
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly) {
            OutlinedButton(onClick={count=0;prefs.edit().putInt("tasbih_count",0).apply()}){Text("تصفير العداد")}
            OutlinedButton(onClick={count=0;prefs.edit().putInt("tasbih_count",0).apply()}){Text("جولة جديدة")}
        }
    }
}
