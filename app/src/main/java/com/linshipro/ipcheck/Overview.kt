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

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle

fun JSONObject.localized(field:String,en:Boolean) = if(en) str(field+"En",field) else str(field)

internal fun statusSection(indicator:String?,failed:Boolean):Int = when {
    failed -> 2
    indicator in listOf("critical","major","minor","maintenance") -> 0
    indicator=="none" -> 1
    else -> 2
}

@Composable fun catalog(name:String):List<JSONObject> {
    val ctx=LocalContext.current
    return remember(name) {
        ctx.assets.open("$name.json").bufferedReader().use { JSONArray(it.readText()).rows() }
    }
}

@Composable fun Home() {
    var refresh by rememberSession("home-round") { mutableIntStateOf(0) }
    val go=Go.current
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Text(Page.HOME.title(),Modifier.weight(1f),fontSize=15.sp,fontWeight=FontWeight.SemiBold)
        GlassButton(onClick={refresh++}) {
            Text(tr("重新检测","Refresh"),fontSize=12.sp)
        }
    }
    Note(tr("保留本次检测结果；切换网络后请重新检测。","Results are kept for this session. Retest after changing networks."))
    SessionGroup("home",refresh) {
        ExitCard("domestic",tr("IPv4 · 国内探测","IPv4 · China")) { OneIpApi.domestic() }
        ExitCard("international",tr("IPv4 · 外部探测","IPv4 · International")) { OneIpApi.echo() }
        Load("egress:ipv6",{ optional { OneIpApi.echo(true) }.orEmpty() },pending={}) { ip ->
            if(ip.isNotEmpty()) Panel {
                Load("geo:$ip",{optional {OneIpApi.geo(ip)} ?: JSONObject()}) {IpCard("IPv6",ip,it)}
            }
        }
        AiSummary()
        Connectivity()
        Split(true)
        Panel(Page.STATUS.title(),{Link(tr("查看全部 ›","All ›")) {go(Page.STATUS,"")}}) {
            val icons=catalog("services").associate {it.str("id") to it.str("icon")}
            listOf("9" to "OpenAI","4" to "Claude","10" to "Perplexity","5" to "Cursor",
                "0" to "Cloudflare","19" to "GitHub","15" to "Vercel","1" to "Supabase").forEach { (id,name) ->
                Row(Modifier.fillMaxWidth().heightIn(min=48.dp).clickable { go(Page.STATUS,id) },verticalAlignment=Alignment.CenterVertically) {
                    SiteIcon(icons[id].orEmpty())
                    Text(name,Modifier.weight(1f),fontSize=13.sp)
                    Load("status:$id",{OneIpApi.status(id)},name+" · ",pending={WaitingOrb(compact=true)}) { Indicator(it) }
                }
            }
        }
        Panel(tr("当前环境","Environment")) {
            Fact("Android",android.os.Build.VERSION.RELEASE)
            Fact(tr("时区","Time zone"),java.util.TimeZone.getDefault().id)
            Row(Modifier.horizontalScroll(rememberScrollState())) { listOf(Page.DNS,Page.RTC,Page.PRINT).forEach { p -> Link(p.title()) {go(p,"")} } }
        }
    }
}

