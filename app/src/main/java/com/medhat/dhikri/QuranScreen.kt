package com.medhat.dhikri

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

private data class HadithCategory(val id:String,val title:String,val count:Int)
private data class HadithItem(val id:String,val title:String,val preview:String = "")
private const val HADEETH_BASE = "https://hadeethenc.com/api/v1"

private fun hadithCache(context:Context)=context.getSharedPreferences("hadeethenc_cache",Context.MODE_PRIVATE)

private fun hadeethGet(path:String):String {
    val connection = (URL(HADEETH_BASE + path).openConnection() as HttpURLConnection).apply {
        requestMethod = "GET"
        connectTimeout = 15000
        readTimeout = 20000
        setRequestProperty("Accept","application/json")
        setRequestProperty("User-Agent","Dhikri-Android/1.0")
    }
    try {
        val status=connection.responseCode
        if(status !in 200..299) error("HTTP $status")
        return connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    } finally { connection.disconnect() }
}

private fun fetchHadithCategories(context:Context):List<HadithCategory> {
    val cache=hadithCache(context)
    val json=runCatching { hadeethGet("/categories/roots/?language=ar").also { cache.edit().putString("categories_ar",it).apply() } }
        .getOrElse { cache.getString("categories_ar",null) ?: throw it }
    val array=JSONArray(json)
    return (0 until array.length()).map { i ->
        val o=array.getJSONObject(i)
        HadithCategory(o.getString("id"),o.getString("title"),o.optString("hadeeths_count","0").toIntOrNull()?:0)
    }
}

private fun fetchHadithList(context:Context,categoryId:String,page:Int):List<HadithItem> {
    val cache=hadithCache(context)
    val key="list_${categoryId}_${page}"
    val json=runCatching {
        hadeethGet("/hadeeths/list/?language=ar&category_id=$categoryId&page=$page&per_page=20")
            .also { cache.edit().putString(key,it).apply() }
    }.getOrElse { cache.getString(key,null) ?: throw it }
    val array=JSONObject(json).optJSONArray("data") ?: JSONArray()
    return (0 until array.length()).map { i ->
        val o=array.getJSONObject(i)
        HadithItem(o.getString("id"),o.optString("title","حديث"))
    }
}

private fun fetchHadithDetail(context:Context,id:String):JSONObject {
    val cache=hadithCache(context)
    val key="detail_$id"
    val json=runCatching {
        hadeethGet("/hadeeths/one/?id=$id&language=ar").also { cache.edit().putString(key,it).apply() }
    }.getOrElse { cache.getString(key,null) ?: throw it }
    return JSONObject(json)
}

private fun searchHadith(context:Context,phrase:String):List<HadithItem> {
    val cache=hadithCache(context)
    val normalized=phrase.trim().replace(Regex("\\s+")," ")
    val key="search_"+normalized.hashCode()
    val encoded=URLEncoder.encode(normalized,"UTF-8")
    val json=runCatching {
        hadeethGet("/hadeeths/search/?phrase=$encoded&language=ar")
            .also { cache.edit().putString(key,it).apply() }
    }.getOrElse { cache.getString(key,null) ?: throw it }
    val array=JSONArray(json)
    return (0 until array.length()).map { i ->
        val o=array.getJSONObject(i)
        HadithItem(o.getString("id"),o.optString("title","حديث"),o.optString("hadith_text",""))
    }
}

