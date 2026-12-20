package com.linshipro.ipcheck

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import org.json.JSONObject
import org.json.JSONArray

import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.foundation.shape.CircleShape
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle

fun JSONObject.localized(field:String,en:Boolean) = if(en) str(field+"En",field) else str(field)

@Composable fun catalog(name:String):List<JSONObject> {
    val ctx=LocalContext.current
    return remember(name) {
        ctx.assets.open("$name.json").bufferedReader().use { JSONArray(it.readText()).rows() }
    }
}

@Composable fun Home() {
    var refresh by remember { mutableIntStateOf(0) }
    val go=Go.current
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Text(Page.HOME.title(),Modifier.weight(1f),fontSize=15.sp,fontWeight=FontWeight.SemiBold)
        OutlinedButton(onClick={refresh++},shape=RoundedCornerShape(8.dp),contentPadding=PaddingValues(horizontal=14.dp)) {
            Text(tr("重新检测","Refresh"),fontSize=12.sp)
        }
    }
    key(refresh) {
        ExitCard(tr("IPv4 · 国内探测","IPv4 · China")) { OneIpApi.domestic() }
        ExitCard(tr("IPv4 · 外部探测","IPv4 · International")) { OneIpApi.echo() }
        Load(Unit,{ optional { OneIpApi.echo(true) }.orEmpty() }) { ip ->
            if(ip.isNotEmpty()) Panel {
                Load(ip,{optional {OneIpApi.geo(ip)} ?: JSONObject()}) {IpCard("IPv6",ip,it)}
            }
        }
        AiSummary()
        Connectivity()
        Split(true)
        Panel(Page.STATUS.title(),{Link(tr("查看全部 ›","All ›")) {go(Page.STATUS,"")}}) {
            val icons=catalog("services").associate {it.str("id") to it.str("icon")}
            listOf("9" to "OpenAI","4" to "Claude","10" to "Perplexity","5" to "Cursor",
                "0" to "Cloudflare","19" to "GitHub","15" to "Vercel","1" to "Supabase").forEach { (id,name) ->
                Load(id,{OneIpApi.status(id)},name+" · ") { status ->
                    Row(Modifier.fillMaxWidth().clickable { go(Page.STATUS,id) },verticalAlignment=Alignment.CenterVertically) {
                        SiteIcon(icons[id].orEmpty())
                        Text(name,Modifier.weight(1f),fontSize=13.sp)
                        Indicator(status)
                    }
                }
            }
        }
        Panel(tr("当前环境","Environment")) {
            Fact("Android",android.os.Build.VERSION.RELEASE)
            Fact(tr("时区","Time zone"),java.util.TimeZone.getDefault().id)
            Row { listOf(Page.DNS,Page.RTC,Page.PRINT).forEach { p -> Link(p.title()) {go(p,"")} } }
        }
    }
}

@Composable private fun ExitCard(title:String, fetch:suspend ()->String) {
    Panel {
        Load(Unit,fetch,title+" · ") { ip ->
            Load(ip,{
                coroutineScope {
                    val profile=async { optional { OneIpApi.profile(ip) } }
                    val geo=optional { OneIpApi.geo(ip) }
                    profile.await() ?: geo ?: JSONObject()
                }
            }) { info -> IpCard(title,ip,info) }
        }
    }
}

@Composable fun IpCard(label:String,ip:String,info:JSONObject) {
    val go=Go.current
    val score=info.str("trust_score").toDoubleOrNull()?.takeIf { it in 0.0..100.0 }?.toInt()
    val tone=when {score==null->muted;score>=75->good;score<45->colors.error;else->Color(0xffba8200)}
    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp),verticalAlignment=Alignment.CenterVertically) {
        Note(label)
        info.str("company_type").takeIf { it.isNotBlank() }?.let { Badge(it) }
        if(info.optBoolean("isResidential")) Badge(tr("家庭住宅 IP","Residential"))
        if(info.optBoolean("is_datacenter")) Badge(tr("机房 IP","Hosting"))
        if(info.optBoolean("is_mobile")) Badge(tr("移动网络","Mobile"))
    }
    Row(verticalAlignment=Alignment.CenterVertically) {
        Column(Modifier.weight(1f).clickable(enabled=!Hidden.current) { go(Page.IP,ip) }) {
            Text(flag(info.str("country_code","countryCode"))+" "+masked(ip),fontSize=17.sp,lineHeight=22.sp,fontWeight=FontWeight.Bold)
            Note(if(Hidden.current) "••••••" else info.joinFields("country","region","city").ifBlank { "—" })
            Note(if(Hidden.current) "••••••" else listOfNotNull(info.str("asn").takeIf { it.isNotEmpty() }?.let { "AS$it" },info.str("isp","asOrganization")).joinToString("  "))
        }
        Column(Modifier.padding(start=8.dp),horizontalAlignment=Alignment.CenterHorizontally) {
            Text(score?.toString() ?: "—",fontSize=36.sp,lineHeight=40.sp,fontWeight=FontWeight.Bold,color=tone)
            Note(tr("IP 信誉分","IP score"),tone)
        }
    }
}

