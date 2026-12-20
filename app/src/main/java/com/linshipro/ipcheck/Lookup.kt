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

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString

@Composable fun Lookup(initial:String,whois:Boolean) {
    var query by rememberSaveable(initial) { mutableStateOf(initial) }
    var run by rememberSession("lookup-round") { mutableIntStateOf(0) }
    val go=Go.current
    val clipboard=LocalClipboardManager.current
    val prefs=LocalContext.current.getSharedPreferences("lookup",android.content.Context.MODE_PRIVATE)
    val bucket=if(whois) "whois" else "ip"
    var history by remember(bucket) {
        mutableStateOf(runCatching {JSONArray(prefs.getString(bucket,"[]") ?: "[]").rows()}.getOrDefault(emptyList()))
    }
    var force by rememberSession("lookup-force") {mutableStateOf(false)}
    var isShowing by rememberSaveable {mutableStateOf(whois || initial.isBlank())}
    fun select(value:String,refresh:Boolean=false) {
        force=refresh || value.equals(query,true)
        query=value
        run++
        if(!whois) isShowing=false
    }
    val cached=history.firstOrNull {it.str("query").equals(query,true)}
    suspend fun lookup(q:String):JSONObject {
        if(!force && cached!=null) return cached.getJSONObject("data")
        val data=if(whois) OneIpApi.whois(q).getJSONObject("data") else OneIpApi.profile(q)
        currentCoroutineContext().ensureActive()
        val entry=JSONObject().put("query",q).put("time",System.currentTimeMillis()).put("data",data)
        val next=(listOf(entry)+history.filterNot {it.str("query").equals(q,true)}).take(10)
        val raw=withContext(Dispatchers.Default) {JSONArray(next).toString()}
        history=next
        prefs.edit().putString(bucket,raw).apply()
        force=false
        return data
    }
    Panel(if(whois) tr("WHOIS 查询","WHOIS lookup") else Page.IP.title(),{
        if(!whois) Link(if(isShowing) tr("收起","Hide") else tr("搜索","Search")) {isShowing=!isShowing}
    },help=if(whois) tr("输入域名、IP 地址或 AS 编号，从注册机构获取公开登记数据。","Look up public registration data for domains, IPs and AS numbers.")
        else tr("查询地址的地理位置、网络归属、信誉和路由。历史结果可手动更新。","View location, ownership, reputation and routing. Refresh saved results manually.")) {
        androidx.compose.animation.AnimatedVisibility(visible=isShowing) {
            Search(query,if(whois) tr("域名、IP 或 AS 编号","Domain, IP or ASN") else "IPv4 / IPv6") {select(it,true)}
        }
        val options=when {
            history.isNotEmpty()->history.map {it.str("query")}.take(if(whois) 10 else 6)
            whois->listOf("qq.com","1.1.1.1","AS15169")
            else->listOf("1.1.1.1","8.8.8.8","223.5.5.5")
        }
        Row(Modifier.horizontalScroll(rememberScrollState()),verticalAlignment=Alignment.CenterVertically) {
            Note(if(history.isEmpty()) tr("推荐查询","Suggestions") else tr("最近查询","Recent"))
            options.forEach {value-> Link(value) {select(value)} }
            if(history.isNotEmpty()) Link(tr("清空历史","Clear")) {
                prefs.edit().remove(bucket).apply()
                history=emptyList()
            }
        }
        if(cached!=null && !force) {
            val date=java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT,java.text.DateFormat.SHORT)
            Row(verticalAlignment=Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {Note(tr("已保存 · ","Saved · ")+date.format(java.util.Date(cached.optLong("time"))))}
                Refresh {select(query,true)}
            }
        }
        if(!whois && query.isEmpty()) Load("current-ip",{OneIpApi.api("/me").str("ip")}) { ip ->
            Link(tr("查询当前 IP","Check current IP")+"  "+masked(ip)) {select(ip)}
        }
        if(query.isNotBlank()) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { Note(query) }
                if(!Hidden.current) Link(tr("复制","Copy")) { clipboard.setText(AnnotatedString(query)) }
                if(!whois) Link("WHOIS") { go(Page.WHOIS,query) }
            }
        }
    }
    if(query.isBlank()) return
    SessionGroup("lookup-result",query,run) {
        when {
            whois -> Load("whois",{lookup(query)}) { data ->
                Registration(data)
                var expanded by rememberSaveable {mutableStateOf(false)}
                Panel {
                    Disclosure(tr("查看原始 RDAP 数据","Raw RDAP data"),expanded,{expanded=!expanded}) {
                        val raw=remember(data) {data.toString(2)}
                        androidx.compose.foundation.text.selection.SelectionContainer {
                            Text(masked(raw),fontFamily=androidx.compose.ui.text.font.FontFamily.Monospace,
                                fontSize=12.sp,lineHeight=19.sp)
                        }
                    }
                }
            }
            !validIp(query) -> Note(tr("请输入有效的 IPv4 或 IPv6 地址","Enter a valid IPv4 or IPv6 address"),colors.error)
            else -> {
                Load("profile",{lookup(query)}) { Profile(query,it) }
                Load("sources",{OneIpApi.sources(query)}) { result ->
                    Panel(tr("多源定位","Location sources")) {
                        val sources=result.rows("sources").filter { sameIp(it.str("ip"),query) }
                        if(sources.isEmpty()) Note("—")
                        sources.forEach { source ->
                            val value=if(Hidden.current) source.joinFields("country","region","city")
                                else source.joinFields("country","region","city","latitude","longitude")
                            Fact(source.str("source"),value)
                        }
                    }
                    result.optJSONObject("rdap")?.let { Registration(it) }
                }
                Load("network",{OneIpApi.network(query)}) { Routes(it) }
                Panel(tr("延迟与使用场景","Latency and usage")) {
                    Link(Page.PING.title()+" ›") {go(Page.PING,query)}
                    Note(tr("以下测试使用设备当前网络，查询其他 IP 时不会从该地址发起请求。","Website tests originate from this device, independently of the queried address."))
                    ScenarioTests()
                    Row { listOf(Page.SITES,Page.SPEED,Page.GPT).forEach {p->Link(p.title()){go(p,"")}} }
                }
            }
        }
    }
}

