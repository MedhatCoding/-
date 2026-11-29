package com.medhat.dhikri

import android.app.*
import android.content.*
import android.media.AudioAttributes
import android.os.*
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.Locale

private const val PREFS = "dhikri_settings"
data class Reminder(val id:Int,val text:String,val minutes:Int)
private fun prefs(c:Context)=c.getSharedPreferences(PREFS,Context.MODE_PRIVATE)
private fun readReminders(c:Context):List<Reminder> {
    val a=runCatching { JSONArray(prefs(c).getString("reminders","[]")) }.getOrNull() ?: JSONArray()
    return (0 until a.length()).mapNotNull { i -> runCatching { a.getJSONObject(i).let { Reminder(it.getInt("id"),it.getString("text"),it.getInt("minutes")) } }.getOrNull() }
}
private fun saveReminders(c:Context,list:List<Reminder>) {
    val a=JSONArray(); list.forEach { a.put(JSONObject().put("id",it.id).put("text",it.text).put("minutes",it.minutes)) }
    prefs(c).edit().putString("reminders",a.toString()).apply()
    ReminderScheduler.reschedule(c,list)
}
private object ReminderScheduler {
    fun reschedule(c:Context,list:List<Reminder>) {
        val am=c.getSystemService(AlarmManager::class.java)
        list.forEach { r ->
            val pi=PendingIntent.getBroadcast(c,r.id,makeIntent(c,"reminder").putExtra("text",r.text),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            am.cancel(pi)
            val active=prefs(c).getBoolean("active",true)
            if(active) am.setInexactRepeating(AlarmManager.RTC_WAKEUP,System.currentTimeMillis()+r.minutes*60_000L,r.minutes*60_000L,pi)
        }
    }
    fun daily(c:Context,action:String,hour:Int,minute:Int,request:Int) {
        val cal=Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY,hour);set(Calendar.MINUTE,minute);set(Calendar.SECOND,0);set(Calendar.MILLISECOND,0);if(timeInMillis<=System.currentTimeMillis()) add(Calendar.DAY_OF_YEAR,1) }
        val pi=PendingIntent.getBroadcast(c,request,makeIntent(c,action),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        c.getSystemService(AlarmManager::class.java).setInexactRepeating(AlarmManager.RTC_WAKEUP,cal.timeInMillis,AlarmManager.INTERVAL_DAY,pi)
    }
}
private fun makeIntent(c:Context,action:String)=Intent(c,ReminderReceiver::class.java).setAction(action)
class ReminderReceiver:BroadcastReceiver() {
    override fun onReceive(context:Context,intent:Intent) {
        when(intent.action) {
            "morning" -> { prefs(context).edit().putBoolean("active",true).apply(); ReminderScheduler.reschedule(context,readReminders(context)) }
            "sleep" -> { prefs(context).edit().putBoolean("active",false).apply(); readReminders(context).forEach { context.getSystemService(AlarmManager::class.java).cancel(PendingIntent.getBroadcast(context,it.id,makeIntent(context,"reminder"),PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE) ?: return@forEach) }; context.stopService(Intent(context,SpeechService::class.java)) }
            else -> if(prefs(context).getBoolean("active",true)) {
                val text=intent.getStringExtra("text") ?: return
                val i=Intent(context,SpeechService::class.java).putExtra("text",text)
                if(Build.VERSION.SDK_INT>=26) context.startForegroundService(i) else context.startService(i)
            }
        }
    }
}
class SpeechService:android.app.Service(),TextToSpeech.OnInitListener {
    private var tts:TextToSpeech?=null
    private var pending:String?=null
    override fun onBind(intent:Intent?)=null
    override fun onCreate() {
        super.onCreate()
        val channel="dhikri_playback"
        if(Build.VERSION.SDK_INT>=26) getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(channel,"تشغيل الأذكار",NotificationManager.IMPORTANCE_LOW))
        val n=Notification.Builder(this,channel).setSmallIcon(android.R.drawable.ic_lock_idle_alarm).setContentTitle("ذِكري").setContentText("جاري تشغيل الذكر").setOngoing(true).build()
        startForeground(41,n)
        tts=TextToSpeech(this,this)
    }
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int { pending=intent?.getStringExtra("text"); if(tts!=null) speak(); return START_NOT_STICKY }
    override fun onInit(status:Int) { if(status==TextToSpeech.SUCCESS) { tts?.language=Locale("ar"); speak() } else stopSelf() }
    private fun speak() { pending?.let { tts?.speak(it,TextToSpeech.QUEUE_FLUSH,null,"scheduled-dhikr"); pending=null } }
    override fun onDestroy() { tts?.stop();tts?.shutdown();super.onDestroy() }
}

