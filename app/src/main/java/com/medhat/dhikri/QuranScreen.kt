package com.medhat.dhikri

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private data class QuranSurah(val number:Int,val name:String,val ayahCount:Int)
private data class QuranAyah(val surah:Int,val number:Int,val text:String,val bismillah:String? = null)

private val quranSurahs = listOf(
    "الفاتحة" to 7, "البقرة" to 286, "آل عمران" to 200, "النساء" to 176,
    "المائدة" to 120, "الأنعام" to 165, "الأعراف" to 206, "الأنفال" to 75,
    "التوبة" to 129, "يونس" to 109, "هود" to 123, "يوسف" to 111,
    "الرعد" to 43, "إبراهيم" to 52, "الحجر" to 99, "النحل" to 128,
    "الإسراء" to 111, "الكهف" to 110, "مريم" to 98, "طه" to 135,
    "الأنبياء" to 112, "الحج" to 78, "المؤمنون" to 118, "النور" to 64,
    "الفرقان" to 77, "الشعراء" to 227, "النمل" to 93, "القصص" to 88,
    "العنكبوت" to 69, "الروم" to 60, "لقمان" to 34, "السجدة" to 30,
    "الأحزاب" to 73, "سبأ" to 54, "فاطر" to 45, "يس" to 83,
    "الصافات" to 182, "ص" to 88, "الزمر" to 75, "غافر" to 85,
    "فصلت" to 54, "الشورى" to 53, "الزخرف" to 89, "الدخان" to 59,
    "الجاثية" to 37, "الأحقاف" to 35, "محمد" to 38, "الفتح" to 29,
    "الحجرات" to 18, "ق" to 45, "الذاريات" to 60, "الطور" to 49,
    "النجم" to 62, "القمر" to 55, "الرحمن" to 78, "الواقعة" to 96,
    "الحديد" to 29, "المجادلة" to 22, "الحشر" to 24, "الممتحنة" to 13,
    "الصف" to 14, "الجمعة" to 11, "المنافقون" to 11, "التغابن" to 18,
    "الطلاق" to 12, "التحريم" to 12, "الملك" to 30, "القلم" to 52,
    "الحاقة" to 52, "المعارج" to 44, "نوح" to 28, "الجن" to 28,
    "المزمل" to 20, "المدثر" to 56, "القيامة" to 40, "الإنسان" to 31,
    "المرسلات" to 50, "النبأ" to 40, "النازعات" to 46, "عبس" to 42,
    "التكوير" to 29, "الانفطار" to 19, "المطففين" to 36, "الانشقاق" to 25,
    "البروج" to 22, "الطارق" to 17, "الأعلى" to 19, "الغاشية" to 26,
    "الفجر" to 30, "البلد" to 20, "الشمس" to 15, "الليل" to 21,
    "الضحى" to 11, "الشرح" to 8, "التين" to 8, "العلق" to 19,
    "القدر" to 5, "البينة" to 8, "الزلزلة" to 8, "العاديات" to 11,
    "القارعة" to 11, "التكاثر" to 8, "العصر" to 3, "الهمزة" to 9,
    "الفيل" to 5, "قريش" to 4, "الماعون" to 7, "الكوثر" to 3,
    "الكافرون" to 6, "النصر" to 3, "المسد" to 5, "الإخلاص" to 4,
    "الفلق" to 5, "الناس" to 6
).mapIndexed { index, pair -> QuranSurah(index + 1, pair.first, pair.second) }

private fun readBundledQuran(context: android.content.Context): List<QuranAyah> {
    val lines = context.assets.open("quran-uthmani.txt").bufferedReader(Charsets.UTF_8).use { it.readLines() }
        .filter { it.isNotBlank() && !it.trimStart().startsWith("#") }
    require(lines.size == 6236) { "عدد آيات ملف القرآن غير مطابق للمصحف (المتوقع 6236)." }
    val result = ArrayList<QuranAyah>(6236)
    var lineIndex = 0
    val standardBismillah = "بِسْمِ ٱللَّهِ ٱلرَّحْمَٰنِ ٱلرَّحِيمِ"
    val mergedBehBismillah = "بِّسْمِ ٱللَّهِ ٱلرَّحْمَٰنِ ٱلرَّحِيمِ"
    quranSurahs.forEach { surah ->
        repeat(surah.ayahCount) { ayahIndex ->
            val originalLine = lines[lineIndex++]
            if (ayahIndex == 0 && surah.number != 1 && surah.number != 9) {
                val prefix = listOf(standardBismillah, mergedBehBismillah).firstOrNull { originalLine.startsWith(it) }
                    ?: error("تعذر تحديد البسملة الافتتاحية لسورة " + surah.number)
                result += QuranAyah(surah.number, ayahIndex + 1, originalLine.substring(prefix.length).trimStart(), prefix)
            } else {
                result += QuranAyah(surah.number, ayahIndex + 1, originalLine)
            }
        }
    }
    return result
}