@Composable private fun Registration(d:JSONObject) {
    Panel(tr("注册信息","Registration")) {
        Fact(tr("名称","Name"),d.joinFields("ldhName","name","unicodeName"))
        Fact(tr("标识","Handle"),d.str("handle"))
        Fact(tr("类型","Type"),d.str("objectClassName","type"))
        Fact(tr("国家或地区","Country"),d.str("country","cc"))
        Fact(tr("起始地址","Start"),d.str("startAddress","startAutnum","start"))
        Fact(tr("结束地址","End"),d.str("endAddress","endAutnum","end"))
        Fact(tr("注册机构","Registry"),d.str("registry","registrar"))
        if(d.length()==0) Note("—")
    }
    if(d.has("events")) Panel(tr("注册日期","Dates")) {
        d.rows("events").forEach { Fact(it.str("eventAction"),it.str("eventDate")) }
    }
    if(d.has("status")) Panel(tr("域名状态","Status")) { Note(d.items("status")) }
    if(d.has("nameservers")) Panel(tr("名称服务器","Name servers")) {
        d.rows("nameservers").forEach { Note(it.str("ldhName","unicodeName")) }
    }
    if(d.has("entities")) Panel(tr("相关机构与联系人","Entities")) {
        d.rows("entities").forEach { entity ->
            Fact(entity.items("roles"),entity.str("handle").ifBlank {"—"})
            val fields=entity.optJSONArray("vcardArray")?.optJSONArray(1)
            if(fields!=null) for(i in 0 until fields.length()) {
                val field=fields.optJSONArray(i) ?: continue
                if(field.optString(0) in setOf("fn","org","email","tel")) Fact(field.optString(0),field.optString(3))
            }
        }
    }
    d.rows("notices").forEach { Panel(it.str("title")) { Note(it.items("description")) } }
}

