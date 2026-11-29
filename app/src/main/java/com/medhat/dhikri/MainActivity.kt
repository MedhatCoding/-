package com.medhat.dhikri

import android.app.*
import android.content.*
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.IBinder
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

private const val PREFS="dhikri_settings"
data class Reminder(val id:Int,val text:String,val minutes:Int,val audio:String)
private fun prefs(c:Context)=c.getSharedPreferences(PREFS,Context.MODE_PRIVATE)
private fun readReminders(c:Context):List<Reminder> {
    val a=runCatching { JSONArray(prefs(c).getString("reminders","[]")) }.getOrNull() ?: JSONArray()
    return (0 until a.length()).mapNotNull { i -> runCatching { a.getJSONObject(i).let { Reminder(it.getInt("id"),it.getString("text"),it.getInt("minutes"),it.optString("audio","")) } }.getOrNull() }
}
private fun saveReminders(c:Context,list:List<Reminder>) {
    val a=JSONArray()
    list.forEach { a.put(JSONObject().put("id",it.id).put("text",it.text).put("minutes",it.minutes).put("audio",it.audio)) }
    prefs(c).edit().putString("reminders",a.toString()).apply()
    ReminderScheduler.reschedule(c,list)
}
private fun parseTime(v:String):Pair<Int,Int>? {
    val p=v.split(":"); if(p.size!=2)return null
    val h=p[0].toIntOrNull()?:return null; val m=p[1].toIntOrNull()?:return null
    return if(h in 0..23 && m in 0..59) h to m else null
}
private fun makeAlarmIntent(c:Context,action:String)=Intent(c,ReminderReceiver::class.java).setAction(action)
private object ReminderScheduler {
    fun schedule(c:Context,request:Int,action:String,hour:Int,minute:Int) {
        val now=Calendar.getInstance()
        val at=Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY,hour);set(Calendar.MINUTE,minute);set(Calendar.SECOND,0);set(Calendar.MILLISECOND,0);if(timeInMillis<=now.timeInMillis)add(Calendar.DAY_OF_YEAR,1) }
        val pi=PendingIntent.getBroadcast(c,request,makeAlarmIntent(c,action),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        c.getSystemService(AlarmManager::class.java).setInexactRepeating(AlarmManager.RTC_WAKEUP,at.timeInMillis,AlarmManager.INTERVAL_DAY,pi)
    }
    fun reschedule(c:Context,list:List<Reminder>) {
        val am=c.getSystemService(AlarmManager::class.java)
        list.forEach { r ->
            val pi=PendingIntent.getBroadcast(c,r.id,makeAlarmIntent(c,"reminder").putExtra("text",r.text).putExtra("audio",r.audio),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            am.cancel(pi)
            if(prefs(c).getBoolean("active",true) && r.audio.isNotBlank())
                am.setInexactRepeating(AlarmManager.RTC_WAKEUP,System.currentTimeMillis()+r.minutes*60_000L,r.minutes*60_000L,pi)
        }
    }
}
class ReminderReceiver:BroadcastReceiver() {
    override fun onReceive(context:Context,intent:Intent) {
        when(intent.action) {
            "morning" -> { prefs(context).edit().putBoolean("active",true).apply(); ReminderScheduler.reschedule(context,readReminders(context)); scheduleDaily(context) }
            "sleep" -> { prefs(context).edit().putBoolean("active",false).apply(); readReminders(context).forEach { context.getSystemService(AlarmManager::class.java).cancel(PendingIntent.getBroadcast(context,it.id,makeAlarmIntent(context,"reminder"),PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE) ?: return@forEach) }; context.stopService(Intent(context,AudioService::class.java)); scheduleDaily(context) }
            "reminder" -> if(prefs(context).getBoolean("active",true)) {
                val uri=intent.getStringExtra("audio") ?: return
                AudioService.start(context,uri,intent.getStringExtra("text") ?: "تذكير",1)
            }
        }
    }
    private fun scheduleDaily(c:Context) {
        parseTime(prefs(c).getString("morning","07:00") ?: "07:00")?.let { ReminderScheduler.schedule(c,9001,"morning",it.first,it.second) }
        parseTime(prefs(c).getString("sleep","23:00") ?: "23:00")?.let { ReminderScheduler.schedule(c,9002,"sleep",it.first,it.second) }
    }
}
class BootReceiver:BroadcastReceiver() {
    override fun onReceive(context:Context,intent:Intent) {
        parseTime(prefs(context).getString("morning","07:00") ?: "07:00")?.let { ReminderScheduler.schedule(context,9001,"morning",it.first,it.second) }
        parseTime(prefs(context).getString("sleep","23:00") ?: "23:00")?.let { ReminderScheduler.schedule(context,9002,"sleep",it.first,it.second) }
        ReminderScheduler.reschedule(context,readReminders(context))
    }
}
class AudioActionReceiver:BroadcastReceiver() {
    override fun onReceive(context:Context,intent:Intent) {
        val action=Intent(context,AudioService::class.java).setAction(intent.action)
        if(Build.VERSION.SDK_INT>=26) context.startForegroundService(action) else context.startService(action)
    }
}
class AudioService:Service() {
    private var player:MediaPlayer?=null
    private var remaining=1
    private var paused=false
    private var currentUri:String?=null
    private var currentTitle="ذكر"
    override fun onBind(intent:Intent?):IBinder?=null
    override fun onCreate() { super.onCreate(); createChannel() }
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int {
        when(intent?.action) {
            "pause" -> { player?.pause(); paused=true; showNotification("متوقف مؤقتًا") }
            "resume" -> { player?.start(); paused=false; showNotification("جاري التشغيل") }
            "stop" -> { stopPlayback(); stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() }
            else -> {
                val uri=intent?.getStringExtra("audio") ?: return START_NOT_STICKY
                currentUri=uri; currentTitle=intent.getStringExtra("title") ?: "ذكر"; remaining=(intent.getIntExtra("count",1)).coerceAtLeast(1); paused=false
                startForeground(41,buildNotification("جاري التشغيل")); playOne()
            }
        }
        return START_NOT_STICKY
    }
    private fun createChannel() { if(Build.VERSION.SDK_INT>=26) getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("audio","تشغيل الأذكار",NotificationManager.IMPORTANCE_LOW)) }
    private fun actionPending(action:String,code:Int):PendingIntent {
        val i=Intent(this,AudioActionReceiver::class.java).setAction(action)
        return PendingIntent.getBroadcast(this,code,i,PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }
    private fun buildNotification(status:String):Notification {
        val b=if(Build.VERSION.SDK_INT>=26) Notification.Builder(this,"audio") else Notification.Builder(this)
        b.setSmallIcon(android.R.drawable.ic_media_play).setContentTitle(currentTitle).setContentText(status).setOngoing(status!="اكتمل")
        if(paused) b.addAction(Notification.Action.Builder(android.R.drawable.ic_media_play,"استئناف",actionPending("resume",43)).build())
        else b.addAction(Notification.Action.Builder(android.R.drawable.ic_media_pause,"إيقاف مؤقت",actionPending("pause",42)).build())
        b.addAction(Notification.Action.Builder(android.R.drawable.ic_menu_close_clear_cancel,"إيقاف",actionPending("stop",44)).build())
        return b.build()
    }
    private fun showNotification(status:String) { getSystemService(NotificationManager::class.java).notify(41,buildNotification(status)) }
    private fun playOne() {
        val uri=currentUri ?: return
        runCatching {
            player?.release()
            player=MediaPlayer().apply {
                setDataSource(this@AudioService,Uri.parse(uri))
                setOnCompletionListener {
                    remaining--
                    if(remaining>0) playOne() else { showNotification("اكتمل الورد"); stopForeground(STOP_FOREGROUND_DETACH); stopSelf() }
                }
                setOnErrorListener { _,_,_ -> stopPlayback(); stopSelf(); true }
                prepare(); start()
            }
            showNotification("متبقي: $remaining")
        }.onFailure { stopPlayback(); stopSelf() }
    }
    private fun stopPlayback() { player?.stopSafely(); player=null }
    override fun onDestroy() { stopPlayback(); super.onDestroy() }
    companion object {
        fun start(c:Context,uri:String,title:String,count:Int) {
            val i=Intent(c,AudioService::class.java).putExtra("audio",uri).putExtra("title",title).putExtra("count",count)
            if(Build.VERSION.SDK_INT>=26)c.startForegroundService(i) else c.startService(i)
        }
        private fun MediaPlayer.stopSafely() { runCatching { stop() }; release() }
    }
}