fun flag(cc:String) = if(cc.matches(Regex("[a-zA-Z]{2}"))) cc.uppercase().map {
    String(Character.toChars(0x1f1e6+(it-'A')))
}.joinToString("") else ""

private val overviewSites=listOf("字节跳动" to "https://perfops.byte-test.com/500b-bench.jpg",
    "淘宝" to "https://www.taobao.com/favicon.ico","微信" to "https://res.wx.qq.com/a/wx_fed/assets/res/NTI4MWU5.ico",
    "GitHub" to "https://github.com/generate_204","Cloudflare" to "https://1.1.1.1/cdn-cgi/trace","YouTube" to "https://www.youtube.com/generate_204")

@Composable fun Sites(initial:String) {
    val targets=catalog("targets")
    val groups=linkedMapOf("ai" to tr("AI 服务","AI services"),"streaming" to tr("流媒体","Streaming"),
        "cn" to tr("中国","China"),"jp" to tr("日本","Japan"),"us" to tr("美国","USA"),
        "gl" to tr("全球","Global"),"crypto" to tr("加密货币","Crypto"),"ecommerce" to tr("电商","Shopping"))
    Split(false)
    Text(Page.SITES.title(),fontSize=19.sp,fontWeight=FontWeight.Bold)
    groups.entries.sortedByDescending {it.key==initial}.forEach { (group,title) ->
        key(group) { ConnectivityGroup(group,title,targets.filter {it.str("cc")==group}) }
    }
    Panel {
        Note(tr("仅在站点行进入可视区域后采样。最多 8 次，连续失败两次停止，取成功 HTTP 响应的耗时中位数。收到响应不代表登录或地区授权成功。",
            "Visible sites are sampled up to 8 times. Two consecutive failures stop a test. Median HTTP response time does not verify login or regional access."))
    }
}

@Composable private fun latencyColor(ms:Int?)=when {
    ms==null -> colors.outlineVariant
    ms<0 -> colors.error
    ms<100 -> good
    ms<400 -> Color(0xff48b768)
    else -> Color(0xffd79c25)
}

@Composable private fun Samples(ms:List<Int>,size:Int) {
    Row(horizontalArrangement=Arrangement.spacedBy(3.dp)) {
        repeat(8) { i -> Box(Modifier.size(size.dp).background(latencyColor(ms.getOrNull(i)),CircleShape)) }
    }
}

