package com.medhat.dhikri

import android.app.*
import android.content.*
import android.media.MediaPlayer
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
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import android.app.TimePickerDialog
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

private const val PREFS = "dhikri_settings"
data class Reminder(val id:Int,val text:String,val audio:String,val audioName:String,val startTime:String,val intervalMinutes:Int,val count:Int,val enabled:Boolean=true,val mode:String="interval")
private fun prefs(c:Context)=c.getSharedPreferences(PREFS,Context.MODE_PRIVATE)

private fun readReminders(c:Context):List<Reminder> {
    val a=runCatching { JSONArray(prefs(c).getString("reminders","[]")) }.getOrNull() ?: JSONArray()
    return (0 until a.length()).mapNotNull { i -> runCatching {
        val o=a.getJSONObject(i)
        Reminder(o.getInt("id"),o.optString("text","ذكر"),o.optString("audio",""),o.optString("audioName","تسجيل صوتي"),
            o.optString("startTime","08:00"),o.optInt("intervalMinutes",o.optInt("minutes",30)).coerceAtLeast(1),
            o.optInt("count",1).coerceAtLeast(1),o.optBoolean("enabled",true),o.optString("mode","interval"))
    }.getOrNull() }
}
private fun saveReminders(c:Context,list:List<Reminder>) {
    val previousIds=readReminders(c).map { it.id }.toSet()
    val currentIds=list.map { it.id }.toSet()
    (previousIds-currentIds).forEach { ReminderScheduler.cancel(c,it) }
    val a=JSONArray()
    list.forEach { r -> a.put(JSONObject().put("id",r.id).put("text",r.text).put("audio",r.audio).put("audioName",r.audioName)
        .put("startTime",r.startTime).put("intervalMinutes",r.intervalMinutes).put("count",r.count).put("enabled",r.enabled).put("mode",r.mode)) }
    prefs(c).edit().putString("reminders",a.toString()).apply()
    ReminderScheduler.reschedule(c,list)
}
private fun parseTime(v:String):Pair<Int,Int>? {
    val p=v.trim().split(":"); if(p.size!=2)return null
    val h=p[0].toIntOrNull()?:return null; val m=p[1].toIntOrNull()?:return null
    return if(h in 0..23 && m in 0..59) h to m else null
}
private fun reminderIntent(c:Context,id:Int)=Intent(c,ReminderReceiver::class.java).setAction("reminder").putExtra("reminderId",id)