@Composable private fun Profile(ip:String,info:JSONObject) {
    Panel {
        IpCard(tr("IP 画像","IP profile"),ip,info)
        val score=info.str("trust_score").toDoubleOrNull()?.takeIf { it in 0.0..100.0 }?.toInt()
        val level=profileLevel(info)
        Badge(when {
            info.optBoolean("is_public_service")->tr("公共服务网络 · 不评级","Public service · unrated")
            info.optBoolean("isResidential") && info.optBoolean("is_datacenter")->tr("住宅与机房标记冲突","Conflicting network types")
            level=="S"->tr("S · 优选住宅网络","S · Preferred residential")
            level!=null->tr("网络等级 ","Network tier ")+level
            else->tr("未评级 · 请核对标记与数据完整性","Unrated · check flags and missing fields")
        })
        if(score!=null) {
            val label=tr("IP 信誉分","IP score")
            Row(verticalAlignment=Alignment.CenterVertically) {
                Note(label)
                fieldExplanation(label)?.let { HelpIcon(label,it) }
            }
            LinearProgressIndicator(progress={score.coerceIn(0,100)/100f},modifier=Modifier.fillMaxWidth(),color=if(score>=75) good else colors.primary)
            Note(tr("信誉分 · 0–44 低，45–74 一般，75–89 良好，90–100 高","Score · 0–44 low, 45–74 fair, 75–89 good, 90–100 high"))
        }
        val primary=info.optDouble("latitude") in -90.0..90.0 && info.optDouble("longitude") in -180.0..180.0
        val alternate=info.rows("geo_sources").firstOrNull {it.optDouble("lat") in -90.0..90.0 && it.optDouble("lon") in -180.0..180.0}
        val lat=if(primary) info.optDouble("latitude") else alternate?.optDouble("lat") ?: Double.NaN
        val lon=if(primary) info.optDouble("longitude") else alternate?.optDouble("lon") ?: Double.NaN
        if(!Hidden.current && lat in -90.0..90.0 && lon in -180.0..180.0) {
            LocationTiles(Coordinates(lat,lon),false,Modifier.fillMaxWidth().height(205.dp))
            Fact(tr("经纬度","Coordinates"),"$lon, $lat")
        }
        Fact(tr("注册地","Registered"),info.str("registered_country_code"))
        Fact(tr("时区","Time zone"),info.str("timezone"))
        Fact(tr("组织","Organization"),info.str("asOrganization","company_name"))
        Fact("ASN",info.str("asn"))
        Fact(tr("ASN 类型","ASN type"),info.str("asn_kind"))
        Fact(tr("数据中心","Datacenter"),info.str("datacenter_name"))
        Fact(tr("ASN 下 IPv4 地址数","IPv4 addresses in ASN"),info.str("asn_ipv4_count"))
        Fact("CIDR",info.str("cidr"))
        info.optJSONObject("range")?.let { Fact(tr("地址范围","Range"),it.joinFields("first","last","count")) }
        Fact("rDNS",info.str("rdns"))
        Fact("RPKI",info.str("rpki_status"))
    }
    if(info.rows("geo_sources").isNotEmpty()) Panel(tr("ipbot 定位来源","ipbot location sources")) {
        info.rows("geo_sources").forEach { s ->
            val place=if(Hidden.current) s.joinFields("country","region","city") else s.joinFields("country","region","city","lat","lon")
            Fact(s.str("src"),place)
        }
    }
    Panel(tr("网络标记","Network flags")) {
        Note(tr("标记来自数据源。未知表示缺少结果，代理或 VPN 标记本身不能证明滥用。","Flags are provider observations. Missing fields are unknown. A VPN or proxy alone does not indicate abuse."))
        val labels=listOf("is_vpn" to "VPN","is_proxy" to tr("代理","Proxy"),"is_tor" to "Tor",
            "is_crawler" to tr("爬虫","Crawler"),"is_abuser" to tr("滥用记录","Abuse"),"is_bogon" to "Bogon",
            "is_public_service" to tr("公共服务","Public service"))
        labels.forEach { (key,name) ->
            when(info.opt(key)) {
                true -> Fact(name,tr("已标记","Detected"),colors.primary)
                false -> Fact(name,tr("未标记","Not flagged"),good)
                else -> Fact(name,tr("未知","Unknown"),muted)
            }
        }
        val threats=info.optJSONObject("intelligence")?.optJSONArray("threats")
        if(threats!=null) for(i in 0 until threats.length()) {
            Note(threats.optJSONObject(i)?.joinFields("label","severity") ?: threats.optString(i),colors.error)
        }
    }
    if(info.rows("history").isNotEmpty()) Panel(tr("位置与 ASN 历史","Location and ASN history")) {
        info.rows("history").forEach { Fact(it.joinFields("from","to"),it.joinFields("country_code","region","city","asn","organization")) }
    }
    if(info.rows("related_domains").isNotEmpty()) Panel(tr("关联域名","Related domains")) {
        info.rows("related_domains").forEach { Fact(it.str("via"),it.str("domain")) }
    }
}

