package com.medhat.dhikri

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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

private val quranAyahCounts = intArrayOf(
    7,286,200,176,120,165,206,75,129,109,123,111,43,52,99,128,111,110,98,135,
    112,78,118,64,77,227,93,88,69,60,34,30,73,54,45,83,182,88,75,85,
    54,53,89,59,37,35,38,29,18,45,60,49,62,55,78,96,29,22,24,13,
    14,11,11,18,12,12,30,52,52,44,28,28,20,56,40,31,50,40,46,42,
    29,19,36,25,22,17,19,26,30,20,15,21,11,8,8,19,5,8,8,11,
    11,8,3,9,5,4,7,3,6,3,5,4,5,6
)

private fun loadQuranAyat(context: android.content.Context): List<QuranAyah> {
    // Tanzil Uthmani 1.1 is one verse per line, with comment/license lines beginning with #.
    val verses = context.assets.open("quran-uthmani.txt").bufferedReader(Charsets.UTF_8).useLines { lines ->
        lines.map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }.toList()
    }
    check(verses.size == 6236) { "Quran asset integrity check failed: expected 6236 ayat, found ${verses.size}" }
    val result = ArrayList<QuranAyah>(6236)
    var cursor = 0
    quranAyahCounts.forEachIndexed { index, count ->
        repeat(count) { ayahIndex ->
            result.add(QuranAyah(index + 1, ayahIndex + 1, verses[cursor++]))
        }
    }
    return result
}

