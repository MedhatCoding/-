package com.medhat.dhikri

import android.app.*
import android.content.*
import android.media.MediaPlayer
import android.media.MediaMetadataRetriever
import android.media.AudioManager
import android.media.AudioAttributes
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.provider.Settings
import java.io.File
import java.io.FileOutputStream
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import android.app.TimePickerDialog
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.time.LocalDate

private const val PREFS = "dhikri_settings"
data class Reminder(val id:Int,val text:String,val audio:String,val audioName:String,val startTime:String,val intervalMinutes:Int,val count:Int,val enabled:Boolean=true,val mode:String="interval",val endTime:String="23:59",val dayOfWeek:Int=5,val dayOfMonth:Int=1)
private fun prefs(c:Context)=c.getSharedPreferences(PREFS,Context.MODE_PRIVATE)

private fun readReminders(c:Context):List<Reminder> {
    val a=runCatching { JSONArray(prefs(c).getString("reminders","[]")) }.getOrNull() ?: JSONArray()
    return (0 until a.length()).mapNotNull { i -> runCatching {
        val o=a.getJSONObject(i)
        Reminder(o.getInt("id"),o.optString("text","ذكر"),o.optString("audio",""),o.optString("audioName","تسجيل صوتي"),
            o.optString("startTime","08:00"),o.optInt("intervalMinutes",o.optInt("minutes",30)).coerceAtLeast(1),
            o.optInt("count",1).coerceAtLeast(1),o.optBoolean("enabled",true),o.optString("mode","interval"),o.optString("endTime","23:59"),o.optInt("dayOfWeek",5).coerceIn(1,7),o.optInt("dayOfMonth",1).coerceIn(1,31))
    }.getOrNull() }
}
private fun saveReminders(c:Context,list:List<Reminder>) {
    val previousIds=readReminders(c).map { it.id }.toSet()
    val currentIds=list.map { it.id }.toSet()
    (previousIds-currentIds).forEach { ReminderScheduler.cancel(c,it) }
    val a=JSONArray()
    list.forEach { r -> a.put(JSONObject().put("id",r.id).put("text",r.text).put("audio",r.audio).put("audioName",r.audioName)
        .put("startTime",r.startTime).put("endTime",r.endTime).put("intervalMinutes",r.intervalMinutes).put("count",r.count).put("enabled",r.enabled).put("mode",r.mode).put("dayOfWeek",r.dayOfWeek).put("dayOfMonth",r.dayOfMonth)) }
    prefs(c).edit().putString("reminders",a.toString()).apply()
    ReminderScheduler.reschedule(c,list)
}
private fun parseTime(v:String):Pair<Int,Int>? {
    val p=v.trim().split(":"); if(p.size!=2)return null
    val h=p[0].toIntOrNull()?:return null; val m=p[1].toIntOrNull()?:return null
    return if(h in 0..23 && m in 0..59) h to m else null
}
private fun reminderIntent(c:Context,id:Int)=Intent(c,ReminderReceiver::class.java).setAction("reminder").putExtra("reminderId",id)

private object ReminderScheduler {
    fun daily(c:Context,request:Int,action:String,hour:Int,minute:Int) {
        val now=Calendar.getInstance()
        val at=Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY,hour);set(Calendar.MINUTE,minute);set(Calendar.SECOND,0);set(Calendar.MILLISECOND,0);if(timeInMillis<=now.timeInMillis)add(Calendar.DAY_OF_YEAR,1) }
        schedule(c,request,Intent(c,ReminderReceiver::class.java).setAction(action),at.timeInMillis)
    }
    fun cancel(c:Context,id:Int) {
        val pi=PendingIntent.getBroadcast(c,id,reminderIntent(c,id),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        c.getSystemService(AlarmManager::class.java).cancel(pi)
        prefs(c).edit().remove("interval_anchor_$id").remove("interval_start_$id")
            .remove("interval_zone_$id").remove("interval_mode_$id").apply()
    }
    private fun clearIntervalAnchor(c:Context,id:Int) {
        prefs(c).edit().remove("interval_anchor_$id").remove("interval_start_$id")
            .remove("interval_zone_$id").remove("interval_mode_$id").apply()
    }
    private fun schedule(c:Context,request:Int,intent:Intent,at:Long) {
        val pi=PendingIntent.getBroadcast(c,request,intent,PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val am=c.getSystemService(AlarmManager::class.java)
        if(Build.VERSION.SDK_INT>=31 && !am.canScheduleExactAlarms()) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,at,pi)
        } else {
            try {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,at,pi)
            } catch (_: SecurityException) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,at,pi)
            }
        }
    }
    fun powerTimes(c:Context) {
        parseTime(prefs(c).getString("morning","07:00")?:"07:00")?.let { daily(c,9001,"morning",it.first,it.second) }
        parseTime(prefs(c).getString("sleep","23:00")?:"23:00")?.let { daily(c,9002,"sleep",it.first,it.second) }
    }
    fun syncActiveWindow(c:Context) {
        val start=prefs(c).getString("morning","07:00")?:"07:00"
        val end=prefs(c).getString("sleep","23:00")?:"23:00"
        val active=runCatching {
            ReminderTimeCalculator.isWithinDailyWindow(System.currentTimeMillis(),start,end,java.time.ZoneId.systemDefault())
        }.getOrDefault(true)
        prefs(c).edit().putBoolean("active",active).apply()
    }
    private fun intervalNext(c:Context,r:Reminder,now:Long):Long {
        return ReminderTimeCalculator.nextIntervalInWindow(
            now,r.startTime,r.endTime,r.intervalMinutes.coerceAtLeast(1),java.time.ZoneId.systemDefault()
        )
    }
