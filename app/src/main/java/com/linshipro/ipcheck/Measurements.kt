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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import java.net.IDN
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.roundToInt
import java.util.Locale

private const val GP="https://api.globalping.io/v1/measurements"
private val continents=listOf("","AS","EU","NA","SA","AF","OC","custom","preset")

fun measurementRequest(host:String,https:Boolean,region:String,selected:List<Pair<String,String>>):JSONObject {
    val locations=JSONArray()
    when(region) {
        "" -> continents.subList(1,7).forEach {locations.put(JSONObject().put("continent",it).put("limit",1))}
        "preset" -> listOf("US","DE","GB","FR","JP","CA","CN","KR").forEach {
            locations.put(JSONObject().put("country",it).put("limit",1))
        }
        "custom" -> selected.forEach { (cc,city)->locations.put(JSONObject().put("country",cc).put("city",city).put("limit",1)) }
        else -> locations.put(JSONObject().put("continent",region).put("limit",4))
    }
    require(locations.length()>0)
    val body=JSONObject().put("type",if(https) "http" else "ping").put("target",host)
        .put("locations",locations).put("inProgressUpdates",true)
    if(https) body.put("measurementOptions",JSONObject().put("protocol","HTTPS")
        .put("request",JSONObject().put("method","HEAD")))
    return body
}

@Composable fun Ping(initial:String) {
    var target by rememberSaveable { mutableStateOf(initial) }
    var region by rememberSaveable { mutableStateOf(if(initial.isEmpty()) "" else "preset") }
    var https by rememberSaveable { mutableStateOf(false) }
    var search by rememberSession("ping-search") { mutableStateOf("") }
    val selected=rememberSession("ping-selected") { mutableStateListOf<Pair<String,String>>() }
    var measurement by rememberSession("ping-result") { mutableStateOf<JSONObject?>(null) }
    var submitted by rememberSession("ping-submitted") { mutableStateOf("") }
    Panel(Page.PING.title()) {
        Note(tr("使用 Globalping 公开测量。仅填写你有权检测的公网地址。目标和结果可能公开，停止仅取消本机轮询。","Public Globalping test. Only check authorized public targets. Results and target may be public. Stop ends local polling."))
        OutlinedTextField(target,{target=it.take(253)},Modifier.fillMaxWidth().glassSurface(RoundedCornerShape(16.dp)),
            shape=RoundedCornerShape(16.dp),placeholder={ Note(tr("公网 IP 或域名","Public IP or domain")) },singleLine=true,
            visualTransformation=if(Hidden.current) PasswordVisualTransformation() else VisualTransformation.None)
        Choices(listOf(false,true),https,{if(it) "HTTPS" else "ICMP"}) {https=it}
        val names=if(English.current) listOf("Global","Asia","Europe","N. America","S. America","Africa","Oceania","Custom","8 countries")
            else listOf("全球","亚洲","欧洲","北美洲","南美洲","非洲","大洋洲","自选","八国延迟")
        Choices(continents,region,{names[continents.indexOf(it)]}) {region=it}
        if(region=="preset") Note(tr("美国、德国、英国、法国、日本、加拿大、中国、韩国各选一个可用测点。","One available probe per country in US, DE, GB, FR, JP, CA, CN and KR."))
        if(region=="custom") {
            Load("globalping-nodes",{OneIpApi.nodes()}) { nodes ->
                OutlinedTextField(search,{search=it},Modifier.fillMaxWidth().glassSurface(RoundedCornerShape(16.dp)),
                    shape=RoundedCornerShape(16.dp),singleLine=true,placeholder={Note(tr("搜索国家或城市","Country or city"))})
                var limit by remember(search) {mutableIntStateOf(12)}
                val matches=remember(search,nodes) {nodes.filter { it.joinFields("cc","city","name").contains(search.trim(),true) }}
                Note(tr("已选 ","Selected ")+selected.size+"/6")
                matches.take(limit).forEach { n ->
                    val place=n.str("cc").uppercase() to n.str("city","name")
                    Row(Modifier.fillMaxWidth().clickable {
                        if(place in selected) selected.remove(place) else if(selected.size<6) selected.add(place)
                    },verticalAlignment=Alignment.CenterVertically) {
                        Checkbox(place in selected,null)
                        Text(flag(place.first)+" "+place.second+"  ·  "+n.str("probes"),Modifier.padding(8.dp),fontSize=13.sp)
                    }
                }
                if(limit<matches.size) Link(tr("查看更多","More")) {limit+=20}
            }
        }
        RunControl(target.isNotBlank() && (region!="custom" || selected.isNotEmpty())) {
            val host=target.trim().let {if(validIp(it)) it else IDN.toASCII(it,IDN.USE_STD3_ASCII_RULES)}
            require(validIp(host) || ('.' in host && host.length<=253)) { "Invalid target" }
            val body=measurementRequest(host,https,region,selected.toList())
            submitted=host+" · "+if(https) "HTTPS" else "ICMP"
            measurement=null
            val id=JSONObject(OneIpApi.text(GP,body)).getString("id")
            require(Regex("[A-Za-z0-9_-]{6,100}").matches(id))
            repeat(22) {
                delay(2000)
                val result=JSONObject(OneIpApi.text("$GP/$id"))
                measurement=result
                if(result.str("status")=="finished") return@RunControl
            }
            error("Globalping · Timeout")
        }
    }
    measurement?.let { data ->
        val rows=data.rows("results")
        val done=rows.count { it.optJSONObject("result")?.str("status") in listOf("finished","failed") }
        Panel(masked(submitted)) {
            Fact(tr("已返回","Returned"),"$done / "+rows.size)
            if(rows.isNotEmpty()) LinearProgressIndicator(progress={done.toFloat()/rows.size},modifier=Modifier.fillMaxWidth())
        }
        rows.forEach { row ->
            val probe=row.optJSONObject("probe") ?: JSONObject()
            val result=row.optJSONObject("result") ?: JSONObject()
            Panel(flag(probe.str("country"))+" "+probe.str("city")) {
                Fact(probe.str("network"),result.str("status"))
                Fact("IP",result.str("resolvedAddress"))
                Fact("HTTP",result.str("statusCode"))
                result.optJSONObject("timings")?.let { timing ->
                    listOf("dns","tcp","tls","firstByte","total").forEach { field ->
                        if(!timing.isNull(field)) Fact(field,timing.str(field)+" ms")
                    }
                }
                result.optJSONObject("stats")?.let { stats ->
                    Fact("Min / Avg / Max",listOf("min","avg","max").joinToString(" / "){stats.str(it).ifBlank {"—"}}+" ms")
                    val avg=stats.optDouble("avg")
                    if(avg.isFinite()) LinearProgressIndicator(progress={(avg/500).toFloat().coerceIn(0f,1f)},modifier=Modifier.fillMaxWidth())
                    if(!stats.isNull("loss")) Fact(tr("丢包","Loss"),stats.str("loss")+"%")
                }
            }
        }
    }
}

