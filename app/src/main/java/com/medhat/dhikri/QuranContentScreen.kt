package com.medhat.dhikri

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext

private data class QuranAyah(val surah:Int,val ayah:Int,val text:String)

private val quranSurahNames = listOf(
    "الفاتحة","البقرة","آل عمران","النساء","المائدة","الأنعام","الأعراف","الأنفال","التوبة","يونس",
    "هود","يوسف","الرعد","إبراهيم","الحجر","النحل","الإسراء","الكهف","مريم","طه",
    "الأنبياء","الحج","المؤمنون","النور","الفرقان","الشعراء","النمل","القصص","العنكبوت","الروم",
    "لقمان","السجدة","الأحزاب","سبأ","فاطر","يس","الصافات","ص","الزمر","غافر",
    "فصلت","الشورى","الزخرف","الدخان","الجاثية","الأحقاف","محمد","الفتح","الحجرات","ق",
    "الذاريات","الطور","النجم","القمر","الرحمن","الواقعة","الحديد","المجادلة","الحشر","الممتحنة",
    "الصف","الجمعة","المنافقون","التغابن","الطلاق","التحريم","الملك","القلم","الحاقة","المعارج",
    "نوح","الجن","المزمل","المدثر","القيامة","الإنسان","المرسلات","النبأ","النازعات","عبس",
    "التكوير","الانفطار","المطففين","الانشقاق","البروج","الطارق","الأعلى","الغاشية","الفجر","البلد",
    "الشمس","الليل","الضحى","الشرح","التين","العلق","القدر","البينة","الزلزلة","العاديات",
    "القارعة","التكاثر","العصر","الهمزة","الفيل","قريش","الماعون","الكوثر","الكافرون","النصر",
    "المسد","الإخلاص","الفلق","الناس"
)

private fun loadQuranAyat(context: android.content.Context): List<QuranAyah> {
    val raw = context.assets.open("quran-uthmani.txt").bufferedReader(Charsets.UTF_8).use { it.readLines() }
    val result = ArrayList<QuranAyah>(6236)
    raw.forEach { line ->
        val parts = line.trim().split("|", limit = 3)
        if (parts.size == 3) {
            val surah = parts[0].toIntOrNull()
            val ayah = parts[1].toIntOrNull()
            if (surah != null && surah in 1..114 && ayah != null && ayah > 0 && parts[2].isNotBlank()) {
                result.add(QuranAyah(surah, ayah, parts[2]))
            }
        }
    }
    check(result.size == 6236) { "Quran asset integrity check failed: expected 6236 ayat, found ${result.size}" }
    return result
}

@Composable
internal fun QuranScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val ayat = remember { runCatching { loadQuranAyat(context) }.getOrNull().orEmpty() }
    var selectedSurah by remember { mutableIntStateOf(1) }
    var search by remember { mutableStateOf("") }
    val filtered = remember(ayat, selectedSurah, search) {
        if (search.isBlank()) ayat.filter { it.surah == selectedSurah }
        else ayat.filter { it.text.contains(search.trim(), ignoreCase = false) }
    }

    Column(modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("القرآن الكريم", color = Color(0xFFFFD98B), fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text("بالرسم العثماني • رواية حفص • يعمل دون إنترنت", color = Color.LightGray, fontSize = 12.sp)
        if (ayat.isEmpty()) {
            Text("تعذر تحميل نص القرآن داخل التطبيق. تحقق من اكتمال تنزيل ملف Tanzil ثم أعد بناء التطبيق.", color = Color(0xFFFFAB91))
        } else {
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                placeholder = { Text("ابحث في آيات القرآن") }
            )
            if (search.isBlank()) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    quranSurahNames.forEachIndexed { index, name ->
                        Surface(
                            color = if (selectedSurah == index + 1) Color(0xFF9B7A3B) else Color(0xFF17352B),
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.clickable { selectedSurah = index + 1 }
                        ) {
                            Text(name, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp), color = Color.White, fontSize = 13.sp)
                        }
                    }
                }
            } else {
                Text("نتائج البحث: ${filtered.size}", color = Color(0xFFD5B36A), fontSize = 12.sp)
            }
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (search.isBlank()) {
                    item {
                        Text("سورة ${quranSurahNames[selectedSurah - 1]}", color = Color(0xFFFFD98B), fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    }
                }
                items(filtered, key = { "${it.surah}:${it.ayah}" }) { verse ->
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF17352B))) {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            Text(verse.text, color = Color(0xFFFFF4D6), fontSize = 22.sp, lineHeight = 40.sp, textAlign = TextAlign.Right, modifier = Modifier.fillMaxWidth())
                            Text("${quranSurahNames[verse.surah - 1]} • آية ${verse.ayah}", color = Color(0xFF9BC6A4), fontSize = 12.sp)
                        }
                    }
                }
            }
        }
        Text("النص من Tanzil — https://tanzil.net — يُرجى الحفاظ على النص كما هو وفق شروط المصدر.", color = Color(0xFFD5B36A), fontSize = 10.sp)
    }
}