@Composable private fun ConnectivityGroup(group:String,title:String,sites:List<JSONObject>) {
    var round by remember {mutableIntStateOf(0)}
    val results=remember(round) {mutableStateMapOf<String,List<Int>>()}
    val done=remember(round) {mutableStateMapOf<String,Boolean>()}
    val sorted=if(done.size==sites.size) sites.sortedBy {median(results[it.str("name")].orEmpty()) ?: Int.MAX_VALUE} else sites
    val label=if(group in listOf("cn","jp","us")) flag(group)+" "+title else title
    Panel(label,{
        Note(tr("已响应 ","Responses ")+results.values.count {median(it)!=null}+"/"+sites.size)
        Refresh {round++}
    }) {
        Row(Modifier.fillMaxWidth()) {
            Box(Modifier.weight(.42f)) {Note(tr("站点","Website"))}
            Box(Modifier.weight(.32f)) {Note(tr("测试记录","Samples"))}
            Box(Modifier.weight(.26f),contentAlignment=Alignment.CenterEnd) {Note(tr("延迟","Latency"))}
        }
        sorted.forEach { site ->
            val url=site.str("url")
            val id=site.str("name")
            key(id,round) {
                var started by remember {mutableStateOf(false)}
                if(started) LaunchedEffect(url,round) {
                    OneIpApi.sample(url) {results[id]=it}
                    done[id]=true
                }
                val ms=results[id].orEmpty()
                val latency=median(ms)
                HorizontalDivider(color=colors.outlineVariant)
                Row(Modifier.fillMaxWidth().onGloballyPositioned {
                    if(!started && !it.boundsInWindow().isEmpty) started=true
                }.padding(vertical=4.dp),verticalAlignment=Alignment.CenterVertically) {
                    Row(Modifier.weight(.42f),verticalAlignment=Alignment.CenterVertically) {
                        SiteIcon(site.str("icon"))
                        Text(site.localized("name",English.current),fontSize=12.sp,lineHeight=16.sp,maxLines=2,overflow=TextOverflow.Ellipsis)
                    }
                    Box(Modifier.weight(.32f)) {Samples(ms,5)}
                    Box(Modifier.weight(.26f),contentAlignment=Alignment.CenterEnd) {
                        if(latency!=null) Badge("$latency ms",latencyColor(latency))
                        else if(done[id]==true) Badge("×",colors.error)
                        else Note(if(started) "…" else "—")
                    }
                }
            }
        }
    }
}