private fun nextOccurrence(c:Context,r:Reminder,now:Long):Long {
        val zone=java.time.ZoneId.systemDefault()
        return when(r.mode) {
            "daily" -> ReminderTimeCalculator.nextDaily(now,r.startTime,zone)
            "weekly" -> ReminderTimeCalculator.nextWeekly(now,r.startTime,r.dayOfWeek,zone)
            "monthly" -> ReminderTimeCalculator.nextMonthly(now,r.startTime,r.dayOfMonth,zone)
            else -> intervalNext(c,r,now)
        }
    }
    fun reschedule(c:Context,list:List<Reminder>) {
        val am=c.getSystemService(AlarmManager::class.java)
        list.forEach { r ->
            val pi=PendingIntent.getBroadcast(c,r.id,reminderIntent(c,r.id),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            am.cancel(pi)
            if(prefs(c).getBoolean("active",true) && r.enabled && r.audio.isNotBlank()) {
                val now=System.currentTimeMillis()
                val nextAt = nextOccurrence(c,r,now)
                schedule(c,r.id,reminderIntent(c,r.id),nextAt)
            }
        }
    }
    fun scheduleNext(c:Context,r:Reminder) {
        if(!prefs(c).getBoolean("active",true)||!r.enabled)return
        val now=System.currentTimeMillis()
        val nextAt = nextOccurrence(c,r,now)
        schedule(c,r.id,reminderIntent(c,r.id),nextAt)
    }
}
class ReminderReceiver:BroadcastReceiver() {
    override fun onReceive(context:Context,intent:Intent) {
        when(intent.action) {
            "morning" -> { prefs(context).edit().putBoolean("active",true).apply();ReminderScheduler.reschedule(context,readReminders(context));ReminderScheduler.powerTimes(context) }
            "sleep" -> { prefs(context).edit().putBoolean("active",false).apply();ReminderScheduler.reschedule(context,readReminders(context));context.stopService(Intent(context,Media3PlaybackService::class.java));ReminderScheduler.powerTimes(context) }
            "reminder" -> {
                if(!prefs(context).getBoolean("active",true))return
                val id=intent.getIntExtra("reminderId",-1)
                val r=readReminders(context).firstOrNull { it.id==id && it.enabled }?:return
                if(r.audio.isNotBlank())Media3PlaybackService.start(context,r.audio,r.text,r.count,prefs(context).getInt("playback_volume",80));ReminderScheduler.scheduleNext(context,r)
            }
        }
    }
}
class BootReceiver:BroadcastReceiver() {
    override fun onReceive(context:Context,intent:Intent) { ReminderScheduler.syncActiveWindow(context);ReminderScheduler.powerTimes(context);ReminderScheduler.reschedule(context,readReminders(context)) }
}
class AudioActionReceiver:BroadcastReceiver() {
    override fun onReceive(context:Context,intent:Intent) {
        val i=Intent(context,Media3PlaybackService::class.java).setAction(intent.action)
        if(Build.VERSION.SDK_INT>=26)context.startForegroundService(i) else context.startService(i)
    }
}
class AudioService:Service() {
    private var player:MediaPlayer?=null
    private var remaining=1
    private var paused=false
    private var currentTitle="ذكر"
    override fun onBind(intent:Intent?):IBinder?=null
    override fun onCreate() {
        super.onCreate()
        if(Build.VERSION.SDK_INT>=26)getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("audio","تشغيل الأذكار",NotificationManager.IMPORTANCE_LOW))
    }
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int {
        when(intent?.action) {
            "pause" -> {
                if(player != null && !paused) {
                    player?.pause()
                    paused=true
                    showNotification("متوقف مؤقتًا")
                }
            }
            "resume" -> {
                if(player != null && paused) {
                    player?.start()
                    paused=false
                    showNotification("جاري التشغيل")
                }
            }
            "stop" -> { stopPlayback();stopForeground(STOP_FOREGROUND_REMOVE);stopSelf() }
            else -> {
                val audio=intent?.getStringExtra("audio")?:return START_NOT_STICKY
                currentTitle=intent.getStringExtra("title")?:"ذكر";remaining=intent.getIntExtra("count",1).coerceAtLeast(1);paused=false
                resetPlaybackTestState()
                startForeground(41,buildNotification("جاري التشغيل"));playOne(audio)
            }
        }
        return START_NOT_STICKY
    }
    private fun actionPending(action:String,code:Int)=PendingIntent.getBroadcast(this,code,Intent(this,AudioActionReceiver::class.java).setAction(action),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    private fun buildNotification(status:String):Notification {
        val b=if(Build.VERSION.SDK_INT>=26)Notification.Builder(this,"audio") else Notification.Builder(this)
        b.setSmallIcon(android.R.drawable.ic_media_play).setContentTitle(currentTitle).setContentText(status).setOngoing(status!="اكتمل")
        // Keep both transport controls visible on the notification at all times.
        // The service safely ignores an action that does not match the current state.
        b.addAction(Notification.Action.Builder(android.R.drawable.ic_media_pause,"إيقاف مؤقت",actionPending("pause",42)).build())
        b.addAction(Notification.Action.Builder(android.R.drawable.ic_media_play,"استئناف",actionPending("resume",43)).build())
        b.addAction(Notification.Action.Builder(android.R.drawable.ic_menu_close_clear_cancel,"إيقاف",actionPending("stop",44)).build())
        return b.build()
    }
    private fun showNotification(status:String){getSystemService(NotificationManager::class.java).notify(41,buildNotification(status))}
    private fun playOne(audio:String) {
        runCatching {
            player?.release()
            player=MediaPlayer().apply {
                setWakeMode(this@AudioService, PowerManager.PARTIAL_WAKE_LOCK)
                setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                @Suppress("DEPRECATION")
                setAudioStreamType(AudioManager.STREAM_ALARM)
                val volume=(prefs(this@AudioService).getInt("playback_volume",80).coerceIn(0,100)/100f)
                setVolume(volume,volume)
                setDataSource(this@AudioService,Uri.parse(audio))
                setOnCompletionListener { testPlayCompletedCount++; remaining--;if(remaining>0)playOne(audio) else {showNotification("اكتمل");stopForeground(STOP_FOREGROUND_DETACH);stopSelf()} }
                setOnErrorListener { _,what,extra->
                    testLastPlaybackError="MediaPlayer error $what/$extra"
                    showNotification("تعذر تشغيل التسجيل ($what/$extra)")
                    stopPlayback()
                    stopForeground(STOP_FOREGROUND_DETACH)
                    stopSelf()
                    true
                }
                prepare();start()
            }
            testPlayStartedCount++
            showNotification("متبقي: $remaining")
        }.onFailure { error ->
            testLastPlaybackError=error.message ?: error.javaClass.simpleName
            showNotification("فشل تشغيل الصوت: "+(error.message ?: "خطأ غير معروف"))
            stopPlayback()
            stopForeground(STOP_FOREGROUND_DETACH)
            stopSelf()
        }
    }
    private fun stopPlayback(){player?.let { runCatching{it.stop()};runCatching{it.release()} };player=null}
    override fun onDestroy(){stopPlayback();super.onDestroy()}
    companion object {
        @Volatile var testPlayStartedCount=0
            private set
        @Volatile var testPlayCompletedCount=0
            private set
        @Volatile var testLastPlaybackError:String?=null
            private set
        fun resetPlaybackTestState() { testPlayStartedCount=0;testPlayCompletedCount=0;testLastPlaybackError=null }
        fun start(c:Context,uri:String,title:String,count:Int) {
            val i=Intent(c,AudioService::class.java).putExtra("audio",uri).putExtra("title",title).putExtra("count",count)
            if(Build.VERSION.SDK_INT>=26)c.startForegroundService(i) else c.startService(i)
        }
    }
}