@Composable private fun ExitCard(id:String,title:String, fetch:suspend ()->String) {
    SessionGroup("exit:$id") {
    Load("address",fetch,title+" · ",pending={
        Panel(title) {
            Column(Modifier.heightIn(min=78.dp),verticalArrangement=Arrangement.Center) {
                Pending(tr("正在识别出口地址","Identifying egress"))
                Note("—")
            }
        }
    }) { ip ->
        var geo by rememberSession("geo",ip) {mutableStateOf<JSONObject?>(null)}
        var profile by rememberSession("profile",ip) {mutableStateOf<JSONObject?>(null)}
        var round by rememberSession("round",ip) {mutableIntStateOf(0)}
        SessionEffect("details",ip,round) {
            launch {geo=optional {OneIpApi.geo(ip)} ?: JSONObject()}
            launch {profile=optional {OneIpApi.profile(ip)} ?: JSONObject()}
        }
        val info=remember(geo,profile) {
            val result=JSONObject()
            listOfNotNull(profile,geo).forEach { src ->
                src.keys().forEach {key-> if(!src.isNull(key) && src.str(key).isNotEmpty()) result.put(key,src.get(key)) }
            }
            result
        }
        val point=geo?.let(::coordinates) ?: profile?.let(::coordinates)
        val go=Go.current
        val perfect=info.optDouble("trust_score")==100.0
        val scheme=if(perfect) darkColorScheme(surface=Color(0xff191d24),primary=Color(0xffefcf91),
            onSurface=Color(0xfff3ecdf),onSurfaceVariant=Color(0xffd9ccaf)) else colors
        MaterialTheme(colorScheme=scheme) {
            val shape=RoundedCornerShape(20.dp)
            val gold=if(perfect) Modifier.background(Brush.linearGradient(listOf(Color(0xff0b111c),
                Color(0xff181d2a),Color(0xff332a20)))).border(1.dp,Color(0xffbe9d5e),shape) else Modifier
            Box(Modifier.fillMaxWidth().glassSurface(shape,raised=true).then(gold)
                .pressClick {go(Page.IP,ip)}) {
                if(!Hidden.current) Box(Modifier.matchParentSize(),contentAlignment=Alignment.CenterEnd) {
                    if(point!=null) LocationTiles(point,true,Modifier.fillMaxWidth(.58f).fillMaxHeight())
                    else Box(Modifier.fillMaxWidth(.58f).fillMaxHeight()) {
                        WorldMap(Double.NaN,Double.NaN,compact=true)
                        Box(Modifier.matchParentSize().background(Brush.horizontalGradient(listOf(colors.surface,colors.surface.copy(.55f)))))
                    }
                }
                Column(Modifier.fillMaxWidth().padding(start=12.dp,end=12.dp,top=10.dp,bottom=17.dp),
                    verticalArrangement=Arrangement.spacedBy(6.dp)) {
                    IpCard(title,ip,info,overview=true)
                    if(geo==null || profile==null) Pending(tr("正在补充网络信息","Fetching network details"))
                    else if(info.length()==0) Refresh {geo=null;profile=null;round++}
                }
            }
        }
    }
}

}