@Composable
internal fun HadithScreen(modifier:Modifier=Modifier) {
    val context=LocalContext.current
    var categories by remember { mutableStateOf<List<HadithCategory>>(emptyList()) }
    var selectedCategory by remember { mutableStateOf("") }
    var hadiths by remember { mutableStateOf<List<HadithItem>>(emptyList()) }
    var selectedHadith by remember { mutableStateOf<JSONObject?>(null) }
    var selectedHadithId by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    var page by remember { mutableIntStateOf(1) }
    var loading by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var searchMode by remember { mutableStateOf(false) }
    var submittedQuery by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    val pageScrollState = rememberScrollState()
    val showSearchOnScroll = rememberShowSearchOnDownScroll(pageScrollState)
    var searchFocused by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        loading=true
        try {
            val loaded=withContext(Dispatchers.IO) { fetchHadithCategories(context) }
            categories=loaded
            if(selectedCategory.isBlank()) selectedCategory=loaded.firstOrNull()?.id.orEmpty()
            message=""
        } catch(e:Exception) { message="تعذر تحميل التصنيفات. اتصل بالإنترنت أول مرة لفتح الموسوعة." }
        loading=false
    }

    LaunchedEffect(selectedHadithId) {
        if(selectedHadithId.isBlank()) return@LaunchedEffect
        loading=true
        try {
            selectedHadith=withContext(Dispatchers.IO) { fetchHadithDetail(context,selectedHadithId) }
            message=""
        } catch(e:Exception) {
            message="تعذر فتح الحديث. لا توجد نسخة محفوظة منه على هذا الهاتف."
        }
        loading=false
    }

    LaunchedEffect(selectedCategory,page,searchMode) {
        if(selectedCategory.isBlank() || searchMode) return@LaunchedEffect
        loading=true
        try {
            hadiths=withContext(Dispatchers.IO) { fetchHadithList(context,selectedCategory,page) }
            message=""
        } catch(e:Exception) {
            hadiths=emptyList()
            message="لا توجد بيانات محفوظة لهذه الصفحة. اتصل بالإنترنت لتحميلها."
        }
        loading=false
    }

    Column(modifier.fillMaxSize().verticalScroll(pageScrollState).padding(horizontal=12.dp,vertical=8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            Text("الأحاديث النبوية",color=Color(0xFFFFD98B),fontSize=24.sp,fontWeight=FontWeight.Bold)
            TextButton(onClick={context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://hadeethenc.com/ar/home")))}) {
                Text("المصدر",color=Color(0xFFD5B36A))
            }
        }
        Text("موسوعة الأحاديث الصحيحة • النص والتخريج والشرح",color=Color.LightGray,fontSize=12.sp)
        if(selectedHadith!=null) {
            val detail=selectedHadith!!
            TextButton(onClick={selectedHadith=null;selectedHadithId=""}) { Text("رجوع إلى قائمة الأحاديث") }
            Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
                item {
                    Text(detail.optString("title"),color=Color(0xFFFFD98B),fontSize=19.sp,fontWeight=FontWeight.Bold)
                    Spacer(Modifier.height(10.dp))
                    Text(detail.optString("hadeeth"),color=Color(0xFFFFF4D6),fontSize=21.sp,lineHeight=38.sp,textAlign=TextAlign.Right)
                }
                item {
                    val grade=detail.optString("grade")
                    val attribution=detail.optString("attribution")
                    if(grade.isNotBlank() || attribution.isNotBlank()) {
                        Text(listOf(attribution,grade).filter { it.isNotBlank() }.joinToString(" • "),
                            color=Color(0xFF9BC6A4),fontWeight=FontWeight.Bold)
                    }
                }
                item {
                    val explanation=detail.optString("explanation")
                    if(explanation.isNotBlank()) {
                        Text("الشرح",color=Color(0xFFFFD98B),fontWeight=FontWeight.Bold,fontSize=17.sp)
                        Text(explanation,color=Color.White,lineHeight=26.sp)
                    }
                }
                item {
                    val reference=detail.optString("reference")
                    if(reference.isNotBlank()) {
                        Text("المراجع والتخريج",color=Color(0xFFFFD98B),fontWeight=FontWeight.Bold,fontSize=17.sp)
                        Text(reference,color=Color.LightGray,lineHeight=23.sp)
                    }
                }
                item { Text("المصدر: موسوعة الأحاديث النبوية HadeethEnc.com • رقم الحديث: ${detail.optString("id")}",color=Color(0xFFD5B36A),fontSize=12.sp) }
            }
        } else {
            AnimatedVisibility(
                visible = showSearchOnScroll || searchFocused,
                enter = fadeIn() + slideInVertically { -it / 3 },
                exit = fadeOut() + slideOutVertically { -it / 3 }
            ) {
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF17352B)), shape = RoundedCornerShape(14.dp)) {
                    Column(Modifier.fillMaxWidth().padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value=query,onValueChange={query=it},
                            modifier=Modifier.fillMaxWidth().onFocusChanged { searchFocused=it.isFocused },
                            placeholder={Text("ابحث في نص الحديث (3 أحرف على الأقل)")},singleLine=true
                        )
                        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            Button(enabled=query.trim().length>=3 && !loading,onClick={
                                submittedQuery=query.trim();searchMode=true;page=1;loading=true;message=""
                            }) { Text("بحث") }
                            OutlinedButton(onClick={searchMode=false;query="";submittedQuery="";page=1}) { Text("التصنيفات") }
                        }
                        if(!searchMode) {
                            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                                categories.forEach { category ->
                                    Surface(
                                        color=if(selectedCategory==category.id) Color(0xFF9B7A3B) else Color(0xFF17352B),
                                        shape=RoundedCornerShape(18.dp),
                                        modifier=Modifier.clickable { selectedCategory=category.id;page=1 }
                                    ) {
                                        Text("${category.title} (${category.count})",modifier=Modifier.padding(horizontal=12.dp,vertical=8.dp),
                                            color=Color.White,fontSize=12.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            LaunchedEffect(searchMode,submittedQuery) {
                if(!searchMode || submittedQuery.length<3) return@LaunchedEffect
                loading=true
                try {
                    hadiths=withContext(Dispatchers.IO) { searchHadith(context,submittedQuery) }
                    message=if(hadiths.isEmpty()) "لا توجد نتائج مطابقة." else ""
                } catch(e:Exception) { message="تعذر البحث الآن. جرّب الاتصال بالإنترنت." }
                loading=false
            }
            if(loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            if(message.isNotBlank()) Text(message,color=Color(0xFFFFAB91),fontSize=12.sp)
            LazyColumn(state=listState,modifier=Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                items(hadiths,key={it.id}) { item ->
                    Card(
                        colors=CardDefaults.cardColors(containerColor=Color(0xFF17352B)),
                        modifier=Modifier.fillMaxWidth().clickable {
                            selectedHadith=null
                            selectedHadithId=item.id
                        }
                    ) {
                        Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(7.dp)) {
                            Text(item.title,color=Color(0xFFFFD98B),fontWeight=FontWeight.Bold,fontSize=16.sp)
                            if(item.preview.isNotBlank()) Text(item.preview,color=Color(0xFFFFF4D6),maxLines=3,lineHeight=23.sp)
                            Text("فتح الحديث والتخريج والشرح",color=Color(0xFF9BC6A4),fontSize=12.sp)
                        }
                    }
                }
            }
            if(!searchMode) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                TextButton(enabled=page>1 && !loading,onClick={page--}) { Text("السابق") }
                Text("صفحة $page",color=Color.LightGray)
                TextButton(enabled=hadiths.size==20 && !loading,onClick={page++}) { Text("التالي") }
            }
        }
    }
}
