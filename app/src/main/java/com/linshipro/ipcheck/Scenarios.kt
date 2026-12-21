package com.linshipro.ipcheck

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlinx.coroutines.*
import org.json.JSONObject

// Keep unknown flags distinct from an explicit negative, as in ip/profile.ts.
fun profileLevel(info:JSONObject):String? {
    val score=(info.opt("trust_score") as? Number)?.toDouble()?.takeIf {it in 0.0..100.0} ?: return null
    val residential=info.opt("isResidential")==true
    val hosting=info.opt("is_datacenter")==true
    val mobile=info.opt("is_mobile")==true
    val company=info.str("company_type").lowercase()
    if(info.opt("is_public_service")==true || (residential && hosting) ||
        !(mobile || residential || hosting) || company.isEmpty()) return null
    val flags=listOf("is_vpn","is_proxy","is_tor","is_crawler","is_abuser","is_bogon")
    if(flags.any { info.opt(it)!=false }) return null
    info.optJSONObject("intelligence")?.optJSONArray("threats")?.let { threats ->
        for(i in 0 until threats.length()) {
            val item=threats.optJSONObject(i)
            val label=if(item!=null) item.str("label") else threats.optString(i)
            if(label.isNotBlank() && item?.str("severity")?.lowercase()!="info") return null
        }
    }
    val country=info.str("countryCode","country_code")
    val same=country.isNotBlank() && country.equals(info.str("registered_country_code"),true)
    return when {
        score>=90 && company=="isp" && residential && info.opt("is_datacenter")==false &&
            info.opt("is_mobile")==false && same -> "S"
        score>=90 -> "A"
        score>=75 -> "B"
        else -> "C"
    }
}

private val scenarioNames=linkedMapOf(
    "ai" to ("AI 应用" to "AI"), "commerce" to ("电商" to "Shopping"),
    "social" to ("社交与短视频" to "Social"), "crypto" to ("加密货币" to "Crypto"),
    "streaming" to ("流媒体" to "Streaming"), "gaming" to ("游戏平台" to "Gaming"),
    "remote" to ("协作办公" to "Collaboration"), "api" to ("开发与软件包" to "Development"),
    "hosting" to ("云服务" to "Hosting"), "search" to ("搜索与资讯" to "Search"),
    "domestic" to ("国内日常" to "China"), "communication" to ("邮件与通信" to "Messaging")
)

internal fun accessStars(samples:List<Pair<Int,Int>>):Int? {
    // Match the upstream HTTP rating: transport failures are excluded from the
    // median, while an explicit non-2xx response (including 429) blocks a score.
    if(samples.any {it.first!=0 && it.first !in 200..299}) return null
    val times=samples.filter {it.first in 200..299}.map {it.second}.filter {it>=0}
    if(times.size<3) return null
    return when(median(times) ?: return null) {
        in 0..150 -> 5
        in 151..300 -> 4
        in 301..600 -> 3
        in 601..1000 -> 2
        else -> 1
    }
}

internal fun accessAverage(ratings:List<Int>,total:Int):Double? =
    if(ratings.size>=3 && ratings.size*5>=total*3) ratings.average() else null

@Composable fun ScenarioTests() {
    // These samples describe the device network, independently of the IP currently being viewed.
    CompositionLocalProvider(Session provides DeviceSession.current) { CachedScenarioTests() }
}