@Composable
internal fun QuranScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val ayahs = remember(context) { runCatching { readBundledQuran(context) } }
    var selectedSurah by remember { mutableIntStateOf(1) }
    var query by remember { mutableStateOf("") }
    val filtered = remember(ayahs, selectedSurah, query) {
        ayahs.getOrNull()?.filter { ayah ->
            if (query.isBlank()) ayah.surah == selectedSurah
            else ayah.text.contains(query.trim()) ||
                quranSurahs[ayah.surah - 1].name.contains(query.trim())
        }.orEmpty()
    }

    Column(modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("القرآن الكريم", color = Color(0xFFFFD98B), fontSize = 25.sp, fontWeight = FontWeight.Bold)
        Text("المصحف بالرسم العثماني • يعمل دون إنترنت", color = Color.LightGray, fontSize = 12.sp)
        OutlinedTextField(
            value = query, onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("ابحث في الآيات أو السور") },
            singleLine = true
        )
        if (query.isBlank()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(quranSurahs) { surah ->
                    Surface(
                        color = if (selectedSurah == surah.number) Color(0xFF9B7A3B) else Color(0xFF17352B),
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.clickable { selectedSurah = surah.number }
                    ) {
                        Text(surah.name, modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp), color = Color.White, fontSize = 13.sp)
                    }
                }
            }
        } else {
            Text("نتائج البحث: " + filtered.size, color = Color(0xFFD5B36A), fontSize = 12.sp)
        }
        when {
            ayahs.isFailure -> Text(
                "تعذر تحميل نص القرآن المضمّن. أعد بناء التطبيق مع اتصال الإنترنت للتحقق من ملف Tanzil.",
                color = Color(0xFFFFAB91)
            )
            else -> LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (query.isBlank()) {
                    item {
                        Text(
                            quranSurahs[selectedSurah - 1].name + " • " + quranSurahs[selectedSurah - 1].ayahCount + " آية",
                            color = Color(0xFFFFD98B), fontSize = 18.sp, fontWeight = FontWeight.Bold
                        )
                    }
                }
                items(filtered, key = { it.surah.toString() + ":" + it.number }) { ayah ->
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF17352B))) {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (ayah.bismillah != null) {
                                Text(
                                    ayah.bismillah,
                                    modifier = Modifier.fillMaxWidth(),
                                    color = Color(0xFFD5B36A),
                                    fontSize = 21.sp,
                                    lineHeight = 38.sp,
                                    textAlign = TextAlign.Center
                                )
                            }
                            Text(
                                ayah.text,
                                modifier = Modifier.fillMaxWidth(),
                                color = Color(0xFFFFF4D6),
                                fontSize = 23.sp,
                                lineHeight = 42.sp,
                                textAlign = TextAlign.Right
                            )
                            Text(
                                "سورة " + quranSurahs[ayah.surah - 1].name + " • الآية " + ayah.number,
                                color = Color(0xFFD5B36A), fontSize = 12.sp
                            )
                        }
                    }
                }
            }
        }
        TextButton(onClick = {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://tanzil.net/")))
        }) { Text("مصدر النص والترخيص: Tanzil Project", color = Color(0xFFD5B36A)) }
    }
}

@Composable
internal fun HadithScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Column(
        modifier.fillMaxSize().padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("الأحاديث النبوية", color = Color(0xFFFFD98B), fontSize = 25.sp, fontWeight = FontWeight.Bold)
        Text("مصادر الحديث والتخريج", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        Text(
            "نعتمد على مصدر موثق، ولا نعرض حديثًا أو درجة صحة دون مرجع. النسخة الحالية تفتح المجموعات الأصلية؛ تفعيل القراءة دون إنترنت يتطلب موافقة API رسمية من Sunnah.com، لأن الموقع لا يسمح بنسخ المجموعات كاملة.",
            color = Color.LightGray, lineHeight = 24.sp
        )
        Button(
            onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://sunnah.com/bukhari"))) },
            modifier = Modifier.fillMaxWidth()
        ) { Text("صحيح البخاري") }
        Button(
            onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://sunnah.com/muslim"))) },
            modifier = Modifier.fillMaxWidth()
        ) { Text("صحيح مسلم") }
        OutlinedButton(
            onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://sunnah.com/developers"))) },
            modifier = Modifier.fillMaxWidth()
        ) { Text("طلب API رسمي للأحاديث") }
        Text("المصدر: Sunnah.com • يلزم اتصال بالإنترنت في هذه المرحلة", color = Color(0xFFD5B36A), fontSize = 12.sp)
    }
}