@Composable
internal fun QuranScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pageScrollState = rememberScrollState()
    val showSearchOnScroll = rememberShowSearchOnDownScroll(pageScrollState)
    var searchFocused by remember { mutableStateOf(false) }
    val ayat = remember { runCatching { loadQuranAyat(context) }.getOrNull().orEmpty() }
    var selectedSurah by remember { mutableIntStateOf(1) }
    var search by remember { mutableStateOf("") }
    var reciter by remember { mutableStateOf("ar.alafasy") }
    var reciterMenu by remember { mutableStateOf(false) }
    var playingSurah by remember { mutableIntStateOf(-1) }
    var downloadMessage by remember { mutableStateOf("") }
    val reciters = QuranAudioCatalog.reciters
    val selectedReciter = reciters.firstOrNull { it.id == reciter } ?: reciters.first()
    val filtered = remember(ayat, selectedSurah, search) {
        if (search.isBlank()) ayat.filter { it.surah == selectedSurah }
        else ayat.filter { it.text.contains(search.trim(), ignoreCase = false) }
    }
    val grouped = remember(filtered) { filtered.groupBy { it.surah }.toSortedMap() }
    val firstAyahBySurah = remember { IntArray(115).also { a -> for (i in 2..114) a[i] = a[i-1] + quranAyahCounts[i-2] } }

    Column(modifier.fillMaxSize().verticalScroll(pageScrollState).padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("القرآن الكريم", color = Color(0xFFFFD98B), fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text("بالرسم العثماني • رواية حفص • عرض السورة كاملة", color = Color.LightGray, fontSize = 12.sp)
        if (ayat.isEmpty()) {
            Text("ملف القرآن غير موجود أو لم يكتمل تضمينه في النسخة. أعد تثبيت آخر نسخة بعد اكتمال البناء.", color = Color(0xFFFFAB91))
        } else {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("القارئ", color = Color(0xFFD5B36A))
                Box {
                    OutlinedButton(onClick = { reciterMenu = true }) { Text(selectedReciter.nameAr) }
                    DropdownMenu(expanded = reciterMenu, onDismissRequest = { reciterMenu = false }) {
                        reciters.forEach { item ->
                            DropdownMenuItem(text = { Text(item.nameAr) }, onClick = { reciter = item.id; reciterMenu = false; downloadMessage = "" })
                        }
                    }
                }
            }
            Text("الاستماع يشغّل السورة كاملة بصوت القارئ المختار.", color = Color.LightGray, fontSize = 11.sp)
            if (search.isBlank()) {
                OutlinedButton(onClick = {
                    val firstGlobalAyah = firstAyahBySurah[selectedSurah] + 1
                    val queued = QuranAudioCatalog.enqueueSurah(context, selectedReciter, selectedSurah, firstGlobalAyah, quranAyahCounts[selectedSurah - 1], quranSurahNames[selectedSurah - 1])
                    downloadMessage = if (queued == 0) "السورة موجودة بالفعل في التنزيلات أو يجري تنزيلها." else "بدأ تنزيل $queued آية للقارئ ${selectedReciter.nameAr}. يمكنك متابعة التنزيل من إشعارات الهاتف."
                }, modifier = Modifier.fillMaxWidth()) { Text("تنزيل سورة ${quranSurahNames[selectedSurah - 1]} دون إنترنت") }
                if (downloadMessage.isNotBlank()) Text(downloadMessage, color = Color(0xFF9BC6A4), fontSize = 12.sp)
            }
            AnimatedVisibility(
                visible = showSearchOnScroll || searchFocused,
                enter = fadeIn() + slideInVertically { -it / 3 },
                exit = fadeOut() + slideOutVertically { -it / 3 }
            ) {
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF17352B)), shape = RoundedCornerShape(14.dp)) {
                    OutlinedTextField(
                        value = search,
                        onValueChange = { search = it },
                        modifier = Modifier.fillMaxWidth().padding(6.dp).onFocusChanged { searchFocused = it.isFocused },
                        singleLine = true,
                        placeholder = { Text("ابحث في آيات القرآن") }
                    )
                }
            }
            if (search.isBlank()) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    quranSurahNames.forEachIndexed { index, name ->
                        Surface(color = if (selectedSurah == index + 1) Color(0xFF9B7A3B) else Color(0xFF17352B), shape = RoundedCornerShape(18.dp), modifier = Modifier.clickable { selectedSurah = index + 1 }) {
                            Text(name, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp), color = Color.White, fontSize = 13.sp)
                        }
                    }
                }
            } else Text("نتائج البحث: ${filtered.size} آية في ${grouped.size} سورة", color = Color(0xFFD5B36A), fontSize = 12.sp)

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                grouped.forEach { (surahNumber, verses) ->
                    item(key = "surah-$surahNumber") {
                        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF17352B))) {
                            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("سورة ${quranSurahNames[surahNumber - 1]}", color = Color(0xFFFFD98B), fontSize = 20.sp, fontWeight = FontWeight.Bold)
                                if (search.isBlank()) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("${quranAyahCounts[surahNumber - 1]} آية", color = Color.LightGray, fontSize = 12.sp)
                                        TextButton(onClick = {
                                            playingSurah = surahNumber
                                            downloadMessage = "جاري تجهيز تلاوة السورة كاملة..."
                                            scope.launch {
                                                val playlist = withContext(Dispatchers.IO) {
                                                    QuranAudioCatalog.surahAudioUrls(context, selectedReciter, surahNumber)
                                                }
                                                runCatching {
                                                    Media3PlaybackService.startPlaylist(
                                                        context, playlist,
                                                        "سورة ${quranSurahNames[surahNumber - 1]} • ${selectedReciter.nameAr}", 80
                                                    )
                                                }.onFailure { downloadMessage = "تعذر بدء التلاوة: ${it.message ?: "خطأ في التشغيل"}" }
                                            }
                                        }) { Text(if (playingSurah == surahNumber) "▶ تشغيل السورة" else "▶ استماع للسورة كاملة") }
                                    }
                                } else {
                                    TextButton(onClick = { selectedSurah = surahNumber; search = "" }) { Text("فتح السورة كاملة") }
                                }
                                val joinedSurah = verses.joinToString(" ۞ ") { verse -> "${verse.text} ﴿${verse.ayah}﴾" }
                                Text(joinedSurah, color = Color(0xFFFFF4D6), fontSize = 22.sp, lineHeight = 43.sp, textAlign = TextAlign.Justify, modifier = Modifier.fillMaxWidth())
                            }
                        }
                    }
                }
            }
        }
        Text("النص من Tanzil — https://tanzil.net — يُرجى الحفاظ على النص كما هو وفق شروط المصدر.", color = Color(0xFFD5B36A), fontSize = 10.sp)
    }
}
