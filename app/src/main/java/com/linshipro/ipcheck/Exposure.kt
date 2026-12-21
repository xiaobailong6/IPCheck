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

import java.net.*
import java.nio.ByteBuffer
import java.util.UUID

data class Resolver(val ip:String,val cc:String,val description:String,val source:String)

fun parseResolvers(name:String,data:JSONObject):List<Resolver> {
    data.optJSONObject("dns_resolver_info")?.let { entry ->
        val ip=entry.str("ip")
        return if(validIp(ip)) listOf(Resolver(ip,entry.str("cc"),entry.joinFields("cc","as_name"),name)) else emptyList()
    }
    return data.keys().asSequence().filter(::validIp).mapNotNull { ip ->
        when(val entry=data.opt(ip)) {
            is JSONObject -> Resolver(ip,entry.str("CountryCode"),entry.joinFields("Country","City","ISP"),name)
            is JSONArray -> Resolver(ip,entry.optString(0),(1 until entry.length()).joinToString(" · ") { entry.optString(it) },name)
            else -> null
        }
    }.toList()
}

private val dnsSources=listOf(
    Triple("Surfshark","ipv4.surfsharkdns.com/",5),
    Triple("Fastly","u.fastly-analytics.com/debug_resolver",5),
    Triple("BrowserLeaks DNS4","dns4.browserleaks.net/",3),
    Triple("BrowserLeaks DNS6","dns6.browserleaks.net/",3)
)
@Composable fun DnsPage() {
    val hits=rememberSession("dns-hits") { mutableStateListOf<Resolver>() }
    val exits=rememberSession("dns-exits") { mutableStateMapOf<String,String>() }
    var count by rememberSession("dns-count") { mutableIntStateOf(0) }
    var missed by rememberSession("dns-missed") { mutableIntStateOf(0) }
    val total=dnsSources.sumOf { it.third }
    Panel(Page.DNS.title()) {
        Note(tr("通过 Surfshark、Fastly 与 BrowserLeaks 采样，对照 HTTP 出口。公共 DNS 可能跨区。","Compare Surfshark, Fastly and BrowserLeaks samples with HTTP exits. Public DNS may operate across regions."))
        RunControl(autoStart=true) {
            count=0; missed=0; hits.clear(); exits.clear()
            coroutineScope {
                listOf(false,true).forEach { v6 -> launch {
                    val ip=optional { OneIpApi.echo(v6) } ?: return@launch
                    val geo=optional { OneIpApi.geo(ip) }
                    exits[ip]=geo?.str("country_code","countryCode").orEmpty().uppercase()
                } }
                dnsSources.forEach { (name,host,n) -> launch {
                    repeat(n) {
                        val token=UUID.randomUUID().toString().replace("-","").take(10)
                        val found=optional { parseResolvers(name,JSONObject(OneIpApi.text("https://$token.$host"))) }.orEmpty()
                        ensureActive()
                        if(found.isEmpty()) missed++
                        hits.addAll(found)
                        count++
                    }
                } }
            }
        }
        if(count>0) {
            LinearProgressIndicator(progress={count.toFloat()/total},modifier=Modifier.fillMaxWidth())
            Fact(tr("样本 · 未返回","Samples · unavailable"),"$count / $total · $missed")
        }
        exits.forEach { (ip,cc)-> Fact("HTTP "+flag(cc),ip) }
    }
    val countries=exits.values.filter {it.length==2}
    val byIp=hits.groupBy {it.ip}
    val known=hits.map {it.cc.uppercase()}.filter { it.matches(Regex("[A-Z]{2}")) }.distinct()
    if(count>0) Panel(tr("出口对照","Egress comparison")) {
        val mismatch=known.any {it !in countries}
        Badge(when {
            count<total ->tr("采样未完成","Incomplete")
            known.isEmpty() || countries.isEmpty()->tr("数据不足","Inconclusive")
            mismatch ->tr("存在跨区解析，请复核","Different regions observed")
            else->tr("已识别地区一致","Known regions match")
        })
        Fact(tr("解析器 · 地区","Resolvers · regions"),byIp.size.toString()+" · "+known.joinToString())
        Note(tr("地区差异本身不能证明泄漏。","A region mismatch alone does not prove a leak."))
    }
    val go=Go.current
    byIp.forEach { (ip,records) ->
        val r=records.first()
        Panel {
            Link(flag(r.cc)+" "+masked(ip)) {go(Page.IP,ip)}
            Note(r.description)
            Fact(tr("对照","Comparison"),when {
                r.cc.length!=2 || countries.isEmpty()->"—"
                r.cc.uppercase() in countries->tr("一致","Match")
                else->tr("跨区","Different")
            })
            val provider=listOf("Google","Cloudflare","Quad9","OpenDNS","NextDNS","AliDNS").firstOrNull { r.description.contains(it,true) }
            if(provider!=null) Badge("DNS · $provider")
            Fact(tr("来源 · 次数","Sources · count"),records.map { it.source }.distinct().joinToString()+" · "+records.size)
        }
    }
}