class MainActivity:ComponentActivity() {
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        val m=parseTime(prefs(this).getString("morning","07:00") ?: "07:00")
        val s=parseTime(prefs(this).getString("sleep","23:00") ?: "23:00")
        if(m!=null) ReminderScheduler.daily(this,"morning",m.first,m.second,9001)
        if(s!=null) ReminderScheduler.daily(this,"sleep",s.first,s.second,9002)
        ReminderScheduler.reschedule(this,readReminders(this))
        if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED) requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),77)
        setContent { MaterialTheme(colorScheme=darkColorScheme(primary=Color(0xFFD5B36A),background=Color(0xFF0D211B),surface=Color(0xFF17352B))) { SettingsScreen() } }
    }
    @Composable private fun SettingsScreen() {
        var list by remember { mutableStateOf(readReminders(this)) }
        var phrase by remember { mutableStateOf("سُبْحَانَ اللَّهِ") }
        var interval by remember { mutableStateOf("30") }
        var morning by remember { mutableStateOf(prefs(this).getString("morning","07:00") ?: "07:00") }
        var sleep by remember { mutableStateOf(prefs(this).getString("sleep","23:00") ?: "23:00") }
        var message by remember { mutableStateOf("") }
        Column(Modifier.fillMaxSize().background(Color(0xFF0D211B)).padding(18.dp)) {
            Text("ذِكري",fontSize=32.sp,color=Color(0xFFD5B36A))
            Text("جدولة الأذكار الصوتية",color=Color.White)
            Spacer(Modifier.height(18.dp))
            Card(colors=CardDefaults.cardColors(containerColor=Color(0xFF17352B))) {
                Column(Modifier.padding(14.dp)) {
                    Text("فترة تشغيل التطبيق اليومية",color=Color(0xFFD5B36A),fontSize=18.sp)
                    OutlinedTextField(morning,{morning=it},label={Text("بدء التشغيل صباحًا (HH:mm)")},modifier=Modifier.fillMaxWidth())
                    OutlinedTextField(sleep,{sleep=it},label={Text("إيقاف وقت النوم (HH:mm)")},modifier=Modifier.fillMaxWidth())
                    Button(onClick={
                        val m=parseTime(morning); val s=parseTime(sleep)
                        if(m==null||s==null) message="اكتب الوقت بصيغة 07:00"
                        else { prefs(this@MainActivity).edit().putString("morning",morning).putString("sleep",sleep).apply()
                            ReminderScheduler.daily(this@MainActivity,"morning",m.first,m.second,9001)
                            ReminderScheduler.daily(this@MainActivity,"sleep",s.first,s.second,9002)
                            message="تم حفظ مواعيد التشغيل والنوم" }
                    },modifier=Modifier.fillMaxWidth()) { Text("حفظ المواعيد") }
                }
            }
            Spacer(Modifier.height(14.dp))
            Text("إضافة تذكير دوري جديد",color=Color(0xFFD5B36A),fontSize=19.sp)
            OutlinedTextField(phrase,{phrase=it},label={Text("نص الذكر")},modifier=Modifier.fillMaxWidth())
            OutlinedTextField(interval,{interval=it.filter(Char::isDigit).take(4)},label={Text("التكرار كل كام دقيقة (15 فأكثر)")},modifier=Modifier.fillMaxWidth())
            Button(onClick={
                val n=interval.toIntOrNull()
                if(phrase.isBlank()||n==null||n<15) message="حدد ذكرًا وفاصلًا 15 دقيقة أو أكثر"
                else { val item=Reminder((System.currentTimeMillis()%2_000_000_000).toInt(),phrase.trim(),n); list=list+item;saveReminders(this@MainActivity,list);message="تمت إضافة التذكير" }
            },modifier=Modifier.fillMaxWidth()) { Text("＋ إضافة التذكير") }
            Spacer(Modifier.height(10.dp))
            Text("التذكيرات الدورية المحفوظة: ${list.size}",color=Color.White,fontSize=18.sp)
            LazyColumn(Modifier.weight(1f)) {
                items(list,key={it.id}) { item ->
                    Card(Modifier.fillMaxWidth().padding(vertical=4.dp),colors=CardDefaults.cardColors(containerColor=Color(0xFF17352B))) {
                        Row(Modifier.fillMaxWidth().padding(12.dp),horizontalArrangement=Arrangement.SpaceBetween) {
                            Column(Modifier.weight(1f)) { Text(item.text,color=Color.White);Text("كل ${item.minutes} دقيقة",color=Color(0xFFD5B36A)) }
                            TextButton(onClick={list=list.filterNot{it.id==item.id};saveReminders(this@MainActivity,list)}) { Text("حذف") }
                        }
                    }
                }
            }
            if(message.isNotBlank()) Text(message,color=Color(0xFF9BC6A4),modifier=Modifier.padding(8.dp))
            Text("ملاحظة: أوقات الجدولة تقريبية حسب قيود توفير البطارية في أندرويد.",color=Color.LightGray,fontSize=12.sp)
        }
    }
    private fun parseTime(v:String):Pair<Int,Int>? { val p=v.split(":");if(p.size!=2)return null;val h=p[0].toIntOrNull()?:return null;val m=p[1].toIntOrNull()?:return null;return if(h in 0..23&&m in 0..59) h to m else null }
}

class BootReceiver:BroadcastReceiver() {
    override fun onReceive(context:Context,intent:Intent) {
        val m=prefs(context).getString("morning","07:00")?.split(":")
        val s=prefs(context).getString("sleep","23:00")?.split(":")
        if(m?.size==2) ReminderScheduler.daily(context,"morning",m[0].toIntOrNull()?:7,m[1].toIntOrNull()?:0,9001)
        if(s?.size==2) ReminderScheduler.daily(context,"sleep",s[0].toIntOrNull()?:23,s[1].toIntOrNull()?:0,9002)
        ReminderScheduler.reschedule(context,readReminders(context))
    }
}