private fun reminderMinutesForToday(c:Context,r:Reminder):List<Int> {
    val startOfDay=Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY,0);set(Calendar.MINUTE,0);set(Calendar.SECOND,0);set(Calendar.MILLISECOND,0)
    }
    val dayStart=startOfDay.timeInMillis
    val dayEnd=(startOfDay.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR,1) }.timeInMillis
    val parsed=parseTime(r.startTime) ?: return emptyList()
    if(r.mode=="daily") return listOf(parsed.first*60+parsed.second)
    val intervalMillis=r.intervalMinutes.coerceAtLeast(1).toLong()*60_000L
    val stored=prefs(c).getLong("interval_anchor_${r.id}",0L)
    val anchor=if(stored>0L) stored else (startOfDay.clone() as Calendar).apply {
        set(Calendar.HOUR_OF_DAY,parsed.first);set(Calendar.MINUTE,parsed.second)
    }.timeInMillis
    var tick=anchor
    if(tick<dayStart) {
        val elapsed=dayStart-tick
        tick += ((elapsed+intervalMillis-1L)/intervalMillis)*intervalMillis
    }
    val result=mutableListOf<Int>()
    while(tick<dayEnd) {
        val point=Calendar.getInstance().apply { timeInMillis=tick }
        result += point.get(Calendar.HOUR_OF_DAY)*60+point.get(Calendar.MINUTE)
        tick += intervalMillis
    }
    return result
}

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
    fun syncActiveWindow(c:Context) {
        val morning=parseTime(prefs(c).getString("morning","07:00")?:"07:00") ?: (7 to 0)
        val sleep=parseTime(prefs(c).getString("sleep","23:00")?:"23:00") ?: (23 to 0)
        val now=Calendar.getInstance()
        val minute=now.get(Calendar.HOUR_OF_DAY)*60+now.get(Calendar.MINUTE)
        val morningMinute=morning.first*60+morning.second
        val sleepMinute=sleep.first*60+sleep.second
        val active=ReminderTimeCalculator.isWithinActiveWindow(minute,morningMinute,sleepMinute)
        prefs(c).edit().putBoolean("active",active).apply()
    }
    fun powerTimes(c:Context) {
        parseTime(prefs(c).getString("morning","07:00")?:"07:00")?.let { daily(c,9001,"morning",it.first,it.second) }
        parseTime(prefs(c).getString("sleep","23:00")?:"23:00")?.let { daily(c,9002,"sleep",it.first,it.second) }
    }
    private fun intervalNext(c:Context,r:Reminder,now:Long):Long {
        val settings=prefs(c)
        val zone=java.time.ZoneId.systemDefault()
        val anchorKey="interval_anchor_${r.id}"
        val startKey="interval_start_${r.id}"
        val zoneKey="interval_zone_${r.id}"
        val modeKey="interval_mode_${r.id}"
        val storedAnchor=settings.getLong(anchorKey,0L)
        val valid=storedAnchor>0L &&
            settings.getString(startKey,null)==r.startTime &&
            settings.getString(zoneKey,null)==zone.id &&
            settings.getString(modeKey,null)==r.mode
        val anchor=if(valid) storedAnchor else {
            ReminderTimeCalculator.anchorForToday(now,r.startTime,zone).also {
                settings.edit().putLong(anchorKey,it).putString(startKey,r.startTime)
                    .putString(zoneKey,zone.id).putString(modeKey,r.mode).apply()
            }
        }
        return ReminderTimeCalculator.nextInterval(now,anchor,r.intervalMinutes.coerceAtLeast(1))
    }
    fun reschedule(c:Context,list:List<Reminder>) {
        val am=c.getSystemService(AlarmManager::class.java)
        list.forEach { r ->
            val pi=PendingIntent.getBroadcast(c,r.id,reminderIntent(c,r.id),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            am.cancel(pi)
            if(prefs(c).getBoolean("active",true) && r.enabled && r.audio.isNotBlank()) {
                val now=System.currentTimeMillis()
                val nextAt = if (r.mode == "daily") {
                    clearIntervalAnchor(c,r.id)
                    ReminderTimeCalculator.nextDaily(now,r.startTime,java.time.ZoneId.systemDefault())
                } else {
                    intervalNext(c,r,now)
                }
                schedule(c,r.id,reminderIntent(c,r.id),nextAt)
            }
        }
    }
    fun scheduleNext(c:Context,r:Reminder) {
        if(!prefs(c).getBoolean("active",true)||!r.enabled)return
        val now=System.currentTimeMillis()
        val nextAt = if (r.mode == "daily") {
            clearIntervalAnchor(c,r.id)
            ReminderTimeCalculator.nextDaily(now,r.startTime,java.time.ZoneId.systemDefault())
        } else {
            intervalNext(c,r,now)
        }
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
    @Composable private fun DailyTimeline(reminders:List<Reminder>,morning:String,sleep:String) {
        val scroll=rememberScrollState()
        val hourWidth=72.dp
        val fullWidth=hourWidth*24
        val now=Calendar.getInstance()
        val currentMinute=now.get(Calendar.HOUR_OF_DAY)*60+now.get(Calendar.MINUTE)
        Card(colors=CardDefaults.cardColors(containerColor=Color(0xFF17352B))) {
            Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                Text("خريطة اليوم — 24 ساعة",color=Color(0xFFD5B36A),fontSize=20.sp)
                Text("اسحب أفقيًا لمشاهدة اليوم كاملًا. كل نقطة تمثل موعد تشغيل، والنقاط المتقاربة تكشف التداخل.",color=Color.White,fontSize=13.sp)
                Row(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    Text("● مواعيد التذكير",color=Color(0xFFFFD166),fontSize=12.sp)
                    Text("● رمادي: متوقف/وقت النوم",color=Color.LightGray,fontSize=12.sp)
                    Text("│ الوقت الحالي",color=Color(0xFF80CBC4),fontSize=12.sp)
                    Text("│ الاستيقاظ",color=Color(0xFF9BC6A4),fontSize=12.sp)
                    Text("│ النوم",color=Color(0xFFFF8A80),fontSize=12.sp)
                }
                Column(Modifier.horizontalScroll(scroll)) {
                    Row(Modifier.width(fullWidth)) {
                        for(hour in 0..23) {
                            Box(Modifier.width(hourWidth).height(30.dp)) {
                                Text(String.format("%02d:00",hour),color=Color.White,fontSize=11.sp,modifier=Modifier.align(Alignment.TopStart))
                                Box(Modifier.align(Alignment.BottomStart).width(1.dp).height(8.dp).background(Color.LightGray))
                            }
                        }
                    }
                    reminders.forEach { reminder ->
                        Column(Modifier.width(fullWidth).padding(top=5.dp,bottom=7.dp)) {
                            Text(reminder.text,color=Color.White,fontSize=13.sp)
                            val wake=parseTime(morning)
                            val bedtime=parseTime(sleep)
                            val occurrences=reminderMinutesForToday(this@MainActivity,reminder)
                            val wakeMinute=wake?.let { it.first*60+it.second } ?: 7*60
                            val sleepMinute=bedtime?.let { it.first*60+it.second } ?: 23*60
                            Canvas(Modifier.width(fullWidth).height(30.dp)) {
                                val centerY=size.height/2f
                                drawLine(Color(0xFF25483C),Offset(0f,centerY),Offset(size.width,centerY),strokeWidth=8.dp.toPx())
                                for(hour in 0..24) {
                                    val x=size.width*hour/24f
                                    drawLine(Color(0xFF547064),Offset(x,0f),Offset(x,size.height),strokeWidth=1.dp.toPx())
                                }
                                occurrences.forEach { minute ->
                                    val inActiveWindow=ReminderTimeCalculator.isWithinActiveWindow(minute,wakeMinute,sleepMinute)
                                    val markerColor=if(reminder.enabled && inActiveWindow) Color(0xFFFFD166) else Color(0xFF81918A)
                                    drawCircle(markerColor,radius=5.dp.toPx(),center=Offset(size.width*minute/1440f,centerY))
                                }
                                fun mark(time:Pair<Int,Int>?,color:Color) {
                                    if(time!=null) {
                                        val minute=time.first*60+time.second
                                        val x=size.width*minute/1440f
                                        drawLine(color,Offset(x,0f),Offset(x,size.height),strokeWidth=2.dp.toPx())
                                    }
                                }
                                mark(wake,Color(0xFF9BC6A4))
                                mark(bedtime,Color(0xFFFF8A80))
                                val nowX=size.width*currentMinute/1440f
                                drawLine(Color(0xFF80CBC4),Offset(nowX,0f),Offset(nowX,size.height),strokeWidth=2.dp.toPx())
                            }
                            }
                        }
                    }
                    if(reminders.isEmpty()) Text("أضف تذكيرًا ليظهر على خريطة اليوم.",color=Color.LightGray,modifier=Modifier.padding(12.dp))
                }
                Text("عدد النقاط يوضح مرات بدء التسجيل خلال اليوم؛ عدد مرات إعادة التسجيل في الموعد يظهر في بطاقة كل تذكير.",color=Color.LightGray,fontSize=12.sp)
            }
        }
    }

    @Composable private fun AppScreen() {
        var phrase by remember { mutableStateOf("سُبْحَانَ اللَّهِ") }
        var draftAudio by remember { mutableStateOf("") }
        var draftName by remember { mutableStateOf("لم يتم اختيار تسجيل لهذا التذكير") }
        var startTime by remember { mutableStateOf("08:00") }
        var mode by remember { mutableStateOf("interval") }
        var interval by remember { mutableStateOf("30") }
        var count by remember { mutableStateOf("33") }
        var playbackVolume by remember { mutableFloatStateOf(prefs(this).getInt("playback_volume",80).toFloat()) }
        var morning by remember { mutableStateOf(prefs(this).getString("morning","07:00")?:"07:00") }
        var sleep by remember { mutableStateOf(prefs(this).getString("sleep","23:00")?:"23:00") }
        var reminders by remember { mutableStateOf(readReminders(this)) }
        var message by remember { mutableStateOf("") }
        var editingReminder by remember { mutableStateOf<Reminder?>(null) }
        var editStart by remember { mutableStateOf("08:00") }
        var editInterval by remember { mutableStateOf("30") }
        var editCount by remember { mutableStateOf("1") }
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
        Column(Modifier.fillMaxSize().background(Color(0xFF0D211B)).padding(16.dp)) {
            Text("ذِكري",fontSize=30.sp,color=Color(0xFFD5B36A))
            Text("كل تذكير يشغّل التسجيل الصوتي الذي تختاره له",color=Color.White)
            LazyColumn(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                item {
                    Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Card(colors=CardDefaults.cardColors(containerColor=Color(0xFF17352B))) {
                Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(7.dp)) {
                    Text("مستوى صوت التسجيلات",color=Color(0xFFD5B36A),fontSize=18.sp)
                    Text("${playbackVolume.toInt()}%",color=Color.White)
                    Slider(value=playbackVolume,onValueChange={playbackVolume=it},valueRange=0f..100f,onValueChangeFinished={prefs(this@MainActivity).edit().putInt("playback_volume",playbackVolume.toInt()).apply()})
                    Text("يتحكم هذا المستوى في صوت التسجيلات. التشغيل يستخدم قناة صوت المنبّه، وليس مستوى صوت الإشعارات أو الرنين.",color=Color.White,fontSize=13.sp)
                }
            }
            Card(colors=CardDefaults.cardColors(containerColor=Color(0xFF17352B))) {
                Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(7.dp)) {
                    Text("حالة الصلاحيات واستمرار التشغيل",color=Color(0xFFD5B36A),fontSize=19.sp)
                    Text("الإشعارات: ${if(notificationsEnabled) "مسموحة" else "غير مسموحة"}",color=if(notificationsEnabled) Color(0xFF9BC6A4) else Color(0xFFFFB4AB))
                    Text("المنبهات الدقيقة: ${if(exactAlarmsEnabled) "مسموحة" else "تحتاج تفعيلًا"}",color=if(exactAlarmsEnabled) Color(0xFF9BC6A4) else Color(0xFFFFB4AB))
                    Text("استثناء البطارية: ${if(batteryExempt) "مفعّل" else "غير مفعّل"}",color=if(batteryExempt) Color(0xFF9BC6A4) else Color(0xFFFFB4AB))
                    Button(onClick={
                        if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED)
                            notificationPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                        else {
                            val i=Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,packageName)
                            runCatching { startActivity(i) }.onFailure { message="تعذر فتح إعدادات الإشعارات" }
                        }
                    },modifier=Modifier.fillMaxWidth()){Text(if(notificationsEnabled) "إعدادات الإشعارات" else "السماح بالإشعارات")}
                    Text("على هواتف Xiaomi وPOCO: فعّل التشغيل التلقائي، واختر عدم تقييد البطارية، واقفل التطبيق في شاشة التطبيقات الأخيرة. هذه إعدادات من النظام ولا يستطيع التطبيق تفعيلها بنفسه.",color=Color.White,fontSize=13.sp)
                    Button(onClick={
                        if(Build.VERSION.SDK_INT>=31 && !getSystemService(AlarmManager::class.java).canScheduleExactAlarms()) {
                            val i=Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).setData(Uri.parse("package:"+packageName))
                            runCatching { exactAlarmLauncher.launch(i) }.onFailure { exactAlarmLauncher.launch(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).setData(Uri.parse("package:"+packageName))) }
                        } else { permissionRefresh++; message="المنبهات الدقيقة مفعّلة بالفعل" }
                    },modifier=Modifier.fillMaxWidth()){Text("تفعيل المنبهات الدقيقة")}
                }
            }
            Button(onClick={
                val pm=getSystemService(PowerManager::class.java)
                if(Build.VERSION.SDK_INT>=23 && !pm.isIgnoringBatteryOptimizations(packageName)) {
                    val i=Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).setData(Uri.parse("package:"+packageName))
                    runCatching { batteryOptimizationLauncher.launch(i) }.onFailure { batteryOptimizationLauncher.launch(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
                } else message="التطبيق مستثنى بالفعل من تحسين البطارية"
            },modifier=Modifier.fillMaxWidth()){Text("السماح بالعمل دون تحسين البطارية")}

                    }
                }
                item {
                    Card(colors=CardDefaults.cardColors(containerColor=Color(0xFF17352B))) {
                        Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                            Text("إضافة تذكير مستقل",color=Color(0xFFD5B36A),fontSize=20.sp)
                            OutlinedTextField(phrase,{phrase=it},label={Text("اسم التذكير (للعرض فقط، لن يتم نطقه)")},modifier=Modifier.fillMaxWidth())
                            Text("اختر التسجيل الذي سيُشغَّل لهذا التذكير",color=Color.White)
                            Text(draftName,color=Color(0xFFD5B36A))
                            Button(onClick={picker.launch(arrayOf("audio/*"))},modifier=Modifier.fillMaxWidth()){Text("اختيار تسجيل من الهاتف")}
                            TimeSelectField("وقت التشغيل",startTime){startTime=it}
                            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) { FilterChip(selected=mode=="daily",onClick={mode="daily"},label={Text("مرة يوميًا")}); FilterChip(selected=mode=="interval",onClick={mode="interval"},label={Text("تكرار دوري")}) }
                            if(mode=="interval") OutlinedTextField(interval,{interval=it.filter(Char::isDigit).take(5)},label={Text("الفاصل بالدقائق")},modifier=Modifier.fillMaxWidth())
                            OutlinedTextField(count,{count=it.filter(Char::isDigit).take(5)},label={Text("عدد مرات تشغيل التسجيل في كل موعد (مثلاً 70)")},modifier=Modifier.fillMaxWidth())
                            Button(onClick={
                                val t=parseTime(startTime);val every=interval.toIntOrNull();val n=count.toIntOrNull()
                                when {
                                    phrase.isBlank()->message="اكتب اسم الذكر"
                                    draftAudio.isBlank()->message="اختار تسجيلًا لهذا التذكير"
                                    t==null->message="اكتب الموعد بصيغة 24 ساعة مثل 08:30"
                                    mode=="interval"&&(every==null||every<1)->message="حدد فترة تكرار دقيقة واحدة على الأقل"
                                    n==null||n<1->message="حدد عدد مرات التشغيل"
                                    else->{
                                        val r=Reminder((System.currentTimeMillis()%2_000_000_000).toInt(),phrase.trim(),draftAudio,draftName,startTime,if(mode=="daily")1440 else every!!,n,mode=mode)
                                        reminders=reminders+r;saveReminders(this@MainActivity,reminders)
                                        phrase="سُبْحَانَ اللَّهِ";draftAudio="";draftName="لم يتم اختيار تسجيل لهذا التذكير";startTime="08:00";interval="30";count="33";mode="interval"
                                        message="تم حفظ التذكير بتسجيله ووقته وعدده المستقل"
                                    }
                                }
                            },modifier=Modifier.fillMaxWidth()){Text("＋ حفظ التذكير")}
                        }
                    }
                }
                item {
                    Card(colors=CardDefaults.cardColors(containerColor=Color(0xFF17352B))) {
                        Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                            Text("وقت تشغيل التطبيق والنوم",color=Color(0xFFD5B36A),fontSize=19.sp)
                            TimeSelectField("إعادة التفعيل صباحًا",morning){morning=it}
                            TimeSelectField("إيقاف وقت النوم",sleep){sleep=it}
                            Button(onClick={
                                val m=parseTime(morning);val s=parseTime(sleep)
                                if(m==null||s==null)message="اكتب الوقت بصيغة HH:mm"
                                else {prefs(this@MainActivity).edit().putString("morning",morning).putString("sleep",sleep).apply();ReminderScheduler.syncActiveWindow(this@MainActivity);ReminderScheduler.powerTimes(this@MainActivity);ReminderScheduler.reschedule(this@MainActivity,readReminders(this@MainActivity));message="تم حفظ مواعيد النوم والاستيقاظ وتحديث جدول التذكيرات"}
                            },modifier=Modifier.fillMaxWidth()){Text("حفظ مواعيد النوم")}
                        }
                    }
                }
                item { DailyTimeline(reminders,morning,sleep) }
                item { Text("التذكيرات المحفوظة (${reminders.size})",color=Color(0xFFD5B36A),fontSize=20.sp) }
                items(reminders,key={it.id}) { r ->
                    Card(colors=CardDefaults.cardColors(containerColor=Color(0xFF17352B))) {
                        Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                            Text(r.text,color=Color.White,fontSize=18.sp)
                            Text("التسجيل: ${r.audioName}",color=Color(0xFFD5B36A))
                            Text(if(r.mode=="daily") "يوميًا الساعة ${r.startTime} • تشغيل مرة واحدة يوميًا" else "بداية ${r.startTime} • كل ${r.intervalMinutes} دقيقة",color=Color.White)
                            Text("التسجيل يعاد تشغيله ${r.count} مرة متتابعة في كل موعد",color=Color.White)
                            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                TextButton(onClick={Media3PlaybackService.start(this@MainActivity,r.audio,r.text,r.count,prefs(this@MainActivity).getInt("playback_volume",80));message="بدأ اختبار الصوت والتشغيل الآن"}){Text("اختبار الآن")}
                                TextButton(onClick={editingReminder=r;editStart=r.startTime;editInterval=r.intervalMinutes.toString();editCount=r.count.toString()}){Text("تعديل")}
                                TextButton(onClick={val updated=reminders.map{if(it.id==r.id)it.copy(enabled=!it.enabled)else it};reminders=updated;saveReminders(this@MainActivity,updated)}){Text(if(r.enabled)"إيقاف التذكير" else "تفعيل التذكير")}
                                TextButton(onClick={reminders=reminders.filterNot{it.id==r.id};saveReminders(this@MainActivity,reminders)}){Text("حذف")}
                            }
                        }
                    }
                }
            }
            if(editingReminder!=null) {
                AlertDialog(
                    onDismissRequest={editingReminder=null},
                    title={Text("تعديل مواعيد ${editingReminder!!.text}")},
                    text={
                        Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                            TimeSelectField("وقت البداية",editStart){editStart=it}
                            if(editingReminder!!.mode=="interval") OutlinedTextField(editInterval,{editInterval=it.filter(Char::isDigit).take(5)},label={Text("الفاصل بالدقائق")})
                            OutlinedTextField(editCount,{editCount=it.filter(Char::isDigit).take(5)},label={Text("مرات تشغيل التسجيل في كل موعد")})
                        }
                    },
                    confirmButton={
                        TextButton(onClick={
                            val n=editCount.toIntOrNull()
                            val every=editInterval.toIntOrNull()
                            if(parseTime(editStart)==null||n==null||n<1||(editingReminder!!.mode=="interval"&&(every==null||every<1))) {
                                message="راجع وقت البداية والفاصل وعدد مرات التشغيل"
                            } else {
                                val target=editingReminder!!
                                val updated=reminders.map { item ->
                                    if(item.id==target.id) item.copy(startTime=editStart,intervalMinutes=if(item.mode=="daily")1440 else every!!,count=n) else item
                                }
                                reminders=updated
                                saveReminders(this@MainActivity,updated)
                                message="تم تعديل الجدول وعدد مرات التشغيل وإعادة جدولة التذكير"
                                editingReminder=null
                            }
                        }){Text("حفظ")}
                    },
                    dismissButton={TextButton(onClick={editingReminder=null}){Text("إلغاء")}}
                )
            }
            if(message.isNotBlank())Text(message,color=Color(0xFF9BC6A4),modifier=Modifier.padding(6.dp))
        }
    }
}