@Composable fun WorldMap(lat:Double,lon:Double,compact:Boolean=false,
    points:Map<String,Coordinates> = emptyMap(),onSelect:(String)->Unit={}) {
    val ctx=LocalContext.current
    val land=remember {
        ctx.assets.open("land.txt").bufferedReader().useLines { lines ->
            Path().apply {
                lines.filter {it.isNotBlank()}.forEach { line ->
                    line.trim().split(' ').forEachIndexed { i,pt ->
                        val x=pt.substringBefore(',').toFloat()/10f+180f
                        val y=90f-pt.substringAfter(',').toFloat()/10f
                        if(i==0) moveTo(x,y) else lineTo(x,y)
                    }
                    close()
                }
            }
        }
    }
    val tint=colors.primary
    val markers=if(points.isEmpty() && lat.isFinite() && lon.isFinite()) mapOf("" to Coordinates(lat,lon)) else points
    fun xy(c:Coordinates,w:Float,h:Float)=Offset((c.lon.toFloat()+180f)*w/360f,(90f-c.lat.toFloat())*h/180f)
    val taps=if(points.isEmpty()) Modifier else Modifier.pointerInput(points) {
        detectTapGestures { touch ->
            fun distance(c:Coordinates)=(xy(c,size.width.toFloat(),size.height.toFloat())-touch).getDistance()
            points.minByOrNull {distance(it.value)}?.takeIf {distance(it.value)<24.dp.toPx()}?.let {onSelect(it.key)}
        }
    }
    Canvas((if(compact) Modifier.fillMaxSize() else Modifier.fillMaxWidth().aspectRatio(2f))
        .then(taps).background(colors.surfaceVariant,RoundedCornerShape(9.dp))) {
        scale(size.width/360f,size.height/180f,pivot=Offset.Zero) { drawPath(land,tint.copy(.24f)) }
        markers.values.forEach { c ->
            val p=xy(c,size.width,size.height)
            drawCircle(tint.copy(.23f),10.dp.toPx(),p)
            drawCircle(Color.White,6.dp.toPx(),p)
            drawCircle(tint,4.dp.toPx(),p)
        }
    }
    if(!compact) Note("Natural Earth · 1:110m")
}

