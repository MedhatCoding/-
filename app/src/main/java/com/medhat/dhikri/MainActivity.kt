package com.medhat.dhikri

import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

private data class Dhikr(val text: String, val defaultCount: Int)
private val presets = listOf(
    Dhikr("سُبْحَانَ اللَّهِ", 33),
    Dhikr("الْحَمْدُ لِلَّهِ", 33),
    Dhikr("اللَّهُ أَكْبَرُ", 34),
    Dhikr("أَسْتَغْفِرُ اللَّهَ", 100),
    Dhikr("اللَّهُمَّ صَلِّ وَسَلِّمْ عَلَى نَبِيِّنَا مُحَمَّد", 100),
    Dhikr("لَا إِلَهَ إِلَّا اللَّهُ", 100)
)

class MainActivity : ComponentActivity(), TextToSpeech.OnInitListener {
    private var tts: TextToSpeech? = null
    private var ready = false
    private var active = mutableStateOf(false)
    private var paused = mutableStateOf(false)
    private var spoken = mutableIntStateOf(0)
    private var target = mutableIntStateOf(33)
    private var phrase = mutableStateOf(presets[0].text)
    private var voiceError = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tts = TextToSpeech(this, this)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                primary = Color(0xFFD5B36A),
                secondary = Color(0xFF9BC6A4),
                background = Color(0xFF0D211B),
                surface = Color(0xFF17352B)
            )) {
                DhikriScreen()
            }
        }
    }

    override fun onInit(status: Int) {
        ready = status == TextToSpeech.SUCCESS
        if (ready) {
            val result = tts?.setLanguage(Locale("ar"))
            if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                voiceError.value = "الصوت العربي غير متاح على الجهاز. ثبّت بيانات تحويل النص إلى كلام باللغة العربية."
            }
        } else voiceError.value = "تعذر تشغيل محرك الصوت على الجهاز."
    }

    private fun speakNext() {
        if (!active.value || paused.value) return
        if (spoken.intValue >= target.intValue) {
            active.value = false
            return
        }
        if (!ready) {
            voiceError.value = "محرك الصوت لم يجهز بعد."
            active.value = false
            return
        }
        val id = "dhikr-${spoken.intValue}"
        tts?.speak(phrase.value, TextToSpeech.QUEUE_FLUSH, null, id)
    }

    private fun start() {
        if (!ready) {
            voiceError.value = "انتظر حتى يجهز الصوت."
            return
        }
        if (spoken.intValue >= target.intValue) spoken.intValue = 0
        active.value = true
        paused.value = false
        speakNext()
    }

    private fun pause() {
        paused.value = true
        tts?.stop()
    }

    private fun stop() {
        tts?.stop()
        active.value = false
        paused.value = false
        spoken.intValue = 0
    }

    @Composable
    private fun DhikriScreen() {
        var countText by remember { mutableStateOf("33") }
        var customText by remember { mutableStateOf("") }
        val currentPhrase by phrase
        val currentCount by spoken
        val total by target
        val isActive by active
        val isPaused by paused
        val error by voiceError

        DisposableEffect(Unit) {
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) {
                    runOnUiThread {
                        if (active.value && !paused.value) {
                            spoken.intValue += 1
                            if (spoken.intValue >= target.intValue) active.value = false else speakNext()
                        }
                    }
                }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    runOnUiThread { voiceError.value = "حدث خطأ أثناء تشغيل الذكر." ; active.value = false }
                }
            })
            onDispose { }
        }

        Column(
            Modifier.fillMaxSize().background(Color(0xFF0D211B)).verticalScroll(rememberScrollState()).padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(18.dp))
            Text("ذِكري", color = Color(0xFFD5B36A), fontSize = 34.sp, fontWeight = FontWeight.Bold)
            Text("رفيق الذكر والطمأنينة", color = Color(0xFFB8C9BE), fontSize = 14.sp)
            Spacer(Modifier.height(28.dp))
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF17352B)), shape = RoundedCornerShape(24.dp)) {
                Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("الورد الحالي", color = Color(0xFFB8C9BE))
                    Spacer(Modifier.height(14.dp))
                    Text(currentPhrase, color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(20.dp))
                    Text("$currentCount / $total", color = Color(0xFFD5B36A), fontSize = 38.sp, fontWeight = FontWeight.Bold)
                    LinearProgressIndicator(
                        progress = { if (total > 0) currentCount.toFloat() / total else 0f },
                        modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
                        color = Color(0xFFD5B36A),
                        trackColor = Color(0xFF315447)
                    )
                }
            }
            Spacer(Modifier.height(22.dp))
            Text("اختر الذكر", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.Start))
            Spacer(Modifier.height(10.dp))
            presets.forEach { item ->
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 4.dp)
                        .background(if (currentPhrase == item.text) Color(0xFF315447) else Color(0xFF17352B), RoundedCornerShape(14.dp))
                        .clickable {
                            stop()
                            phrase.value = item.text
                            target.intValue = item.defaultCount
                            countText = item.defaultCount.toString()
                        }.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(item.text, color = Color.White, modifier = Modifier.weight(1f), fontSize = 17.sp)
                    Text(item.defaultCount.toString(), color = Color(0xFFD5B36A), fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.height(16.dp))
            OutlinedTextField(
                value = customText, onValueChange = { customText = it },
                label = { Text("أو اكتب ذكرًا مخصصًا") }, modifier = Modifier.fillMaxWidth(),
                singleLine = false
            )
            OutlinedTextField(
                value = countText, onValueChange = { countText = it.filter(Char::isDigit).take(6) },
                label = { Text("عدد مرات التكرار") }, modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            Button(
                onClick = {
                    val n = countText.toIntOrNull()
                    if (!customText.isBlank() && n != null && n in 1..999999) {
                        stop(); phrase.value = customText.trim(); target.intValue = n
                    } else if (n != null && n in 1..999999) target.intValue = n
                },
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF315447))
            ) { Text("تطبيق الورد") }
            Spacer(Modifier.height(18.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { start() }, modifier = Modifier.weight(1f), enabled = !isActive || isPaused) { Text("ابدأ") }
                Button(onClick = { if (isPaused) { paused.value = false; active.value = true; speakNext() } else pause() },
                    modifier = Modifier.weight(1f), enabled = isActive) { Text(if (isPaused) "استئناف" else "إيقاف مؤقت") }
                OutlinedButton(onClick = { stop() }, modifier = Modifier.weight(1f)) { Text("إنهاء") }
            }
            if (currentCount == total && total > 0) Text("اكتمل الورد، تقبّل الله", color = Color(0xFF9BC6A4), modifier = Modifier.padding(14.dp))
            if (error != null) Text(error!!, color = Color(0xFFFFB4AB), modifier = Modifier.padding(top = 12.dp), textAlign = TextAlign.Center)
            Spacer(Modifier.height(24.dp))
        }
    }

    override fun onDestroy() {
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }
}