// RFC 5389. Address bytes start after the reserved byte, family and port.
// Match the response to our transaction and compare addresses without ports.
fun mappedAddress(packet:ByteArray,transaction:ByteArray):String? {
    if(packet.size<20 || transaction.size!=12) return null
    val b=ByteBuffer.wrap(packet)
    if(b.short.toInt()!=0x101) return null
    val end=20+(b.short.toInt() and 65535)
    if(end>packet.size || b.int!=0x2112A442 || !packet.copyOfRange(8,20).contentEquals(transaction)) return null
    b.position(20)
    while(b.position()+4<=end) {
        val type=b.short.toInt() and 65535
        val length=b.short.toInt() and 65535
        val start=b.position()
        if(start+length>end) return null
        if((type==0x20 || type==1) && length>=8) {
            val n=when(packet[start+1].toInt()) {1->4;2->16;else->return null}
            if(length!=4+n) return null
            val address=ByteArray(n) { i ->
                val value=packet[start+4+i].toInt()
                (if(type==0x20) value xor packet[4+i].toInt() else value).toByte()
            }
            return InetAddress.getByAddress(address).hostAddress
        }
        val next=start+((length+3) and -4)
        if(next>end) return null
        b.position(next)
    }
    return null
}
private suspend fun stun(host:String,port:Int)=withContext(Dispatchers.IO) {
    val transaction=ByteArray(12).also { java.security.SecureRandom().nextBytes(it) }
    val request=ByteBuffer.allocate(20).putShort(1).putShort(0).putInt(0x2112A442).put(transaction).array()
    DatagramSocket().use { socket ->
        socket.soTimeout=3500
        socket.connect(InetAddress.getByName(host),port)
        socket.send(DatagramPacket(request,request.size,socket.remoteSocketAddress))
        val packet=DatagramPacket(ByteArray(2048),2048)
        socket.receive(packet)
        mappedAddress(packet.data.copyOf(packet.length),transaction)
    }
}
@Composable fun Exposure() {
    val http=rememberSession("rtc-http") { mutableStateListOf<String>() }
    val udp=rememberSession("rtc-udp") { mutableStateMapOf<String,String>() }
    val local=rememberSession("rtc-local") { mutableStateListOf<String>() }
    var done by rememberSession("rtc-done") { mutableStateOf(false) }
    Panel(Page.RTC.title()+" · Android") {
        Note(tr("比较本机接口、HTTP 出口与 Google、Cloudflare 的 STUN 映射。无法读取其他浏览器的 ICE 候选。","Compares Android interfaces and HTTP exits with Google and Cloudflare STUN. Other browsers’ ICE candidates are private."))
        RunControl(autoStart=true) {
            done=false; http.clear(); udp.clear(); local.clear()
            local.addAll(withContext(Dispatchers.IO) {
                NetworkInterface.getNetworkInterfaces()?.toList().orEmpty().flatMap { it.inetAddresses.toList() }
                    .filterNot {it.isLoopbackAddress || it.isLinkLocalAddress}.mapNotNull {it.hostAddress?.substringBefore('%')}.distinct()
            })
            coroutineScope {
                listOf(false,true).forEach { v6 -> launch { optional {OneIpApi.echo(v6)}?.let {http.add(it)} } }
                listOf("stun.l.google.com" to 19302,"stun.cloudflare.com" to 3478).forEach { (host,port) ->
                    launch { udp[host]=optional {stun(host,port)}.orEmpty() }
                }
            }
            done=true
        }
        if(done) {
            val comparable=udp.values.filter { it.isNotBlank() && http.any { ip -> (':' in ip)==(':' in it) } }
            Badge(when {
                comparable.isEmpty()->tr("缺少同协议族样本","No comparable samples")
                comparable.any { addr->http.none {sameIp(it,addr)} } ->tr("UDP 与 HTTP 出口不同","Different UDP and HTTP exits")
                else->tr("可比地址一致","Comparable addresses match")
            })
        }
    }
    if(local.isNotEmpty()) Panel(tr("本机地址","Local addresses")) {local.forEach {Note(it)}}
    if(udp.isNotEmpty() || http.isNotEmpty()) Panel(tr("公网地址","Public addresses")) {
        http.forEach { Fact("HTTP",it) }
        udp.forEach { (host,ip) ->Fact(host,ip.ifBlank {"—"}) }
        (http+udp.values).filter { it.isNotBlank() }.distinct().forEach { ip ->
            Load("geo:$ip",{ OneIpApi.geo(ip) }) { Fact(ip,it.joinFields("country","city","isp")) }
        }
    }
}