class MainActivity:ComponentActivity() {
    override fun onCreate(savedInstanceState:android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        parseTime(prefs(this).getString("morning","07:00") ?: "07:00")?.let { ReminderScheduler.schedule(this,9001,"morning",it.first,it.second) }
        parseTime(prefs(this).getString("sleep","23:00") ?: "23:00")?.let { ReminderScheduler.schedule(this,9002,"sleep",it.first,it.second) }
        ReminderScheduler.reschedule(this,readReminders(this))
        if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED)
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),77)
        setContent { MaterialTheme(colorScheme=darkColorScheme(primary=Color(0xFFD5B36A),background=Color(0xFF0D211B),surface=Color(0xFF17352B))) { AppScreen() } }
    }
    @Composable private fun AppScreen() {
        var audio by remember { mutableStateOf(prefs(this).getString("audio","") ?: "") }
        var audioName by remember { mutableStateOf(prefs(this).getString("audioName","لم يتم اختيار تسجيل") ?: "لم يتم اختيار تسجيل") }
        var phrase by remember { mutableStateOf("سُبْحَانَ اللَّهِ") }
        var interval by remember { mutableStateOf("30") }
        var count by remember { mutableStateOf("33") }
        var morning by remember { mutableStateOf(prefs(this).getString("morning","07:00") ?: "07:00") }
        var sleep by remember { mutableStateOf(prefs(this).getString("sleep","23:00") ?: "23:00") }
        var list by remember { mutableStateOf(readReminders(this)) }
        var message by remember { mutableStateOf("") }
        val picker= rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri:Uri? ->
            if(uri!=null) { runCatching { contentResolver.takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION) }; audio=uri.toString();audioName=uri.lastPathSegment ?: "تسجيل صوتي";prefs(this).edit().putString("audio",audio).putString("audioName",audioName).apply();message="تم اختيار التسجيل" }
        }
        Column(Modifier.fillMaxSize().background(Color(0xFF0D211B)).padding(16.dp)) {
            Text("ذِكري",fontSize=30.sp,color=Color(0xFFD5B36A))
            Text("أذكارك بصوتك وفي مواعيدك",color=Color.White)
            LazyColumn(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                item {
                    Card(colors=CardDefaults.cardColors(containerColor=Color(0xFF17352B))) {
                        Column(Modifier.padding(14.dp)) {
                            Text("التسجيل الصوتي",color=Color(0xFFD5B36A),fontSize=19.sp)
                            Text(audioName,color=Color.White)
                            Button(onClick={picker.launch(arrayOf("audio/*"))},modifier=Modifier.fillMaxWidth()) { Text("اختيار تسجيل من الهاتف") }
                            Button(onClick={if(audio.isNotBlank()) AudioService.start(this@MainActivity,audio,"معاينة التسجيل",1) else message="اختر تسجيلًا أولًا"},modifier=Modifier.fillMaxWidth()) { Text("تشغيل التسجيل") }
                        }
                    }
                }
                item {
                    Card(colors=CardDefaults.cardColors(containerColor=Color(0xFF17352B))) {
                        Column(Modifier.padding(14.dp)) {
                            Text("مواعيد التشغيل والنوم",color=Color(0xFFD5B36A),fontSize=19.sp)
                            OutlinedTextField(morning,{morning=it},label={Text("بدء التشغيل صباحًا (07:00)")},modifier=Modifier.fillMaxWidth())
                            OutlinedTextField(sleep,{sleep=it},label={Text("إيقاف وقت النوم (23:00)")},modifier=Modifier.fillMaxWidth())
                            Button(onClick={
                                val m=parseTime(morning);val s=parseTime(sleep)
                                if(m==null||s==null) message="اكتب الوقت بصيغة HH:mm"
                                else { prefs(this@MainActivity).edit().putString("morning",morning).putString("sleep",sleep).apply();ReminderScheduler.schedule(this@MainActivity,9001,"morning",m.first,m.second);ReminderScheduler.schedule(this@MainActivity,9002,"sleep",s.first,s.second);message="تم حفظ مواعيد اليوم" }
                            },modifier=Modifier.fillMaxWidth()) { Text("حفظ المواعيد") }
                        }
                    }
                }
                item {
                    Card(colors=CardDefaults.cardColors(containerColor=Color(0xFF17352B))) {
                        Column(Modifier.padding(14.dp)) {
                            Text("إضافة تذكير دوري (يمكنك إضافة أكثر من واحد)",color=Color(0xFFD5B36A),fontSize=19.sp)
                            OutlinedTextField(phrase,{phrase=it},label={Text("نص الذكر")},modifier=Modifier.fillMaxWidth())
                            OutlinedTextField(interval,{interval=it.filter(Char::isDigit).take(4)},label={Text("كل كام دقيقة (15 فأكثر)")},modifier=Modifier.fillMaxWidth())
                            Button(onClick={
                                val n=interval.toIntOrNull()
                                if(audio.isBlank()) message="اختر التسجيل الصوتي أولًا"
                                else if(phrase.isBlank()||n==null||n<15) message="حدد الذكر والفاصل (15 دقيقة فأكثر)"
                                else { val item=Reminder((System.currentTimeMillis()%2_000_000_000).toInt(),phrase.trim(),n,audio);list=list+item;saveReminders(this@MainActivity,list);message="تمت إضافة التذكير الدوري" }
                            },modifier=Modifier.fillMaxWidth()) { Text("＋ إضافة التذكير") }
                        }
                    }
                }
                item {
                    Card(colors=CardDefaults.cardColors(containerColor=Color(0xFF17352B))) {
                        Column(Modifier.padding(14.dp)) {
                            Text("الورد المتكرر",color=Color(0xFFD5B36A),fontSize=19.sp)
                            OutlinedTextField(phrase,{phrase=it},label={Text("الذكر")},modifier=Modifier.fillMaxWidth())
                            OutlinedTextField(count,{count=it.filter(Char::isDigit).take(5)},label={Text("عدد مرات التكرار")},modifier=Modifier.fillMaxWidth())
                            Button(onClick={val n=count.toIntOrNull();if(audio.isBlank())message="اختر تسجيلًا أولًا" else if(n==null||n<1)message="حدد عددًا صحيحًا" else AudioService.start(this@MainActivity,audio,phrase,n)},modifier=Modifier.fillMaxWidth()) { Text("ابدأ الورد بالصوت") }
                        }
                    }
                }
                item { Text("التذكيرات الدورية المحفوظة: ${list.size}",color=Color.White,fontSize=18.sp) }
                items(list,key={it.id}) { item ->
                    Card(colors=CardDefaults.cardColors(containerColor=Color(0xFF17352B))) {
                        Row(Modifier.fillMaxWidth().padding(12.dp),horizontalArrangement=Arrangement.SpaceBetween) {
                            Column(Modifier.weight(1f)) { Text(item.text,color=Color.White);Text("كل ${item.minutes} دقيقة",color=Color(0xFFD5B36A)) }
                            TextButton(onClick={list=list.filterNot{it.id==item.id};saveReminders(this@MainActivity,list)}) { Text("حذف") }
                        }
                    }
                }
            }
            if(message.isNotBlank()) Text(message,color=Color(0xFF9BC6A4),modifier=Modifier.padding(6.dp))
        }
    }
}