@Composable fun IpCard(label:String,ip:String,info:JSONObject,overview:Boolean=false) {
    val clipboard=LocalClipboardManager.current
    val score=info.str("trust_score").toDoubleOrNull()?.takeIf { it in 0.0..100.0 }?.toInt()
    val tone=when {score==null->muted;score==100 && overview->Color(0xffefdaad);score>=75->good;score<45->colors.error;else->Color(0xffba8200)}
    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp),verticalAlignment=Alignment.CenterVertically) {
        Note(label)
        info.str("company_type").takeIf {it.isNotBlank()}?.let { Badge(it) }
        if(info.optBoolean("is_public_service")) Badge(tr("公共服务","Public service"))
        else {
            if(info.optBoolean("isResidential")) Badge(tr("家庭住宅 IP","Residential"))
            if(info.optBoolean("is_datacenter")) Badge(tr("机房 IP","Hosting"))
        }
        if(info.optBoolean("is_mobile")) Badge(tr("移动网络","Mobile"))
        if(listOf("is_proxy","is_vpn","is_tor").any {info.optBoolean(it)}) Badge("Proxy / VPN / Tor")
    }
    val fontScale=LocalDensity.current.fontScale
    val address:@Composable (Modifier)->Unit={modifier->
        Column(modifier,verticalArrangement=Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                val cc=flag(info.str("country_code","countryCode"))
                if(cc.isNotBlank() && !Hidden.current) Text(cc+" ",fontSize=17.sp)
                Text(masked(ip),Modifier.weight(1f,fill=false),fontSize=if(':' in ip) 16.sp else 21.sp,
                    lineHeight=26.sp,fontWeight=FontWeight.Bold,color=colors.primary)
                if(!Hidden.current) IconButton(onClick={clipboard.setText(AnnotatedString(ip))},modifier=Modifier.size(48.dp)) {
                    Icon(Icons.Outlined.ContentCopy,tr("复制地址","Copy address"),Modifier.size(15.dp),muted)
                }
            }
            Note(if(Hidden.current) "••••••" else info.joinFields("country","region","city").ifBlank { "—" })
            val asn=info.str("asn").removePrefix("AS")
            Note(if(Hidden.current) "••••••" else listOf(info.str("isp","asOrganization"),
                if(asn.isEmpty()) "" else "AS$asn").filter {it.isNotEmpty()}.joinToString(" · "))
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if(maxWidth<310.dp || fontScale>1.3f) Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
            address(Modifier.fillMaxWidth())
            if(score!=null) Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                CountUp(score,tone)
                if(score==100 && overview) Badge(tr("♛ 满分信誉","♛ Perfect"),tone)
                else Note(tr("IP 信誉分","IP score"),tone)
            }
        } else Row(verticalAlignment=Alignment.CenterVertically) {
            address(Modifier.weight(1f))
            if(score!=null) Column(Modifier.padding(start=8.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                CountUp(score,tone,true)
                if(score==100 && overview) Badge(tr("♛ 满分信誉","♛ Perfect"),tone)
                else Note(tr("IP 信誉分","IP score"),tone)
            }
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
    var round by rememberSession("sites-round:$group") {mutableIntStateOf(0)}
    SessionGroup("sites:$group",round) {
    val results=rememberSession("results") {mutableStateMapOf<String,List<Int>>()}
    val done=rememberSession("done") {mutableStateMapOf<String,Boolean>()}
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
                if(started) SessionEffect("sample:$id",url) {
                    OneIpApi.sample(url) {results[id]=it}
                    done[id]=true
                }
                val ms=results[id].orEmpty()
                val latency=median(ms)
                HorizontalDivider(color=colors.outlineVariant)
                Row(Modifier.fillMaxWidth().heightIn(min=48.dp).onGloballyPositioned {
                    if(!started && !it.boundsInWindow().isEmpty) started=true
                }.padding(vertical=4.dp),verticalAlignment=Alignment.CenterVertically) {
                    Row(Modifier.weight(.42f),verticalAlignment=Alignment.CenterVertically) {
                        SiteIcon(site.str("icon"))
                        Text(site.localized("name",English.current),fontSize=12.sp,lineHeight=16.sp,maxLines=2,overflow=TextOverflow.Ellipsis)
                    }
                    Box(Modifier.weight(.32f)) {Samples(ms,5)}
                    Box(Modifier.weight(.26f),contentAlignment=Alignment.CenterEnd) {
                        Column(horizontalAlignment=Alignment.End,verticalArrangement=Arrangement.spacedBy(3.dp)) {
                            if(started && done[id]!=true) WaitingOrb(compact=true)
                            if(latency!=null) Badge("$latency ms",latencyColor(latency))
                            else if(done[id]==true) Badge("×",colors.error)
                            else if(!started) Note("—")
                        }
                    }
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
    val results=rememberSession("connectivity-results") { mutableStateMapOf<String,List<Int>>() }
    var finished by rememberSession("connectivity-finished") {mutableStateOf(false)}
    SessionEffect("connectivity") {
        try {
            all.chunked(6).forEach { batch -> coroutineScope {
                batch.forEach { (_,url) -> launch { OneIpApi.sample(url) { results[url]=it } } }
            } }
        } finally {finished=true}
    }
    Panel(tr("网络连通性","Connectivity"),{
        Row(Modifier.heightIn(min=48.dp).clip(RoundedCornerShape(12.dp))
            .toggleable(value=order,role=Role.Switch,onValueChange={order=it}).padding(horizontal=6.dp),verticalAlignment=Alignment.CenterVertically) {
            Box(Modifier.size(26.dp,15.dp).background(if(order) colors.primary else colors.outlineVariant,CircleShape).padding(2.dp),
                contentAlignment=if(order) Alignment.CenterEnd else Alignment.CenterStart) {
                Box(Modifier.size(11.dp).background(Color.White,CircleShape))
            }
            Note(" "+tr("按速度","Fastest"))
        }
        Link(tr("查看更多 ›","More ›")){go(Page.SITES,"")}
    },help=tr("每个站点测量八次。圆点代表每次 HTTP 请求，按速度排序使用成功响应的中位耗时。","Each dot is an HTTP sample. Sorting uses the median of successful responses.")) {
        if(!finished) Pending(tr("正在采样网络延迟","Sampling network latency"))
        val sorted=if(order) all.sortedBy { median(results[it.second].orEmpty()) ?: Int.MAX_VALUE } else all
        val columns=if(LocalDensity.current.fontScale>1.3f) 1 else 2
        sorted.chunked(columns).forEach { row ->
            Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                row.forEach { (name,url) ->
                    val ms=results[url].orEmpty()
                    val latency=median(ms)
                    val tone=if(latency==null) muted else latencyColor(latency)
                    Column(Modifier.weight(1f).glassSurface(RoundedCornerShape(14.dp)).padding(10.dp),
                        verticalArrangement=Arrangement.spacedBy(6.dp)) {
                        Column(verticalArrangement=Arrangement.spacedBy(5.dp)) {
                            Row(verticalAlignment=Alignment.CenterVertically) {
                                SiteIcon(icons[url].orEmpty())
                                Text(name,fontSize=12.sp,lineHeight=16.sp,fontWeight=FontWeight.Medium,maxLines=1,overflow=TextOverflow.Ellipsis)
                            }
                            Samples(ms,4)
                        }
                        if(latency!=null) Badge("$latency ms",tone)
                        else if(ms.size>=2 && ms.takeLast(2).all {it<0}) Badge("×",colors.error)
                        else WaitingOrb(compact=true)
                    }
                }
                if(row.size<columns) Spacer(Modifier.weight(1f))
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
    var round by rememberSession("split-round") { mutableIntStateOf(0) }
    SessionGroup("split",round) {
    val expanded=!summary
    var chosen by remember(round) {mutableStateOf("")}
    var detail by remember(round) {mutableStateOf("")}
    var category by rememberSaveable { mutableStateOf("all") }
    var filter by remember(round) { mutableStateOf("") }
    val exits=rememberSession("exits") { mutableStateMapOf<String,String>() }
    val places=rememberSession("places") {mutableStateMapOf<String,JSONObject>()}
    val reached=rememberSession("reached") { mutableStateMapOf<String,Boolean>() }
    val go=Go.current
    SessionEffect("scan") {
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
        if(summary) Link(tr("查看全部 ›","All ›")) {go(Page.SITES,"")} else Refresh {round++}
    },help=tr("按站点观察到的出口地址分组。点击站点数查看清单。与国内同协议族出口不同，可能与多线路或分流有关。",
        "Sites are grouped by observed address. Tap a count for details. Differences from a domestic exit may reflect routing or multiple connections.")) {
        if(expanded) Choices(exitCategories.keys.toList(),category,{id->
            val pair=exitCategories.getValue(id)
            val subset=sites.filter { site->id=="all" || (id=="domestic" && site.str("type")=="domestic") ||
                id in site.items("extra").split(" · ")}
            tr(pair.first,pair.second)+" ("+subset.count {reached[it.str("name")]==true}+"/"+subset.size+")"
        }) { category=it;filter="" }
        val visible=sites.filter {site->
            category=="all" || (category=="domestic" && site.str("type")=="domestic") ||
                category in site.items("extra").split(" · ")
        }
        val domestic=sites.filter {it.str("type")=="domestic"}.mapNotNull {exits[it.str("name")]}.filter {it.isNotEmpty()}
        val groups=visible.groupBy {exits[it.str("name")].orEmpty()}.filterKeys {it.isNotEmpty()}.entries.sortedByDescending {it.value.size}
        if(expanded && !Hidden.current) {
            val points=groups.mapNotNull {row->places[row.key]?.let(::coordinates)?.let {row.key to it}}.toMap()
            if(points.isNotEmpty()) WorldMap(Double.NaN,Double.NaN,points=points,onSelect={chosen=it;filter=it})
        }
        groups.forEach { (ip,rows) ->
            key(ip) {
                SessionEffect("geo:$ip") {
                    if(ip !in places) places[ip]=optional {OneIpApi.geo(ip)} ?: JSONObject()
                }
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {Link(masked(ip)) {go(Page.IP,ip)}}
                    val refs=domestic.filter { (':' in it)==(':' in ip) }
                    if(refs.isNotEmpty()) {
                        if(refs.any {sameIp(it,ip)}) Badge(tr("同出口","Same"),good)
                        else Badge(tr("不同出口","Different"))
                    }
                    if(summary) rows.take(3).forEach {site->SiteIcon(site.str("icon"))}
                    Link(rows.size.toString()+tr(" 个站点 ›"," sites ›")) {chosen=ip;if(expanded) filter=ip}
                }
                val share by animateFloatAsState(rows.size.toFloat()/exits.values.count {it.isNotEmpty()}.coerceAtLeast(1),
                    tween(400),label="share")
                LinearProgressIndicator(progress={share},modifier=Modifier.fillMaxWidth().height(3.dp),
                    color=colors.primary.copy(.7f),trackColor=colors.primary.copy(.08f))
                places[ip]?.let {geo->
                    if(geo.length()>0) Note(flag(geo.str("country_code","countryCode"))+" "+geo.joinFields("country","city","isp"))
                }
            }
        }
        if(expanded) {
            listOf("pending","unknown","failed").forEach {state ->
                val n=visible.count {classify(it,exits,reached)==state}
                if(n>0) Link(exitTitle(state)+" · "+n+" ›") {chosen=state}
            }
        }
        if(exits.size<sites.size) Pending(tr("检测站点出口 ","Checking site exits ")+exits.size+"/"+sites.size)
        Note(tr("已读取 ","Observed ")+exits.values.count {it.isNotEmpty()}+"/"+sites.size+tr(" 个站点的出口"," site exits"))
        if(expanded && exits.size<sites.size) LinearProgressIndicator(progress={exits.size.toFloat()/sites.size},modifier=Modifier.fillMaxWidth())
        if(expanded) {
            HorizontalDivider(color=colors.outlineVariant)
            if(filter.isNotEmpty()) Link(tr("清除筛选 · ","Clear filter · ")+exitTitle(filter)) {filter=""}
            visible.filter {filter.isEmpty() || classify(it,exits,reached)==filter}.sortedBy {reached[it.str("name")]!=false}.forEach {site->
                val name=site.str("name")
                val ip=exits[name]
                HorizontalDivider(color=colors.outlineVariant)
                Row(Modifier.fillMaxWidth().pressClick {detail=name},verticalAlignment=Alignment.CenterVertically) {
                    SiteIcon(site.str("icon"))
                    Fact(site.localized("name",en),when {
                    ip==null -> "…"
                    ip.isNotEmpty() -> ip
                    reached[name]==true -> tr("已响应，出口未知","Responded, exit unknown")
                    else -> tr("未收到响应","No response")
                },if(reached[name]==false) colors.error else colors.onSurface)
                }
            }
        }
        if(detail.isNotEmpty()) {
            val item=sites.first {it.str("name")==detail}
            GlassDialog(item.localized("name",en),{detail=""}) {
                Note(item.str("domain","url").ifEmpty {OneIpApi.siteUrl(item)})
                val ip=exits[detail]
                if(!ip.isNullOrBlank()) {
                    Link(masked(ip)) {go(Page.IP,ip)}
                    Load("geo:$ip",{OneIpApi.geo(ip)}) {geo->Note(geo.joinFields("country","city","isp"))}
                } else Note(exitTitle(classify(item,exits,reached)))
                if(item.has("note")) Note(item.localized("note",en))
                if(chosen.isNotEmpty()) Link(tr("返回站点列表","Back to sites")) {detail=""}
            }
        } else if(chosen.isNotEmpty()) {
            val members=visible.filter {classify(it,exits,reached)==chosen}
            GlassDialog(exitTitle(chosen)+" · "+members.size+tr(" 个站点"," sites"),{chosen=""}) {
                if(expanded) Link(tr("仅显示本组","Filter to this group")) {filter=chosen;chosen=""}
                members.forEach { site->
                    Row(Modifier.fillMaxWidth().pressClick {detail=site.str("name")}.padding(vertical=8.dp),
                        verticalAlignment=Alignment.CenterVertically) {
                        SiteIcon(site.str("icon"))
                        Text(site.localized("name",en),Modifier.weight(1f),fontSize=14.sp)
                        Text("›",color=muted)
                    }
                }
            }
        }
    }
}

}

private fun classify(site:JSONObject,exits:Map<String,String>,reached:Map<String,Boolean>):String {
    val name=site.str("name")
    val ip=exits[name] ?: return "pending"
    return ip.ifEmpty {if(reached[name]==true) "unknown" else "failed"}
}

@Composable private fun exitTitle(key:String)=when(key) {
    "pending"->tr("正在检测","Checking")
    "failed"->tr("未收到响应","No response")
    "unknown"->tr("已响应，出口未知","Responded, exit unknown")
    else->masked(key)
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
    var round by rememberSession("status-round") { mutableIntStateOf(0) }
    val states=rememberSession("status-results") { mutableStateMapOf<String,JSONObject>() }
    val failures=rememberSession("status-failures") { mutableStateMapOf<String,Boolean>() }
    var checkedAt by rememberSession("status-time") {mutableLongStateOf(0L)}
    var checkedRound by rememberSession("status-checked-round") {mutableIntStateOf(-1)}
    val requestedRound=round
    val lifecycle=(LocalContext.current as? MainActivity)?.lifecycle
    LaunchedEffect(lifecycle,requestedRound,checkedRound,checkedAt) {
        lifecycle?.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            // A manual refresh or returning to a stale page must not start a timer
            // that cancels an in-flight batch before it can finish.
            if(checkedRound!=requestedRound) awaitCancellation()
            val age=(System.currentTimeMillis()-checkedAt).coerceAtLeast(0L)
            delay((120_000L-age).coerceIn(1000L,120_000L))
            round++
            awaitCancellation()
        }
    }
    SessionEffect("status-fetch",round) {
        coroutineScope {
        services.sortedByDescending { it.str("id")==selected }.forEach { item ->
            launch {
                val id=item.str("id")
                val data=optional {OneIpApi.status(id)}
                ensureActive()
                if(data!=null) {
                    states[id]=data
                    failures.remove(id)
                } else {
                    failures[id]=true
                    if(id !in states) states[id]=JSONObject()
                }
            }
        }
        }
        checkedAt=System.currentTimeMillis()
        checkedRound=requestedRound
    }
    Panel(Page.STATUS.title()+"  "+states.size+"/"+services.size,{Refresh {round++}}) {
        if(checkedRound!=requestedRound) Pending(tr("正在刷新服务状态","Refreshing service status"))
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
    val en=English.current
    val labels=listOf(tr("故障 / 维护","Issues"),tr("运行中","Healthy"),tr("待确认","Unknown"))
    val groups=services.filter {group.isBlank() || it.str("group")==group}.groupBy { item ->
        statusSection(states[item.str("id")]?.optJSONObject("status")?.str("indicator"),
            failures[item.str("id")] == true)
    }
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        labels.forEachIndexed {i,label->
            Column(Modifier.weight(1f).glassSurface().padding(11.dp)) {
                Note(label)
                CountUp(groups[i].orEmpty().size,when(i) {0->colors.error;1->good;else->muted})
            }
        }
    }
    labels.forEachIndexed { i,label ->
        val severity=listOf("critical","major","minor","maintenance")
        val rows=groups[i].orEmpty().sortedBy { item ->
            severity.indexOf(states[item.str("id")]?.optJSONObject("status")?.str("indicator").orEmpty())
        }
        if(rows.isNotEmpty()) Panel(label+" · "+rows.size) {
            rows.forEachIndexed {index,item->
                val id=item.str("id")
                val data=states[id]
                key(id) {
                    if(index>0) HorizontalDivider(color=colors.outlineVariant)
                    Column(Modifier.fillMaxWidth().heightIn(min=48.dp).clip(RoundedCornerShape(12.dp)).pressClick {selected=id}
                        .padding(vertical=7.dp)) {
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            SiteIcon(item.str("icon"))
                            Text(item.localized("name",en),Modifier.weight(1f),fontSize=14.sp,fontWeight=FontWeight.Medium)
                            if(data==null) WaitingOrb(compact=true)
                            else if(failures[id]==true || !data.has("status")) Badge(labels[2],muted)
                            else Indicator(data)
                            Text("  ›",color=muted)
                        }
                        data?.rows("incidents")?.firstOrNull()?.let {Note(it.str("name"),colors.error)}
                    }
                }
            }
        }
    }
    Note(tr("前台每两分钟自动检查。状态未知可能是接口暂时没有返回数据。","Checked every two minutes while visible. Unknown may mean the source did not respond."))
    services.firstOrNull {it.str("id")==selected}?.let { item->
        val data=states[selected]
        GlassDialog(item.localized("name",en)+tr(" · 服务详情"," · Service details"),{selected=""}) {
            if(item.has("note")) Note(item.localized("note",en))
            if(data==null) Pending()
            else {
                val stale=failures[selected]==true && data.has("status")
                if(stale) Note(tr("本次刷新失败，以下为上次成功结果。","Refresh failed; showing the previous successful result."))
                if(failures[selected]!=true) Indicator(data)
                Note(data.optJSONObject("status")?.str("description").orEmpty())
                Fact(tr("更新时间","Updated"),data.str("checkedAt","fetchedAt"))
                Fact(tr("数据来源","Source"),data.str("source"))
                if(!data.has("status")) Note(tr("未能获取状态，请稍后重试。","Status unavailable. Please retry later."))
                val components=data.rows("components")
                val incidents=data.rows("incidents")
                if(components.isNotEmpty()) {
                    HorizontalDivider(color=colors.outlineVariant)
                    Badge(tr("组件","Components")+" · "+components.size)
                    components.forEach {component ->
                        val status=component.str("status")
                        Fact(component.str("name"),status.replace('_',' '),if(status=="operational") good else muted)
                    }
                }
                if(incidents.isNotEmpty()) Badge(tr("事件","Incidents")+" · "+incidents.size,colors.error)
                incidents.forEach { Fact(it.str("name"),it.joinFields("status","updated_at"),colors.error) }
            }
            val link=item.str("page")
            if(link.startsWith("https://") && !link.contains("github",true) && selected!="19")
                Link(tr("服务页面 ↗","Service page ↗")) {uri.openUri(link)}
        }
    }
}