@Composable private fun RouteDiagram(topology:JSONObject) {
    val tiers=listOf("origins","direct","secondary").map {field ->
        topology.rows(field).sortedByDescending {it.optInt("count")}.take(5).map {it.str("asn")}
    }
    if(tiers[0].isEmpty() || tiers[1].isEmpty()) return
    val count=if(tiers[2].isEmpty()) 2 else 3
    val cols=tiers.take(count)
    val links=listOf(topology.rows("edges"),topology.rows("secondaryEdges"))
    val tint=colors.primary
    val height=(cols.maxOf {it.size}*46).dp
    val heads=listOf(tr("起源","Origin"),tr("直接上游","Direct"),tr("二级上游","Secondary"))
    Row(Modifier.fillMaxWidth()) {
        repeat(count) {i ->
            Box(Modifier.weight(1f),contentAlignment=Alignment.Center) {Note(heads[i])}
        }
    }
    Box(Modifier.fillMaxWidth().height(height).background(colors.surfaceVariant,RoundedCornerShape(9.dp))) {
        Canvas(Modifier.fillMaxSize()) {
            val w=size.width/count
            for(i in 0 until count-1) {
                links[i].forEach {edge ->
                    val a=cols[i].indexOf(edge.str(if(i==0) "origin" else "direct"))
                    val b=cols[i+1].indexOf(edge.str(if(i==0) "direct" else "secondary"))
                    if(a>=0 && b>=0) {
                        val x=w*(i+.5f)
                        val y=size.height*(a+.5f)/cols[i].size
                        val next=size.height*(b+.5f)/cols[i+1].size
                        val curve=Path().apply {
                            moveTo(x,y)
                            cubicTo(x+w*.65f,y,x+w*.35f,next,x+w,next)
                        }
                        val weight=edge.optInt("share").coerceIn(0,100)
                        drawPath(curve,tint.copy(.44f),style=androidx.compose.ui.graphics.drawscope.Stroke(
                            width=(1f+weight/33f).dp.toPx()))
                    }
                }
            }
        }
        Row(Modifier.fillMaxSize()) {
            cols.forEach {nodes ->
                Column(Modifier.weight(1f).fillMaxHeight(),verticalArrangement=Arrangement.SpaceAround,
                    horizontalAlignment=Alignment.CenterHorizontally) {
                    nodes.forEach {asn ->
                        Text("AS"+asn.removePrefix("AS"),Modifier.background(colors.surface,RoundedCornerShape(6.dp))
                            .padding(horizontal=5.dp,vertical=4.dp),color=tint,fontSize=10.sp,lineHeight=14.sp)
                    }
                }
            }
        }
    }
    Note(tr("图中每层最多显示五个观测路径数最多的节点。下方列出返回的全部节点与连接。",
        "Diagram shows up to five nodes by observed paths per tier. All reported nodes and links follow."))
}

@Composable private fun Routes(d:JSONObject) {
    Panel(tr("BGP 路由拓扑","BGP topology")) {
        Fact(tr("前缀","Prefix"),d.str("prefix").ifBlank { "—" })
        Fact("ASN",d.items("asns"))
        Fact("PTR",d.str("ptr"))
        d.rows("validations").forEach { Fact("RPKI · AS"+it.str("asn"),it.str("status")) }
        d.optJSONObject("topology")?.let { t ->
            Fact(tr("观测路径","Observed paths"),t.str("observedPaths"))
            Fact(tr("采集时间","Observation time"),t.str("queryTime"))
            RouteDiagram(t)
            listOf("origins" to tr("起源","Origins"),"direct" to tr("直接上游","Direct upstream"),
                "secondary" to tr("二级上游","Secondary")).forEach { (key,label) ->
                val nodes=t.rows(key)
                if(nodes.isNotEmpty()) Badge(label)
                nodes.forEach { node ->
                    Fact("AS"+node.str("asn"),listOf(node.joinFields("name","count"),node.str("share").takeIf {it.isNotEmpty()}?.plus("%").orEmpty()).filter {it.isNotEmpty()}.joinToString(" · "))
                    if(node.optBoolean("tier1")) Badge("Tier 1")
                    if(node.has("via")) Fact(tr("途经","Via"),node.items("via"))
                    val share=node.optDouble("share")
                    if(share.isFinite()) LinearProgressIndicator(progress={ (share/100).toFloat().coerceIn(0f,1f) },modifier=Modifier.fillMaxWidth())
                }
            }
            (t.rows("edges")+t.rows("secondaryEdges")).forEach {
                Fact("AS"+it.str("origin","direct")+" → AS"+it.str("secondary","direct"),it.str("count"))
            }
        }
    }
}
