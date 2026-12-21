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

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import java.security.MessageDigest
import java.util.Locale
import java.util.TimeZone

private val platforms=listOf(
    Triple("ChatGPT","chatgpt.com","9"),Triple("Gemini","gemini.google.com","31"),
    Triple("Claude","claude.ai","4"),Triple("DeepSeek","chat.deepseek.com","32"),
    Triple("Grok","grok.com","33"),Triple("Perplexity","www.perplexity.ai","10"),
    Triple("Qwen","chat.qwen.ai","34"),Triple("Kimi","www.kimi.com","35")
)

@Composable fun AiSummary() {
    val go=Go.current
    Panel(tr("AI 访问概览","AI access"),help=tr("显示公开资源的响应时间。收到响应不能确认登录和对话功能可用。","Public resource latency does not verify login or chat availability.")) {
        val columns=if(LocalDensity.current.fontScale>1.3f) 1 else 2
        platforms.chunked(columns).forEach { row ->
            Row(horizontalArrangement=Arrangement.spacedBy(14.dp)) {
                row.forEach { (name,host,id) ->
                    Row(Modifier.weight(1f).pressClick {
                        when(name) {
                            "ChatGPT"->go(Page.GPT,"")
                            "Claude"->go(Page.CLAUDE,"")
                            else->go(Page.STATUS,id)
                        }
                    }.heightIn(min=48.dp).padding(vertical=4.dp),verticalAlignment=Alignment.CenterVertically) {
                        SiteIcon("https://icons.duckduckgo.com/ip3/$host.ico")
                        Text(if(name=="Qwen") tr("通义千问",name) else name,Modifier.weight(1f),fontSize=12.sp,lineHeight=16.sp)
                        Box(Modifier.width(58.dp),contentAlignment=Alignment.CenterEnd) {
                            Load("ai-probe:$host",{
                                optional {
                                    val start=System.nanoTime()
                                    when(host) {
                                        "claude.ai","www.perplexity.ai"->OneIpApi.trace(host)
                                        "gemini.google.com"->OneIpApi.probe("https://$host/robots.txt")
                                        else->OneIpApi.probe("https://$host/favicon.ico")
                                    }
                                    ((System.nanoTime()-start)/1_000_000).toInt()
                                } ?: -1
                            },pending={WaitingOrb(compact=true)}) { ms ->
                                if(ms<0) Note("×",colors.error)
                                else Note("$ms ms",if(ms<100) good else if(ms<400) Color(0xffb78013) else colors.error)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable fun Ai(gpt:Boolean) {
    val host=if(gpt) "chatgpt.com" else "claude.ai"
    val api=if(gpt) "https://api.openai.com/v1" else "https://api.anthropic.com"
    val go=Go.current
    val uri=LocalUriHandler.current
    var run by rememberSession("ai-round") {mutableIntStateOf(0)}
    SessionGroup("ai",run) {
        Panel(if(gpt) Page.GPT.title() else Page.CLAUDE.title(),{Refresh {run++}}) {
            Note(tr("仅检测公开站点的响应和出口，无需登录。HTTP 结果无法判定账号或地区是否可用。","Checks public responses and egress without login. HTTP results do not establish account or regional availability."))
            val endpoints=if(gpt) listOf("https://chatgpt.com/favicon.ico","https://api.openai.com/favicon.ico")
                else listOf("https://claude.ai/cdn-cgi/trace","https://anthropic.com/favicon.ico")
            endpoints.forEach { url ->
                Load("probe:$url",{ OneIpApi.probe(url) },url.removePrefix("https://")+" · ") { (status,ms) ->
                    Fact(url.removePrefix("https://").substringBefore("/"),"HTTP $status · $ms ms",if(status<400) good else muted)
                }
            }
            val id=if(gpt) "9" else "4"
            Row(verticalAlignment=Alignment.CenterVertically) {
                Link(Page.STATUS.title()) {go(Page.STATUS,id)}
                Load("status:$id",{OneIpApi.status(id)}) {Indicator(it)}
            }
            Row {
                Link(tr("官网 ↗","Website ↗")) {uri.openUri("https://$host/")}
                Link("API ↗") {uri.openUri(api)}
            }
            Link(tr("开发文档 ↗","Documentation ↗")) {uri.openUri(if(gpt) "https://platform.openai.com/docs/overview" else "https://platform.claude.com/docs/en/api/overview")}
        }
        val results=rememberSession("egress-results") { mutableStateMapOf<String,String>() }
        val domestic=tr("国内出口","China")
        val labels=listOf(domestic,"Cloudflare",host)
        Panel(tr("分流出口","Egress routes")) {
            labels.forEachIndexed { i,label ->
                Load("egress:$i",{
                    val ip=if(i==0) OneIpApi.domestic() else OneIpApi.trace(if(i==1) "1.1.1.1" else host).getValue("ip")
                    results[i.toString()]=ip
                    ip
                },label+" · ") { ip ->
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Text(label,Modifier.weight(1f),fontSize=13.sp)
                        Link(masked(ip)) {go(Page.IP,ip)}
                    }
                    Load("geo:$ip",{OneIpApi.geo(ip)}) {Note(it.joinFields("country","region","city","isp"))}
                }
            }
            val cf=results["1"]
            val exit=results["2"]
            if(cf!=null && exit!=null) Badge(if(sameIp(cf,exit)) tr("与 Cloudflare 出口一致","Matches Cloudflare") else tr("与 Cloudflare 出口不同","Different from Cloudflare"))
        }
        ExitHistory(host,results["2"])
        if(!gpt) Panel(tr("设备环境 · Android","Device · Android")) {
            Fact(tr("语言","Languages"),LocalConfiguration.current.locales.toLanguageTags())
            Fact(tr("系统时区","System zone"),TimeZone.getDefault().id)
            Fact(tr("机型","Model"),Build.MANUFACTURER+" "+Build.MODEL)
            results["2"]?.let { ip -> Load("profile:$ip",{OneIpApi.profile(ip)}) { info ->
                val zone=info.str("timezone")
                if(zone.isNotBlank()) {
                    Fact(tr("出口时区","Exit zone"),zone)
                    Badge(if(zone==TimeZone.getDefault().id) tr("时区标识一致","Same zone ID") else tr("时区标识不同","Different zone ID"))
                }
            } }
            Note(tr("网页的浏览器信号评分不适用于 Android 客户端。","The browser signal score does not apply to this Android client."))
        }
    }
}

@Composable private fun ExitHistory(host:String,ip:String?) {
    val ctx=LocalContext.current
    val prefs=remember {ctx.getSharedPreferences("ai-history",Context.MODE_PRIVATE)}
    var expanded by rememberSaveable {mutableStateOf(false)}
    var history by remember(host) {
        mutableStateOf(runCatching {JSONArray(prefs.getString(host,"[]") ?: "[]").rows()}.getOrDefault(emptyList()))
    }
    LaunchedEffect(host,ip) {
        if(ip!=null && history.firstOrNull()?.str("ip")!=ip) {
            val event=JSONObject().put("ip",ip).put("time",System.currentTimeMillis())
            history=(listOf(event)+history).take(20)
            prefs.edit().putString(host,JSONArray(history).toString()).apply()
        }
    }
    Panel {
        Disclosure(tr("出口历史  ·  ","Exit history  ·  ")+history.size+tr(" 条 · 本机"," on this device"),
            expanded,{expanded=!expanded}) {
            Note(tr("仅在本机保留最近 20 条变更。","Up to 20 changes stored on this device."))
            if(history.isNotEmpty()) Link(tr("清空历史","Clear history")) {
                prefs.edit().remove(host).apply()
                history=emptyList()
            }
            val format=remember {java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT,java.text.DateFormat.SHORT)}
            history.forEach {entry -> Fact(entry.str("ip"),format.format(java.util.Date(entry.optLong("time")))) }
        }
    }
}

@Composable fun Device(page:Page) {
    val ctx=LocalContext.current
    val config=LocalConfiguration.current
    val metrics=ctx.resources.displayMetrics
    val cm=ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    var run by rememberSession("device-round") {mutableIntStateOf(0)}
    Panel(page.title()+" · Android",{Refresh {run++}},help=tr("这些数据来自 IPCheck 进程可见的设备与网络信息，不代表 Chrome 或其他浏览器。","These readings describe IPCheck on Android. They do not describe Chrome or other browsers.")) {}
    SessionGroup("device",run) {
        val net=cm.activeNetwork
        val caps=cm.getNetworkCapabilities(net)
        val props=cm.getLinkProperties(net)
        val mem=ActivityManager.MemoryInfo()
        (ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(mem)
        val fields=linkedMapOf("Android" to Build.VERSION.RELEASE,"SDK" to Build.VERSION.SDK_INT.toString(),
            tr("设备","Device") to (Build.MANUFACTURER+" "+Build.MODEL),
            "ABI" to Build.SUPPORTED_ABIS.joinToString(),
            tr("语言","Language") to config.locales.toLanguageTags(),
            tr("时区","Time zone") to TimeZone.getDefault().id,
            tr("屏幕","Screen") to (metrics.widthPixels.toString()+" × "+metrics.heightPixels+" px"),
            tr("窗口","Window") to (config.screenWidthDp.toString()+" × "+config.screenHeightDp+" dp"),
            "DPI" to metrics.densityDpi.toString(),
            "CPU" to Runtime.getRuntime().availableProcessors().toString(),
            "RAM" to (mem.totalMem/1048576).toString()+" MiB")
        val yes=tr("是","Yes")
        val no=tr("否","No")
        when(page) {
            Page.ENV -> {
                Panel(tr("环境信息","Environment")) { fields.forEach { (k,v)->Fact(k,v) } }
                Panel(tr("网络接口","Network interface")) {
                    Fact(tr("接口","Interface"),props?.interfaceName ?: "—")
                    Fact("DNS",props?.dnsServers?.mapNotNull { it.hostAddress }?.joinToString().orEmpty())
                    Fact("VPN",if(caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN)==true) yes else no)
                    Fact(tr("按流量计费","Metered"),if(cm.isActiveNetworkMetered) yes else no)
                    if(Build.VERSION.SDK_INT>=28) Fact(tr("私人 DNS","Private DNS"),if(props?.isPrivateDnsActive==true) yes else no)
                }
            }
            Page.PRINT -> {
                val hash=MessageDigest.getInstance("SHA-256").digest(fields.values.joinToString("|").toByteArray())
                    .joinToString("") { "%02x".format(it) }
                var tlsView by rememberSaveable {mutableStateOf(false)}
                Choices(listOf(false,true),tlsView,{if(it) "JA3 / JA4" else tr("本地环境摘要","Local digest")}) {tlsView=it}
                if(!tlsView) Panel(tr("本地环境摘要","Local environment digest")) {
                    Note(tr("由下列配置在本机生成。配置改变时摘要也会改变，不作为设备唯一标识。","Generated locally from the values below. Changes with configuration and is not a unique device ID."))
                    if(Hidden.current) Badge("••••••") else Note(hash,colors.primary)
                    fields.forEach { (k,v)-> Fact(k,v) }
                }
                else Panel("TLS · IPCheck",help=tr("服务器观察本次 Android 网络请求的 TLS 握手信息。未提供的字段显示横线。","TLS values observed by the server for this Android connection. Missing fields are shown as dashes.")) {
                    Load("tls",{OneIpApi.api("/browser/tls-fingerprint")}) { tls ->
                        listOf("tlsVersion","tlsCipher","ja3","ja4","source").forEach { name ->
                            Fact(name,if(Hidden.current && name.startsWith("ja")) "••••••" else tls.str(name).ifBlank {"—"})
                        }
                    }
                }
            }
            Page.CHECKS -> Panel(tr("环境对照","Consistency checks")) {
                val match=tr("一致","Match")
                val diff=tr("有差异","Different")
                val appLanguage=if(English.current) "en" else "zh"
                Fact(tr("系统与应用语言","System vs app locale"),if(config.locales[0].language==appLanguage) match else diff)
                Fact(tr("像素密度","Display density"),if(config.densityDpi==metrics.densityDpi) match else diff)
                Fact(tr("网络已验证","Validated network"),if(caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)==true) yes else no)
                Load("me",{OneIpApi.api("/me")}) { me ->
                    val zone=me.str("timezone")
                    Fact(tr("设备时区","Device zone"),TimeZone.getDefault().id)
                    Fact(tr("出口时区","Egress zone"),zone.ifEmpty {"—"})
                    if(zone.isNotBlank()) Fact(tr("时区标识","Zone IDs"),if(zone==TimeZone.getDefault().id) match else diff)
                }
            }
            Page.PRIVACY -> Panel(tr("应用权限与能力","App permissions")) {
                @Suppress("DEPRECATION")
                val requested=ctx.packageManager.getPackageInfo(ctx.packageName,PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty()
                listOf("INTERNET","ACCESS_NETWORK_STATE","CAMERA","RECORD_AUDIO","ACCESS_FINE_LOCATION","READ_CONTACTS","POST_NOTIFICATIONS").forEach { name ->
                    val permission="android.permission.$name"
                    Fact(name,when {
                        permission !in requested -> tr("未申请","Not requested")
                        ctx.checkSelfPermission(permission)==PackageManager.PERMISSION_GRANTED -> tr("已授予","Granted")
                        else -> tr("未授予","Denied")
                    })
                }
                Link(tr("打开应用设置 ↗","App settings ↗")) {
                    ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+ctx.packageName)))
                }
            }
            else -> Unit
        }
    }
}