@Composable fun RunControl(enabled:Boolean=true,autoStart:Boolean=false,block:suspend ()->Unit) {
    val bucket=Session.current
    var job by rememberSession("manual-job") { mutableStateOf<Job?>(null) }
    var stopping by rememberSession("manual-stopping") {mutableStateOf(false)}
    var message by rememberSession("manual-message") { mutableStateOf("") }
    var round by rememberSession("manual-round") { mutableIntStateOf(0) }
    val stop=tr("已停止","Stopped")
    val done=tr("已完成","Complete")
    fun start() {
        if(job!=null) return
        val nextRound=round+1
        round=nextRound
        message=""
        stopping=false
        val next=bucket.task("manual-job",listOf(nextRound),start=CoroutineStart.LAZY) {
            val self=currentCoroutineContext().job
            try {block();ensureActive();message=done}
            catch(e:Exception) {
                message=if(e is CancellationException) stop else e.message.orEmpty().take(130).ifEmpty {"Error"}
            } finally {if(job===self) {job=null;stopping=false}}
        }
        job=next
        next.start()
    }
    LaunchedEffect(enabled,autoStart) {
        if(enabled && autoStart && job==null && message.isEmpty()) start()
    }
    val running=job!=null
    Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
        GlassButton(enabled=!stopping && (enabled || running),onClick={
            // Completion can arrive between drawing the button and delivering this click.
            if(running) job?.let {stopping=true;it.cancel()} else start()
        }) {
            if(running) {
                WaitingOrb(compact=true)
                Spacer(Modifier.width(8.dp))
            }
            Text(when {stopping->tr("正在停止","Stopping");running->tr("停止检测","Stop test");else->tr("开始检测","Start")})
        }
        if(stopping) Note(tr("正在结束当前检测，请稍候…","Finishing the current test, please wait…"))
        else if(running) Note(tr("检测进行中，请稍候…","Testing, please wait…"))
        else if(message.isNotEmpty()) Note(message)
    }
}