private const val CF="https://speed.cloudflare.com"
private fun now()=System.nanoTime()/1_000_000
private suspend fun latency():Int=OneIpApi.request("$CF/__down?bytes=0&r="+UUID.randomUUID(),3500) { c ->
    val start=now()
    check(c.responseCode==200 && c.contentType?.contains("html")!=true)
    c.inputStream.use {it.read()}
    (now()-start).toInt()
}
private data class Transfer(val bytes:Int=0,val points:List<Float> = emptyList(),val loaded:Int?=null)
private suspend fun transfer(upload:Boolean,connections:Int,publish:(Transfer)->Unit)=coroutineScope {
    val limit=if(upload) 100_000_000 else 200_000_000
    val payload=if(upload) withContext(Dispatchers.Default) {ByteArray(8_000_000).also {java.security.SecureRandom().nextBytes(it)}} else ByteArray(0)
    val completed=AtomicInteger()
    var reserved=0
    val samples=mutableListOf<Int>()
    val points=mutableListOf<Float>()
    val start=now()
    fun sample() {
        val bytes=completed.get()
        if(bytes>0) points.add(bytes*8f/(now()-start).coerceAtLeast(1)/1000)
        publish(Transfer(bytes,points.toList(),median(samples)))
    }
    val ticker=launch {while(isActive) {delay(250);sample()} }
    val loadProbe=launch {while(isActive) {delay(400);optional {latency()}?.let {samples.add(it)}}}
    try {
        List(connections) {
            launch {
                var size=if(upload) 250_000 else 1_000_000
                val job=currentCoroutineContext().job
                while(isActive && reserved<limit && now()-start<10000) {
                    val count=minOf(limit-reserved,size)
                    reserved+=count
                    val sent=now()
                    val path=if(upload) "__up?" else "__down?bytes=$count&"
                    OneIpApi.request("$CF/$path"+"r="+UUID.randomUUID(),5000) { c ->
                        if(upload) {
                            c.doOutput=true
                            c.requestMethod="POST"
                            c.setRequestProperty("Content-Type","text/plain")
                            c.setFixedLengthStreamingMode(count)
                            c.outputStream.use { out ->
                                var pos=0
                                while(pos<count) {
                                    job.ensureActive()
                                    val n=minOf(count-pos,65536)
                                    out.write(payload,pos,n)
                                    pos+=n
                                }
                            }
                        }
                        check(c.responseCode in 200..299 && c.contentType?.contains("html")!=true) { "Invalid speed response" }
                        if(upload) completed.addAndGet(count)
                        else c.inputStream.use { stream ->
                            val buffer=ByteArray(65536)
                            var left=count
                            while(left>0 && now()-start<10000) {
                                job.ensureActive()
                                val n=stream.read(buffer,0,minOf(left,buffer.size))
                                if(n<0) break
                                completed.addAndGet(n)
                                left-=n
                            }
                        }
                    }
                    size=(count*1000L/(now()-sent).coerceAtLeast(1)).coerceIn(64000L,if(upload) 8000000L else 16000000L).toInt()
                }
            }
        }.joinAll()
        check(completed.get()>0) { "No transfer samples" }
        sample()
    } finally { ticker.cancel();loadProbe.cancel() }
}
@Composable fun Speed() {
    var count by rememberSaveable { mutableIntStateOf(4) }
    var phase by rememberSession("speed-phase") {mutableIntStateOf(0)}
    var node by rememberSession("speed-node") { mutableStateOf("") }
    val idle=rememberSession("speed-idle") { mutableStateListOf<Int>() }
    var down by rememberSession("speed-down") {mutableStateOf(Transfer())}
    var up by rememberSession("speed-up") {mutableStateOf(Transfer())}
    val labels=if(English.current) listOf("Cloudflare","Latency","Download","Upload") else listOf("Cloudflare","延迟","下载","上传")
    Panel(Page.SPEED.title()+" · "+labels[phase]) {
        Note(tr("Cloudflare · 每阶段约 10 秒，最多下载 200 MB、上传 100 MB，可能产生流量费用。","Cloudflare · About 10 seconds per phase, up to 200 MB down and 100 MB up. Data charges may apply."))
        if(phase==0) Choices(listOf(1,4),count,{it.toString()+tr(" 连接"," connections")}) {count=it}
        RunControl {
            phase=1; idle.clear();down=Transfer();up=Transfer()
            try {
                node=optional { OneIpApi.trace("speed.cloudflare.com")["colo"] }.orEmpty()
                repeat(8) { idle.add(latency()) }
                phase=2
                transfer(false,count) {down=it}
                phase=3
                transfer(true,count) {up=it}
            } finally {phase=0}
        }
        Fact(tr("边缘节点","Edge"),node)
        Fact(labels[1],median(idle)?.let { "$it ms" } ?: "—")
        if(idle.size>1) Fact(tr("抖动","Jitter"),idle.zipWithNext {a,b->abs(a-b)}.average().roundToInt().toString()+" ms")
    }
    listOf(down,up).forEachIndexed { i,r ->
        Panel(labels[2+i]) {
            Text(r.points.lastOrNull()?.let {String.format(Locale.US,"%.1f Mbps",it)} ?: "— Mbps",
                fontSize=26.sp,fontWeight=FontWeight.Bold,color=colors.primary)
            val tint=colors.primary
            Canvas(Modifier.fillMaxWidth().height(72.dp).glassSurface(RoundedCornerShape(14.dp))) {
                val top=(r.points.maxOrNull() ?: 1f).coerceAtLeast(1f)
                r.points.forEachIndexed { index,value ->
                    val dx=size.width/r.points.size
                    drawLine(tint,Offset(dx*(index+.5f),size.height),Offset(dx*(index+.5f),size.height*(1-value/top)),dx*.74f)
                }
            }
            Fact(tr("已传输","Transferred"),String.format(Locale.US,"%.2f MB",r.bytes/1e6))
            Fact(tr("负载延迟","Loaded latency"),r.loaded?.let {"$it ms"} ?: "—")
        }
    }
}