@Composable private fun Connectivity() {
    val go=Go.current
    val en=English.current
    var order by rememberSaveable { mutableStateOf(false) }
    val all=overviewSites.map { (name,url) ->
        val english=when(name) {"字节跳动"->"ByteDance";"淘宝"->"Taobao";"微信"->"WeChat";else->name}
        (if(en) english else name) to url
    }
    val icons=remember {
        val domains=listOf("bytedance.com","taobao.com","weixin.qq.com","github.com","cloudflare.com","youtube.com")
        overviewSites.mapIndexed { i,site ->site.second to "https://icons.duckduckgo.com/ip3/${domains[i]}.ico"}.toMap()
    }
    val results=remember { mutableStateMapOf<String,List<Int>>() }
    LaunchedEffect(Unit) {
        all.chunked(6).forEach { batch -> coroutineScope {
            batch.forEach { (_,url) -> launch { OneIpApi.sample(url) { results[url]=it } } }
        } }
    }
    Panel(tr("网络连通性","Connectivity"),{
        Row(Modifier.clickable {order=!order}.padding(end=5.dp),verticalAlignment=Alignment.CenterVertically) {
            Box(Modifier.size(26.dp,15.dp).background(if(order) colors.primary else colors.outlineVariant,CircleShape).padding(2.dp),
                contentAlignment=if(order) Alignment.CenterEnd else Alignment.CenterStart) {
                Box(Modifier.size(11.dp).background(Color.White,CircleShape))
            }
            Note(" "+tr("按速度","Fastest"))
        }
        Link(tr("查看更多 ›","More ›")){go(Page.SITES,"")}
    }) {
        val sorted=if(order) all.sortedBy { median(results[it.second].orEmpty()) ?: Int.MAX_VALUE } else all
        sorted.chunked(2).forEach { row ->
            Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                row.forEach { (name,url) ->
                    val ms=results[url].orEmpty()
                    val latency=median(ms)
                    val tone=if(latency==null) muted else latencyColor(latency)
                    Row(Modifier.weight(1f).background(colors.surfaceVariant,RoundedCornerShape(8.dp)).padding(8.dp),
                        verticalAlignment=Alignment.CenterVertically) {
                        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                            Row(verticalAlignment=Alignment.CenterVertically) {
                                SiteIcon(icons[url].orEmpty())
                                Text(name,fontSize=12.sp,lineHeight=16.sp,fontWeight=FontWeight.Medium,maxLines=1,overflow=TextOverflow.Ellipsis)
                            }
                            Samples(ms,4)
                        }
                        Badge(latency?.let {"$it ms"} ?: if(ms.size>=2) "×" else "…",tone)
                    }
                }
                if(row.size==1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

private val exitCategories=linkedMapOf("all" to ("全部" to "All"),"ai" to ("AI" to "AI"),
    "crypto" to ("加密货币" to "Crypto"),"ecommerce" to ("电商" to "Commerce"),"media" to ("媒体" to "Media"),
    "social" to ("社交" to "Social"),"dev" to ("开发" to "Development"),"tools" to ("工具" to "Tools"),
    "domestic" to ("国内" to "China"),"static" to ("静态资源" to "Static"),"speed" to ("测速" to "Speed"))

@Composable fun Split(summary:Boolean) {
    val sites=catalog("home-sites")
    val en=English.current
    var round by remember { mutableIntStateOf(0) }
    var expanded by rememberSaveable { mutableStateOf(!summary) }
    var category by rememberSaveable { mutableStateOf("all") }
    var filter by remember(round) { mutableStateOf("") }
    val exits=remember(round) { mutableStateMapOf<String,String>() }
    val reached=remember(round) { mutableStateMapOf<String,Boolean>() }
    val go=Go.current
    LaunchedEffect(round) {
        sites.chunked(4).forEach { batch -> coroutineScope {
            batch.forEach { site -> launch {
                val name=site.str("name")
                val ip=optional { OneIpApi.egress(site) }.orEmpty()
                val reachable=ip.isNotEmpty() || optional { OneIpApi.probe(OneIpApi.siteUrl(site)) }!=null
                ensureActive()
                exits[name]=ip
                reached[name]=reachable
            } }
        } }
    }
    Panel(tr("网站分流出口","Site egress"),{
        Link(if(expanded) tr("收起","Less") else tr("查看全部 ›","All ›")) {
            expanded=!expanded; category="all"; filter=""
        }
        if(!summary) Refresh {round++}
    }) {
        if(expanded) Choices(exitCategories.keys.toList(),category,{id->
            val pair=exitCategories.getValue(id)
            tr(pair.first,pair.second)
        }) { category=it;filter="" }
        val visible=sites.filter {site->
            category=="all" || (category=="domestic" && site.str("type")=="domestic") ||
                category in site.items("extra").split(" · ")
        }
        val domestic=sites.filter {it.str("type")=="domestic"}.mapNotNull {exits[it.str("name")]}.filter {it.isNotEmpty()}
        val groups=visible.groupBy {exits[it.str("name")].orEmpty()}.filterKeys {it.isNotEmpty()}.entries.sortedByDescending {it.value.size}
        groups.forEach { (ip,rows) ->
            key(ip) {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {Link(masked(ip)) {go(Page.IP,ip)}}
                    val refs=domestic.filter { (':' in it)==(':' in ip) }
                    if(refs.isNotEmpty()) {
                        if(refs.any {sameIp(it,ip)}) Badge(tr("同出口","Same"),good)
                        else Badge(tr("不同出口","Different"))
                    }
                    Link(rows.size.toString()+tr(" 个站点"," sites")) {
                        expanded=true
                        filter=if(filter==ip) "" else ip
                    }
                }
                Load(ip,{optional {OneIpApi.geo(ip)} ?: JSONObject()}) {geo->
                    if(geo.length()>0) Note(flag(geo.str("country_code","countryCode"))+" "+geo.joinFields("country","city","isp"))
                }
            }
        }
        Note(tr("已读取 ","Observed ")+exits.values.count {it.isNotEmpty()}+"/"+sites.size+tr(" 个站点的出口"," site exits"))
        if(exits.size<sites.size) LinearProgressIndicator(progress={exits.size.toFloat()/sites.size},modifier=Modifier.fillMaxWidth())
        if(expanded) {
            Note(tr("与国内同协议族出口对照。出口不同可能与多线路或分流有关。","Compared with same-family China exits. Multiple routes can produce different addresses."))
            if(filter.isNotEmpty()) Link(tr("清除筛选 · ","Clear filter · ")+masked(filter)) {filter=""}
            visible.filter {filter.isEmpty() || exits[it.str("name")]==filter}.sortedBy {reached[it.str("name")]!=false}.forEach {site->
                val name=site.str("name")
                val ip=exits[name]
                HorizontalDivider(color=colors.outlineVariant)
                Fact(site.localized("name",en),when {
                    ip==null -> "…"
                    ip.isNotEmpty() -> ip
                    reached[name]==true -> tr("已响应，出口未知","Responded, exit unknown")
                    else -> tr("未收到响应","No response")
                },if(reached[name]==false) colors.error else colors.onSurface)
                if(site.has("note")) Note(site.localized("note",en))
            }
        }
    }
}

@Composable fun Indicator(data:JSONObject) {
    val status=data.optJSONObject("status")?.str("indicator").orEmpty()
    val tone=when(status) { "none"->good; "critical","major"->colors.error; "minor","maintenance"->Color(0xffb78013); else->muted }
    Badge(when(status) {
        "none"->tr("运行正常","Operational")
        "minor"->tr("轻微异常","Minor")
        "major"->tr("部分中断","Major")
        "critical"->tr("严重中断","Critical")
        "maintenance"->tr("维护中","Maintenance")
        else->status.ifBlank { "—" }
    },tone)
}

@Composable fun Status(initial:String) {
    val services=catalog("services")
    val uri=LocalUriHandler.current
    var group by rememberSaveable { mutableStateOf("") }
    var selected by rememberSaveable { mutableStateOf(initial) }
    var round by remember { mutableIntStateOf(0) }
    val states=remember { mutableStateMapOf<String,JSONObject>() }
    val lifecycle=(LocalContext.current as? MainActivity)?.lifecycle
    LaunchedEffect(lifecycle,round) {
        lifecycle?.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            delay(120_000)
            round++
        }
    }
    LaunchedEffect(round) {
        services.sortedByDescending { it.str("id")==selected }.forEach { item ->
            launch {
                val id=item.str("id")
                val data=optional {OneIpApi.status(id)}
                ensureActive()
                states[id]=data ?: JSONObject()
            }
        }
    }
    Panel(Page.STATUS.title()+"  "+states.size+"/"+services.size,{Refresh {round++}}) {
        Choices(listOf("")+services.map {it.str("group")}.distinct(),group,{ when(it) {
            "" -> tr("全部","All")
            "社区" -> tr(it,"Community")
            "云服务" -> tr(it,"Cloud")
            "开发" -> tr(it,"Development")
            else -> it
        } }) {
            group=it; selected=""
        }
    }
    val priority=listOf("critical","major","minor","maintenance","none")
    services.filter { group=="" || it.str("group")==group }.sortedBy {
        val level=states[it.str("id")]?.optJSONObject("status")?.str("indicator")
        if(it.str("id")==initial) -1 else priority.indexOf(level.orEmpty()).let { n->if(n<0) 6 else n }
    }.forEach { item ->
        val id=item.str("id")
        val data=states[id]
        key(id) {
            Panel {
                Row(Modifier.fillMaxWidth().clickable {selected=if(selected==id) "" else id}.padding(vertical=4.dp),verticalAlignment=Alignment.CenterVertically) {
                    SiteIcon(item.str("icon"))
                    Text(item.localized("name",English.current),Modifier.weight(1f),fontSize=14.sp,fontWeight=FontWeight.SemiBold)
                    if(data==null) Note("…") else if(!data.has("status")) Note(tr("待确认","Unknown")) else Indicator(data)
                    Text(if(selected==id) "  −" else "  ＋",color=muted)
                }
                if(selected==id) {
                    if(item.has("note")) Note(item.localized("note",English.current))
                    if(data!=null) {
                        Note(data.optJSONObject("status")?.str("description").orEmpty())
                        Fact(tr("更新时间","Updated"),data.str("checkedAt","fetchedAt"))
                        Fact(tr("数据来源","Source"),data.str("source"))
                        if(!data.has("status")) Note(tr("未能获取状态，可重新检测或查看服务页面。","Unavailable. Refresh or visit the service page."))
                        data.rows("incidents").forEach { Fact(it.str("name"),it.joinFields("status","updated_at"),colors.error) }
                        data.rows("components").forEach { Fact(it.str("name"),it.str("status")) }
                    }
                    val link=item.str("page")
                    if(link.startsWith("https://")) Link(tr("服务页面 ↗","Service page ↗")) {uri.openUri(link)}
                }
            }
        }
    }
}