class MainActivity:ComponentActivity() {
    override fun onCreate(savedInstanceState:android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        ReminderScheduler.syncActiveWindow(this);ReminderScheduler.powerTimes(this);ReminderScheduler.reschedule(this,readReminders(this))
        if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED)
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),77)
        setContent { MaterialTheme(colorScheme=darkColorScheme(primary=Color(0xFFD5B36A),background=Color(0xFF0D211B),surface=Color(0xFF17352B))) { AppScreen() } }
    }
    @Composable private fun TimeSelectField(label:String,value:String,onValue:(String)->Unit) {
        val context=LocalContext.current
        val parsed=parseTime(value)?: (8 to 0)
        OutlinedButton(onClick={ TimePickerDialog(context,{_,hour,minute->onValue(String.format("%02d:%02d",hour,minute))},parsed.first,parsed.second,true).show() },modifier=Modifier.fillMaxWidth()) { Text("$label: $value") }
    }
    @Composable private fun DayTimeline(reminders:List<Reminder>,morning:String,sleep:String,onEdit:(Reminder)->Unit) {
        val context=LocalContext.current
        val date=remember { LocalDate.now() }
        val scroll=rememberScrollState()
        val palette=listOf(Color(0xFFD5B36A),Color(0xFF80CBC4),Color(0xFFCE93D8),Color(0xFFFFAB91),Color(0xFF90CAF9),Color(0xFFAED581))
        data class Marker(val minute:Int,val index:Int,val color:Color,val endMinute:Int,val title:String)
        val durationById=remember(reminders) {
            reminders.associate { reminder ->
                val duration=runCatching {
                    val retriever=MediaMetadataRetriever()
                    try {
                        retriever.setDataSource(context,Uri.parse(reminder.audio))
                        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                    } finally { retriever.release() }
                }.getOrNull()
                reminder.id to duration
            }
        }
        val markers=reminders.mapIndexedNotNull { index,r ->
            if(!r.enabled) return@mapIndexedNotNull null
            val occursToday=when(r.mode) { "weekly" -> date.dayOfWeek.value==r.dayOfWeek; "monthly" -> date.dayOfMonth==r.dayOfMonth; else -> true }
            if(!occursToday) return@mapIndexedNotNull null
            val times=if(r.mode=="daily"||r.mode=="weekly"||r.mode=="monthly") listOfNotNull(parseTime(r.startTime)?.let { java.time.LocalTime.of(it.first,it.second) })
                else ReminderTimeCalculator.occurrencesOnDay(date,r.startTime,r.endTime,r.intervalMinutes.coerceAtLeast(1),java.time.ZoneId.systemDefault())
            times.map { time ->
                val minute=time.hour*60+time.minute
                val durationMs=durationById[r.id]
                val durationMinutes=if(durationMs==null) 0 else kotlin.math.ceil(durationMs.toDouble()*r.count/60000.0).toInt().coerceAtLeast(1)
                Marker(minute,index,palette[index%palette.size],(minute+durationMinutes).coerceAtMost(1440),r.text)
            }
        }.flatten()
        val groups=markers.groupBy { it.minute }
        val overlaps=findReminderAudioOverlaps(markers.map { ReminderAudioWindow(reminders[it.index].id,it.title,it.minute,it.endMinute) })
        Column(verticalArrangement=Arrangement.spacedBy(7.dp)) {
            Text("جدول اليوم · 24 ساعة",color=Color(0xFFFFD98B),fontSize=19.sp,fontWeight=FontWeight.Bold)
            Text("اسحب أفقيًا. الخط الملون يوضح مدة التسجيل مع عدد مرات تشغيله، والأحمر يوضح التداخل الفعلي.",color=Color.White,fontSize=12.sp)
            Row(Modifier.fillMaxWidth().horizontalScroll(scroll).height(142.dp)) {
                Box(Modifier.width(1440.dp).fillMaxHeight()) {
                    Canvas(Modifier.fillMaxSize()) {
                        val axisY=size.height*0.67f
                        drawLine(Color(0xFF789187),Offset(0f,axisY),Offset(size.width,axisY),3.dp.toPx())
                        for(minute in 0..1440 step 15) {
                            val x=size.width*minute/1440f
                            val major=minute%60==0
                            drawLine(Color(0xFF789187),Offset(x,axisY-(if(major)13 else 5).dp.toPx()),Offset(x,axisY+(if(major)13 else 5).dp.toPx()),if(major)1.5.dp.toPx() else 0.7.dp.toPx())
                        }
                        markers.forEach { marker ->
                            if(marker.endMinute>marker.minute) {
                                drawLine(marker.color.copy(alpha=.45f),Offset(size.width*marker.minute/1440f,axisY+9.dp.toPx()),Offset(size.width*marker.endMinute/1440f,axisY+9.dp.toPx()),5.dp.toPx())
                            }
                        }
                        overlaps.forEach { overlap ->
                            drawLine(Color(0xFFFF6B63),Offset(size.width*overlap.startMinute/1440f,axisY+17.dp.toPx()),Offset(size.width*overlap.endMinute/1440f,axisY+17.dp.toPx()),5.dp.toPx())
                        }
                        markers.forEach { marker ->
                            val x=size.width*marker.minute/1440f
                            val lane=(groups[marker.minute]?.indexOf(marker)?:0).coerceAtMost(4)
                            val pinY=axisY-25.dp.toPx()-lane*17.dp.toPx()
                            drawLine(marker.color,Offset(x,pinY+5.dp.toPx()),Offset(x,axisY),2.dp.toPx())
                            drawCircle(marker.color,7.dp.toPx(),Offset(x,pinY))
                            drawCircle(Color(0xFF102B21),2.dp.toPx(),Offset(x,pinY))
                        }
                    }
                    for(hour in 0..24) {
                        Text(if(hour==24)"24:00" else "%02d:00".format(hour),
                            Modifier.offset(x=(hour*60).dp,y=116.dp),fontSize=10.sp,color=Color.LightGray)
                    }
                    markers.forEach { marker ->
                        Box(Modifier.offset(x=(marker.minute-18).coerceAtLeast(0).dp,y=0.dp).width(36.dp).height(105.dp)
                            .clickable { onEdit(reminders[marker.index]) })
                    }
                }
            }
            overlaps.take(10).forEach { overlap ->
                val intervalLabel="تداخل فعلي: "+overlap.first.title+" مع "+overlap.second.title+" من %02d:%02d إلى %02d:%02d".format(
                    overlap.startMinute/60,overlap.startMinute%60,overlap.endMinute/60,overlap.endMinute%60
                )
                Text(intervalLabel,color=Color(0xFFFFB4AB),fontSize=12.sp)
            }
            reminders.forEachIndexed { index,r ->
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                    Text("●  "+r.text+"  •  "+r.startTime,color=palette[index%palette.size],fontSize=12.sp)
                    TextButton(onClick={onEdit(r)}) { Text("تعديل") }
                }
            }
        }
    }
    @Composable private fun AppScreen() {
        var phrase by remember { mutableStateOf("سُبْحَانَ اللَّهِ") }
        var draftAudio by remember { mutableStateOf("") }
        var draftName by remember { mutableStateOf("لم يتم اختيار تسجيل لهذا التذكير") }
        var startTime by remember { mutableStateOf("08:00") }
        var endTime by remember { mutableStateOf("23:00") }
        var editingId by remember { mutableStateOf<Int?>(null) }
        var mode by remember { mutableStateOf("interval") }
        var dayOfWeek by remember { mutableIntStateOf(5) }
        var dayOfMonth by remember { mutableIntStateOf(1) }
        var selectedSection by remember { mutableStateOf("الرئيسية") }
        val navigationHistory = remember { mutableStateListOf<String>() }
        BackHandler(enabled = selectedSection != "الرئيسية" || navigationHistory.isNotEmpty()) {
            if (navigationHistory.isNotEmpty()) selectedSection = navigationHistory.removeAt(navigationHistory.lastIndex)
            else selectedSection = "الرئيسية"
        }
        var tasbihCount by remember { mutableIntStateOf(prefs(this@MainActivity).getInt("tasbih_count",0)) }
        var interval by remember { mutableStateOf("30") }
        var count by remember { mutableStateOf("33") }
        var playbackVolume by remember { mutableFloatStateOf(prefs(this).getInt("playback_volume",80).toFloat()) }
        var morning by remember { mutableStateOf(prefs(this).getString("morning","07:00")?:"07:00") }
        var sleep by remember { mutableStateOf(prefs(this).getString("sleep","23:00")?:"23:00") }
        var reminders by remember { mutableStateOf(readReminders(this)) }
        var message by remember { mutableStateOf("") }
        var permissionRefresh by remember { mutableIntStateOf(0) }
        val batteryOptimizationLauncher=rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { permissionRefresh++; message="تم تحديث حالة إعدادات البطارية." }
        val exactAlarmLauncher=rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            permissionRefresh++
            ReminderScheduler.reschedule(this@MainActivity,readReminders(this@MainActivity))
            ReminderScheduler.powerTimes(this@MainActivity)
            message="تم تحديث حالة المنبهات الدقيقة وإعادة ضبط المواعيد."
        }
        val notificationPermissionLauncher=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> permissionRefresh++; message=if(granted) "تم السماح بالإشعارات" else "الإشعارات ما زالت غير مسموحة" }
        val notificationsEnabled = remember(permissionRefresh) { getSystemService(NotificationManager::class.java).areNotificationsEnabled() }
        val exactAlarmsEnabled = remember(permissionRefresh) { Build.VERSION.SDK_INT < 31 || getSystemService(AlarmManager::class.java).canScheduleExactAlarms() }
        val batteryExempt = remember(permissionRefresh) { Build.VERSION.SDK_INT < 23 || getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName) }
        val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri:Uri? ->
            if(uri!=null) {
                runCatching {
                    val folder=File(filesDir,"reminder_audio").apply { mkdirs() }
                    val originalName=runCatching { contentResolver.query(uri,null,null,null,null)?.use { cur -> if(cur.moveToFirst()) cur.getString(cur.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME).coerceAtLeast(0)) else null } }.getOrNull()
                    val safeName=(originalName ?: "audio_"+System.currentTimeMillis()+".mp3").replace(Regex("[^A-Za-z0-9._-]"),"_")
                    val destination=File(folder,System.currentTimeMillis().toString()+"_"+safeName)
                    contentResolver.openInputStream(uri)?.use { input -> FileOutputStream(destination).use { output -> input.copyTo(output) } } ?: error("تعذر قراءة الملف")
                    draftAudio=Uri.fromFile(destination).toString()
                    draftName=originalName ?: safeName
                    message="تم نسخ التسجيل إلى مساحة التطبيق وحفظه محليًا"
                }.onFailure { message="تعذر حفظ الملف الصوتي: "+it.message }
            }
        }
        Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF09251B),Color(0xFF071710),Color(0xFF102B21)))).padding(14.dp)) {
            Card(Modifier.fillMaxWidth(),shape=RoundedCornerShape(24.dp),colors=CardDefaults.cardColors(containerColor=Color(0xFF174331))) {
                Row(Modifier.fillMaxWidth().background(Brush.horizontalGradient(listOf(Color(0xFF1D503B),Color(0xFF0E3022)))).padding(18.dp),
                    horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                    Column(verticalArrangement=Arrangement.spacedBy(4.dp)) {
                        Text("ذِكري",fontSize=30.sp,color=Color(0xFFFFD98B),fontWeight=FontWeight.Bold)
                        Text("رفيق أذكارك الصوتية",color=Color(0xFFE3EFE6),fontSize=13.sp)
                        Text("تذكّر • استمع • اطمئن",color=Color(0xFFB8D5C1),fontSize=11.sp)
                    }
                    Text("☾",fontSize=48.sp,color=Color(0xFFFFD98B))
                }
            }
            Spacer(Modifier.height(8.dp))
            if(selectedSection=="الرئيسية") {
            LazyColumn(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                item { DayTimeline(reminders,morning,sleep) { r ->
                    editingId=r.id;phrase=r.text;draftAudio=r.audio;draftName=r.audioName
                    startTime=r.startTime;endTime=r.endTime;mode=r.mode;dayOfWeek=r.dayOfWeek;dayOfMonth=r.dayOfMonth
                    interval=r.intervalMinutes.toString();count=r.count.toString()
                    message="تم تحميل التذكير للتعديل."
                } }
                item {
                    Card(colors=CardDefaults.cardColors(containerColor=Color(0xFF17352B))) {
                        Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                            Text("إضافة تذكير مستقل",color=Color(0xFFD5B36A),fontSize=20.sp)
                            OutlinedTextField(phrase,{phrase=it},label={Text("اسم التذكير (للعرض فقط، لن يتم نطقه)")},modifier=Modifier.fillMaxWidth())
                            Text("اختر التسجيل الذي سيُشغَّل لهذا التذكير",color=Color.White)
                            Text(draftName,color=Color(0xFFD5B36A))
                            Button(onClick={picker.launch(arrayOf("audio/*"))},modifier=Modifier.fillMaxWidth()){Text("اختيار تسجيل من الهاتف")}
                            TimeSelectField("وقت التشغيل",startTime){startTime=it}
                            if(mode=="interval") TimeSelectField("وقت إيقاف التذكير اليومي",endTime){endTime=it}
                            Row(horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                                listOf("interval" to "دوري","daily" to "يومي","weekly" to "أسبوعي","monthly" to "شهري").forEach { (key,label) ->
                                    FilterChip(selected=mode==key,onClick={mode=key},label={Text(label)})
                                }
                            }
                            if(mode=="weekly") {
                                Text("يوم التكرار",color=Color.White)
                                Row(horizontalArrangement=Arrangement.spacedBy(3.dp)) {
                                    listOf("إث","ثل","أر","خم","جم","سب","أح").forEachIndexed { i,label ->
                                        FilterChip(selected=dayOfWeek==i+1,onClick={dayOfWeek=i+1},label={Text(label)})
                                    }
                                }
                            }
                            if(mode=="monthly") OutlinedTextField(dayOfMonth.toString(),{dayOfMonth=(it.filter(Char::isDigit).toIntOrNull()?:1).coerceIn(1,31)},label={Text("يوم الشهر (1–31)")},modifier=Modifier.fillMaxWidth())
                            if(mode=="interval") OutlinedTextField(interval,{interval=it.filter(Char::isDigit).take(5)},label={Text("الفاصل بالدقائق")},modifier=Modifier.fillMaxWidth())
                            OutlinedTextField(count,{count=it.filter(Char::isDigit).take(5)},label={Text("عدد مرات تشغيل التسجيل في كل مرة")},modifier=Modifier.fillMaxWidth())
                            Button(onClick={
                                val t=parseTime(startTime);val every=interval.toIntOrNull();val n=count.toIntOrNull()
                                when {
                                    phrase.isBlank()->message="اكتب اسم الذكر"
                                    draftAudio.isBlank()->message="اختار تسجيلًا لهذا التذكير"
                                    t==null->message="اكتب الموعد بصيغة 24 ساعة مثل 08:30"
                                    mode=="interval"&&parseTime(endTime)==null->message="حدد وقت إيقاف صحيحًا"
                                    mode=="interval"&&(every==null||every<1||every>1440)->message="حدد فاصلًا من دقيقة إلى 1440 دقيقة"
                                    mode=="interval"&&every!!>0&&parseTime(endTime)==t->message="وقت الإيقاف يساوي وقت البداية؛ اختر وقتًا مختلفًا"
                                    n==null||n<1->message="حدد عدد مرات التشغيل"
                                    else->{
                                        val id=editingId ?: (System.currentTimeMillis()%2_000_000_000).toInt()
                                        val r=Reminder(id,phrase.trim(),draftAudio,draftName,startTime,if(mode=="interval")every!! else 1440,n,mode=mode,endTime=if(mode=="interval")endTime else startTime,dayOfWeek=dayOfWeek,dayOfMonth=dayOfMonth)
                                        reminders=if(editingId==null) reminders+r else reminders.map { if(it.id==id) r.copy(enabled=it.enabled) else it }
                                        saveReminders(this@MainActivity,reminders)
                                        phrase="سُبْحَانَ اللَّهِ";draftAudio="";draftName="لم يتم اختيار تسجيل لهذا التذكير";startTime="08:00";endTime="23:00";interval="30";count="33";mode="interval";editingId=null
                                        message="تم حفظ التذكير وإعادة حساب مواعيده على الجدول اليومي"
                                    }
                                }
                            },modifier=Modifier.fillMaxWidth()){Text(if(editingId==null)"＋ حفظ التذكير" else "حفظ التعديلات")}
                        }
                    }
                }
                item { Text("التذكيرات المحفوظة (${reminders.size})",color=Color(0xFFD5B36A),fontSize=20.sp) }
                items(reminders,key={it.id}) { r ->
                    Card(colors=CardDefaults.cardColors(containerColor=Color(0xFF17352B))) {
                        Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                            Text(r.text,color=Color.White,fontSize=18.sp)
                            Text("التسجيل: ${r.audioName}",color=Color(0xFFD5B36A))
                            Text(when(r.mode) {
                                "daily" -> "يوميًا الساعة ${r.startTime}"
                                "weekly" -> "أسبوعيًا يوم ${listOf("","الإثنين","الثلاثاء","الأربعاء","الخميس","الجمعة","السبت","الأحد")[r.dayOfWeek]} الساعة ${r.startTime}"
                                "monthly" -> "شهريًا يوم ${r.dayOfMonth} الساعة ${r.startTime}"
                                else -> "من ${r.startTime} إلى ${r.endTime} • كل ${r.intervalMinutes} دقيقة"
                            },color=Color.White)
                            Text("التسجيل يعاد تشغيله ${r.count} مرة في الموعد",color=Color.White)
                            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                TextButton(onClick={editingId=r.id;phrase=r.text;draftAudio=r.audio;draftName=r.audioName;startTime=r.startTime;endTime=r.endTime;mode=r.mode;dayOfWeek=r.dayOfWeek;dayOfMonth=r.dayOfMonth;interval=r.intervalMinutes.toString();count=r.count.toString();message="تم تحميل التذكير للتعديل"}){Text("تعديل")}
                                TextButton(onClick={Media3PlaybackService.start(this@MainActivity,r.audio,r.text,r.count,prefs(this@MainActivity).getInt("playback_volume",80));message="بدأ اختبار الصوت والتشغيل الآن"}){Text("اختبار الآن")}
                                TextButton(onClick={val updated=reminders.map{if(it.id==r.id)it.copy(enabled=!it.enabled)else it};reminders=updated;saveReminders(this@MainActivity,updated)}){Text(if(r.enabled)"إيقاف التذكير" else "تفعيل التذكير")}
                                TextButton(onClick={reminders=reminders.filterNot{it.id==r.id};saveReminders(this@MainActivity,reminders)}){Text("حذف")}
                            }
                        }
                    }
                }
            }
            } else {
                Box(Modifier.weight(1f).fillMaxWidth(),contentAlignment=androidx.compose.ui.Alignment.Center) {
                    when(selectedSection) {
                        "الأذكار" -> AdhkarLibraryScreen(Modifier.fillMaxSize()) { audio, name ->
                            draftAudio=audio
                            draftName=name
                            phrase=name.substringBefore(" - ").ifBlank { "تسجيل أذكار" }
                            selectedSection="الرئيسية"
                            message="تم اختيار التسجيل. اضبط وقت التذكير ثم احفظه."
                        }
                        "القرآن" -> QuranScreen(Modifier.fillMaxSize())
                        "السبحة" -> TasbihScreen(Modifier.fillMaxSize())
                        "المساعد" -> OfflineAssistantScreen(Modifier.fillMaxSize())
                        "الأحاديث" -> HadithScreen(Modifier.fillMaxSize())
                        "المزيد" -> LazyColumn(Modifier.fillMaxSize(),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                            item { Text("المزيد والإعدادات",fontSize=24.sp,color=Color(0xFFFFD98B),fontWeight=FontWeight.Bold) }
                            item {
                                Card(colors=CardDefaults.cardColors(containerColor=Color(0xFF17352B))) {
                                    Column(Modifier.fillMaxWidth().padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                                        Text("إعدادات الصوت",color=Color(0xFFD5B36A),fontSize=19.sp)
                                        Text("مستوى صوت التسجيلات: ${playbackVolume.toInt()}%",color=Color.White)
                                        Slider(value=playbackVolume,onValueChange={playbackVolume=it},valueRange=0f..100f,onValueChangeFinished={prefs(this@MainActivity).edit().putInt("playback_volume",playbackVolume.toInt()).apply()})
                                    }
                                }
                            }
                            item {
                                Card(colors=CardDefaults.cardColors(containerColor=Color(0xFF17352B))) {
                                    Column(Modifier.fillMaxWidth().padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                                        Text("التذكيرات والعمل في الخلفية",color=Color(0xFFD5B36A),fontSize=19.sp)
                                        Text("الإشعارات: ${if(notificationsEnabled) "مسموحة" else "غير مسموحة"}",color=if(notificationsEnabled) Color(0xFF9BC6A4) else Color(0xFFFFB4AB))
                                        Text("المنبهات الدقيقة: ${if(exactAlarmsEnabled) "مسموحة" else "تحتاج تفعيلًا"}",color=if(exactAlarmsEnabled) Color(0xFF9BC6A4) else Color(0xFFFFB4AB))
                                        Text("استثناء البطارية: ${if(batteryExempt) "مفعّل" else "غير مفعّل"}",color=if(batteryExempt) Color(0xFF9BC6A4) else Color(0xFFFFB4AB))
                                        Button(onClick={
                                            if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED)
                                                notificationPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                                            else startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,packageName))
                                        },modifier=Modifier.fillMaxWidth()){Text(if(notificationsEnabled) "إعدادات الإشعارات" else "السماح بالإشعارات")}
                                        Button(onClick={
                                            if(Build.VERSION.SDK_INT>=31 && !getSystemService(AlarmManager::class.java).canScheduleExactAlarms()) {
                                                val i=Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).setData(Uri.parse("package:"+packageName))
                                                runCatching { exactAlarmLauncher.launch(i) }.onFailure { message="تعذر فتح إعداد المنبهات الدقيقة" }
                                            } else { permissionRefresh++;message="المنبهات الدقيقة مفعّلة بالفعل" }
                                        },modifier=Modifier.fillMaxWidth()){Text("إعداد المنبهات الدقيقة")}
                                        Button(onClick={
                                            val pm=getSystemService(PowerManager::class.java)
                                            if(Build.VERSION.SDK_INT>=23 && !pm.isIgnoringBatteryOptimizations(packageName)) {
                                                val i=Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).setData(Uri.parse("package:"+packageName))
                                                runCatching { batteryOptimizationLauncher.launch(i) }.onFailure { batteryOptimizationLauncher.launch(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
                                            } else message="التطبيق مستثنى بالفعل من تحسين البطارية"
                                        },modifier=Modifier.fillMaxWidth()){Text("السماح بالعمل دون تحسين البطارية")}
                                        Text("على هواتف POCO وXiaomi، راجع أيضًا التشغيل التلقائي وعدم تقييد البطارية من إعدادات النظام.",color=Color.White,fontSize=12.sp)
                                    }
                                }
                            }
                            item {
                                Card(colors=CardDefaults.cardColors(containerColor=Color(0xFF17352B))) {
                                    Column(Modifier.fillMaxWidth().padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                                        Text("جدول النشاط والنوم",color=Color(0xFFD5B36A),fontSize=19.sp)
                                        TimeSelectField("إعادة التفعيل صباحًا",morning){morning=it}
                                        TimeSelectField("إيقاف وقت النوم",sleep){sleep=it}
                                        Button(onClick={
                                            val m=parseTime(morning);val s=parseTime(sleep)
                                            if(m==null||s==null)message="حدد وقتًا صحيحًا"
                                            else if(m==s)message="وقت الاستيقاظ والنوم لازم يكونوا مختلفين"
                                            else {prefs(this@MainActivity).edit().putString("morning",morning).putString("sleep",sleep).apply();ReminderScheduler.syncActiveWindow(this@MainActivity);ReminderScheduler.powerTimes(this@MainActivity);ReminderScheduler.reschedule(this@MainActivity,readReminders(this@MainActivity));message="تم حفظ مواعيد النوم والاستيقاظ"}
                                        },modifier=Modifier.fillMaxWidth()){Text("حفظ مواعيد النوم")}
                                    }
                                }
                            }
                            item {
                                Card(colors=CardDefaults.cardColors(containerColor=Color(0xFF17352B))) {
                                    Column(Modifier.fillMaxWidth().padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                                        Text("مكتبة الأذكار",color=Color(0xFFD5B36A),fontSize=19.sp)
                                        Text("أذكار الصباح والمساء والنوم وبعد الصلاة، مع تسجيلات متعددة قابلة للتنزيل.",color=Color.White)
                                        Button(onClick={navigationHistory.add(selectedSection);selectedSection="الأذكار"},modifier=Modifier.fillMaxWidth()){Text("فتح مكتبة الأذكار")}
                                    }
                                }
                            }
                            item {
                                Card(colors=CardDefaults.cardColors(containerColor=Color(0xFF17352B))) {
                                    Column(Modifier.fillMaxWidth().padding(14.dp)) {
                                        Text("المساعد الذكي",color=Color(0xFFD5B36A),fontSize=19.sp)
                                        Text("إنشاء جدول ورد يومي بالأوامر العربية دون اتصال.",color=Color.White)
                                        Button(onClick={navigationHistory.add(selectedSection);selectedSection="المساعد"},modifier=Modifier.fillMaxWidth()){Text("فتح المساعد الذكي")}
                                    }
                                }
                            }
                        }
                        else -> Text("اختر قسمًا من شريط التنقل",fontSize=20.sp,color=Color(0xFFFFD98B))
                    }
                }
            }
            }
            if(message.isNotBlank())Text(message,color=Color(0xFF9BC6A4),modifier=Modifier.padding(6.dp))
            NavigationBar(containerColor=Color(0xFF102B21)) {
                listOf("الرئيسية","القرآن","السبحة","الأحاديث","المزيد").forEach { item ->
                    NavigationBarItem(selected=selectedSection==item,onClick={
                        if(selectedSection!=item) navigationHistory.add(selectedSection)
                        selectedSection=item
                    },
                        icon={Text(when(item){"الرئيسية"->"⌂";"القرآن"->"۞";"السبحة"->"◉";"الأحاديث"->"✦";else->"⋯"},fontSize=20.sp)},
                        label={Text(item,fontSize=11.sp)},alwaysShowLabel=true)
                }
            }
        }
    }
