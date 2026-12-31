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
import android.speech.tts.TextToSpeech
import android.media.AudioManager
import android.media.ToneGenerator
import java.util.Locale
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
    fun create(c:Context,goal:Int):List<TasbihSession> {
        fun clock(s:String):Int? { val p=s.split(":");if(p.size!=2)return null;val h=p[0].toIntOrNull()?:return null;val m=p[1].toIntOrNull()?:return null;return if(h in 0..23&&m in 0..59) h*60+m else null }
        val start=clock(prefs(c).getString("morning","07:00")?:"07:00")?:420
        var end=clock(prefs(c).getString("sleep","23:00")?:"23:00")?:1380
        if(end<=start)end=start+960
        val n=minOf(10,goal).coerceAtLeast(1)
        val sessions=(0 until n).map { i -> TasbihSession(start+(end-start)*(i+1)/(n+1),goal/n+if(i<goal%n)1 else 0) }
        val a=JSONArray();sessions.forEach { a.put(JSONObject().put("minute",it.minute).put("count",it.count)) }
        prefs(c).edit().putString(KEY,a.toString()).apply()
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
    var recognizer by remember { mutableStateOf<SpeechRecognizer?>(null) }
    val micPermission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if(granted) {
            if(Build.VERSION.SDK_INT>=31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) {
                val sr=SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
                recognizer=sr
                sr.setRecognitionListener(object:RecognitionListener {
                    override fun onReadyForSpeech(params:android.os.Bundle?) { result="اتكلم الآن..." }
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB:Float) {}
                    override fun onBufferReceived(buffer:ByteArray?) {}
                    override fun onEndOfSpeech() {}
                    override fun onError(error:Int) { result="تعذر فهم الكلام. جرّب الكتابة أو أعد المحاولة." }
                    override fun onResults(results:android.os.Bundle?) {
                        val spoken=results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                        if(!spoken.isNullOrBlank()) { command=spoken;result="تم تحويل كلامك إلى نص. اضغط تحليل الطلب." }
                    }
                    override fun onPartialResults(partialResults:android.os.Bundle?) {}
                    override fun onEvent(eventType:Int,params:android.os.Bundle?) {}
                })
                val speechIntent=Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE,"ar-EG")
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE,true)
                sr.startListening(speechIntent)
            } else result="التعرف الصوتي المحلي غير متاح على هذا الجهاز؛ استخدم الكتابة دون إنترنت."
        } else result="لم يتم السماح باستخدام الميكروفون."
    }
    DisposableEffect(Unit) { onDispose { recognizer?.destroy() } }
    Column(modifier.fillMaxSize().padding(14.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Text("المساعد الذكي",fontSize=25.sp,fontWeight=FontWeight.Bold,color=Color(0xFFFFD98B))
        Text("مساعد محلي يعمل دون إنترنت لإنشاء جدول ورد التسبيح.",color=Color.White)
        OutlinedTextField(command,{command=it},modifier=Modifier.fillMaxWidth(),minLines=2,label={Text("اكتب طلبك بالعربي")})
        OutlinedButton(onClick={
            if(context.checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED) {
                if(Build.VERSION.SDK_INT>=31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) {
                    val sr=SpeechRecognizer.createOnDeviceSpeechRecognizer(context);recognizer?.destroy();recognizer=sr
                    sr.setRecognitionListener(object:RecognitionListener {
                        override fun onReadyForSpeech(params:android.os.Bundle?) { result="اتكلم الآن..." }
                        override fun onBeginningOfSpeech() {}
                        override fun onRmsChanged(rmsdB:Float) {}
                        override fun onBufferReceived(buffer:ByteArray?) {}
                        override fun onEndOfSpeech() {}
                        override fun onError(error:Int) { result="تعذر فهم الكلام. جرّب مرة أخرى." }
                        override fun onResults(results:android.os.Bundle?) { results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let { command=it;result="تم تحويل كلامك إلى نص. اضغط تحليل الطلب." } }
                        override fun onPartialResults(partialResults:android.os.Bundle?) {}
                        override fun onEvent(eventType:Int,params:android.os.Bundle?) {}
                    })
                    sr.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE,"ar-EG").putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM).putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE,true))
                } else result="التعرف الصوتي المحلي غير متاح على هذا الجهاز."
            } else micPermission.launch(Manifest.permission.RECORD_AUDIO)
        },modifier=Modifier.fillMaxWidth()){Text("🎙 تحدث بالعربية (دون إنترنت إذا كان مدعومًا)")}
        Button(onClick={
            val s=normalizeTasbihDigits(command)
            val number=Regex("\\d+").find(s)?.value?.toIntOrNull()
            val parsed=number?:when { s.contains("مائة")||s.contains("مية")->100;s.contains("ألف")->1000;else->null }
            if(parsed==null||parsed !in 1..10000)result="اكتب عددًا واضحًا من 1 إلى 10000، مثل 100 تسبيحة."
            else { goal=parsed;sessions=TasbihPlan.create(context,goal);result="تم توزيع "+goal+" تسبيحة على "+sessions.size+" جلسات يومية وحفظ المواعيد." }
        },modifier=Modifier.fillMaxWidth()){Text("حلّل الطلب وأنشئ الجدول")}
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
    var count by remember { mutableIntStateOf(prefs.getInt("tasbih_count",0)) }
    var target by remember { mutableIntStateOf(prefs.getInt("tasbih_target",33)) }
    var phrase by remember { mutableStateOf(prefs.getString("tasbih_phrase","سُبْحَانَ اللَّهِ")?:"سُبْحَانَ اللَّهِ") }
    var spokenDhikr by remember { mutableStateOf<TextToSpeech?>(null) }
    var tapTone by remember { mutableStateOf<ToneGenerator?>(null) }
    DisposableEffect(context) {
        val engine = TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val languageResult = spokenDhikr?.setLanguage(Locale("ar"))
                if (languageResult == TextToSpeech.LANG_MISSING_DATA || languageResult == TextToSpeech.LANG_NOT_SUPPORTED) {
                    spokenDhikr?.setLanguage(Locale.getDefault())
                }
            }
        }
        spokenDhikr = engine
        tapTone = runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, 28) }.getOrNull()
        onDispose {
            spokenDhikr?.stop()
            spokenDhikr?.shutdown()
            spokenDhikr = null
            tapTone?.release()
            tapTone = null
        }
    }
    val choices=listOf("سُبْحَانَ اللَّهِ","الْحَمْدُ لِلَّهِ","اللَّهُ أَكْبَرُ","أَسْتَغْفِرُ اللَّهَ","اللَّهُمَّ صَلِّ وَسَلِّمْ عَلَى نَبِيِّنَا مُحَمَّدٍ")
    Column(modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF100D08),Color(0xFF211A0D),Color(0xFF0B0B09)))).padding(14.dp),
        horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Text("السُّبْحَة",fontSize=25.sp,fontWeight=FontWeight.Bold,color=Color(0xFFF1D18A))
        Text(phrase,fontSize=18.sp,color=Color(0xFFFFE8B5),textAlign=TextAlign.Center)
        Text(count.toString()+" / "+target,fontSize=34.sp,fontWeight=FontWeight.Bold,color=Color.White)
        LinearProgressIndicator(progress={ (count%target).toFloat()/target },modifier=Modifier.fillMaxWidth(),color=Color(0xFFD8B66B),trackColor=Color(0xFF51452C))
        Box(Modifier.fillMaxWidth().weight(1f),contentAlignment=Alignment.Center) {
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
                    tapTone?.startTone(ToneGenerator.TONE_PROP_BEEP, 45)
                    spokenDhikr?.speak(phrase, TextToSpeech.QUEUE_FLUSH, null, "tasbih_dhikr")
                    if (count % target == 0) {
                        tapTone?.startTone(ToneGenerator.TONE_PROP_ACK, 420)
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
            listOf(33,100,500,1000).forEach { n -> FilterChip(selected=target==n,onClick={target=n;prefs.edit().putInt("tasbih_target",n).apply()},label={Text(n.toString())}) }
        }
        Text("اختر الذكر",color=Color(0xFFD8B66B))
        Column(
            Modifier.fillMaxWidth()
                .heightIn(max=190.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement=Arrangement.spacedBy(2.dp)
        ) {
            choices.forEach { item ->
                TextButton(
                    onClick={phrase=item;prefs.edit().putString("tasbih_phrase",item).apply()},
                    modifier=Modifier.fillMaxWidth()
                ) {
                    Text((if(phrase==item)"✓  " else "")+item,color=if(phrase==item)Color(0xFFFFD98B) else Color.White)
                }
            }
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly) {
            OutlinedButton(onClick={count=0;prefs.edit().putInt("tasbih_count",0).apply()}){Text("تصفير العداد")}
            OutlinedButton(onClick={count=0;prefs.edit().putInt("tasbih_count",0).apply()}){Text("جولة جديدة")}
        }
    }
}