@Composable private fun CachedScenarioTests() {
    val catalog=catalog("scenarios")
    val groups=remember(catalog) {catalog.groupBy {it.str("group")}}
    val en=English.current
    val queue=remember(groups) {
        (0 until groups.values.maxOf {it.size}).flatMap {i->groups.values.mapNotNull {it.getOrNull(i)}}
    }
    var detail by rememberSaveable {mutableStateOf("")}
    var round by rememberSession("scenario-round") {mutableIntStateOf(0)}
    SessionGroup("scenarios",round) {
    val session=Session.current
    var running by rememberSession("running") {mutableStateOf(true)}
    var expired by rememberSession("expired") {mutableStateOf(false)}
    val results=rememberSession("results") {mutableStateMapOf<String,List<Pair<Int,Int>>>()}
    SessionEffect("measure") {
        try {
        withTimeoutOrNull(20_000L) {
            repeat(8) {
                var next=0
                coroutineScope {
                    repeat(6) {
                        launch {
                            while(next<queue.size) {
                                ensureActive()
                                val url=queue[next++].str("url")
                                val history=results[url].orEmpty()
                                if(history.lastOrNull()?.first?.let {it>=300}==true ||
                                    (history.size>=2 && history.takeLast(2).all {it.first==0})) continue
                                val sample=optional {OneIpApi.probe(url,1500)} ?: (0 to -1)
                                ensureActive()
                                results[url]=history+sample
                            }
                        }
                    }
                }
            }
        }
        } finally { running=false }
    }
    SessionEffect("expiry") {delay(300_000L);expired=true}
    Row(verticalAlignment=Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {Note(tr("应用访问评级 · ","Access ratings · ")+results.size+"/"+catalog.size)}
        Link(if(running) tr("停止检测","Stop") else tr("重新检测","Retest")) {
            if(running) { session.cancelTask("measure");running=false } else {round++}
        }
    }
    if(running) Pending(tr("正在采样，可切换页面","Sampling; you can switch pages"))
    if(expired) Note(tr("样本已过期，请重新检测。","Samples expired. Run the test again."),colors.error)
    Row {
        Box(Modifier.weight(.44f)) {Note(tr("场景","Scenario"))}
        Box(Modifier.weight(.24f)) {Note(tr("覆盖","Rated"))}
        Box(Modifier.weight(.32f)) {Note(tr("平均评级","Average"))}
    }
    groups.forEach { (group,sites)->
        val labels=scenarioNames.getValue(group)
        val name=tr(labels.first,labels.second)
        val stars=if(expired) emptyList() else sites.mapNotNull {accessStars(results[it.str("url")].orEmpty())}
        val avg=accessAverage(stars,sites.size)
        HorizontalDivider(color=colors.outlineVariant)
        Row(Modifier.fillMaxWidth().heightIn(min=48.dp).pressClick {detail=group}.padding(vertical=5.dp),
            verticalAlignment=Alignment.CenterVertically) {
            Text(name,Modifier.weight(.44f),fontSize=13.sp,lineHeight=17.sp)
            Text(stars.size.toString()+"/"+sites.size,Modifier.weight(.24f),fontSize=12.sp,color=muted)
            Box(Modifier.weight(.32f)) {
                if(avg==null) Note("—   ›") else Badge(String.format(Locale.US,"★ %.1f  ›",avg))
            }
        }
    }
    Note(tr("按本机 HTTP 响应耗时评级。至少三个站点且覆盖率达到 60% 才显示平均分。","HTTP latency from this device. Averages require at least 3 sites and 60% coverage."))
    scenarioNames[detail]?.let {label ->
        GlassDialog(tr(label.first,label.second),{detail=""}) {
            Note(tr("每站最多八次，至少三次成功响应才评级。被拒绝、限流或过期的结果不计分。无法确认登录、播放或地区授权。",
                "Up to eight samples per site. Ratings require three successes. Refusals, rate limits and expired results are excluded. Access to accounts or media is unverified."))
            var selected by remember {mutableStateOf("")}
            groups[detail].orEmpty().forEach {site->
                val url=site.str("url")
                val samples=results[url].orEmpty()
                val level=if(expired) null else accessStars(samples)
                val title=site.localized("name",en)+"  ·  "+(level?.let {"★".repeat(it)} ?: "—")
                Disclosure(title,selected==url,{selected=if(selected==url) "" else url}) {
                    val ms=median(samples.map {it.second})
                    Fact(tr("中位延迟","Median"),ms?.let {"$it ms"} ?: "—")
                    samples.forEachIndexed {i,(code,time) ->
                        Fact("#"+(i+1),if(code==0) tr("无响应","No response") else "HTTP $code · $time ms")
                    }
                }
            }
        }
    }
}
}
