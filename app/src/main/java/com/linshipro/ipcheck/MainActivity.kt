package com.linshipro.ipcheck

import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.json.JSONObject

private val Ink = Color(0xFFF3F7FF)
private val Muted = Color(0xFF9AA9C4)
private val Cyan = Color(0xFF79D8FF)
private val Glass = Color(0xB91B2942)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(12, 18, 35)
        window.navigationBarColor = android.graphics.Color.rgb(12, 18, 35)
        setContent { MaterialTheme(colorScheme = darkColorScheme(primary = Cyan, background = Color(0xFF0B1220), surface = Glass)) { IPCheckApp() } }
    }
}

private data class Tab(val label: String, val icon: ImageVector)
private val tabs = listOf(Tab("首页", Icons.Filled.Public), Tab("检测", Icons.Filled.NetworkCheck), Tab("工具", Icons.Filled.Build), Tab("状态", Icons.Filled.QueryStats))

@Composable
private fun IPCheckApp() {
    var selected by remember { mutableIntStateOf(0) }
    var ip by remember { mutableStateOf<IpInfo?>(null) }
    var lookup by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    var result by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun run(label: String, action: suspend () -> String) {
        scope.launch {
            busy = true; result = "$label：正在检测…"
            result = runCatching { action() }.fold({ "$label：\n$it" }, { "$label失败：${it.message ?: "请稍后重试"}" })
            busy = false
        }
    }
    LaunchedEffect(Unit) {
        busy = true
        runCatching { OneIpApi.currentIp() }.onSuccess { ip = it }.onFailure { result = "暂时无法获取当前公网 IP：${it.message}" }
        busy = false
    }
    BackHandler(enabled = selected != 0) { selected = 0 }

    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF101B33), Color(0xFF090F1D), Color(0xFF111A2D))))) {
        Column(Modifier.fillMaxSize()) {
            TopBar()
            LazyColumn(contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 6.dp, bottom = 116.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                item { when (selected) {
                    0 -> HomeScreen(ip, lookup, { lookup = it }, busy, { run("IP 查询") { ip = OneIpApi.lookupIp(lookup); ip!!.let { infoText(it) } } }, result)
                    1 -> DiagnosticsScreen(query, { query = it }, busy, { label, job -> run(label, job) }, result)
                    2 -> ToolsScreen(query, { query = it }, busy, { label, job -> run(label, job) }, result)
                    else -> StatusScreen(busy, { label, job -> run(label, job) }, result)
                } }
            }
        }
        FloatingNavigation(selected, { selected = it }, Modifier.align(Alignment.BottomCenter).padding(bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 10.dp))
    }
}

@Composable
private fun TopBar() {
    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp).glass(22.dp).padding(horizontal = 15.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(36.dp).clip(CircleShape).background(Brush.linearGradient(listOf(Cyan, Color(0xFF8D91FF)))), contentAlignment = Alignment.Center) { Text("IP", color = Color(0xFF0B1530), fontWeight = FontWeight.Black, fontSize = 13.sp) }
        Column(Modifier.padding(start = 10.dp)) { Text("IPCheck", color = Ink, fontWeight = FontWeight.Bold, fontSize = 15.sp); Text("网络与 IP 诊断", color = Muted, fontSize = 11.sp) }
        Spacer(Modifier.weight(1f)); Icon(Icons.Filled.Shield, null, tint = Cyan, modifier = Modifier.size(19.dp))
    }
}

@Composable
private fun HomeScreen(ip: IpInfo?, lookup: String, onLookup: (String) -> Unit, busy: Boolean, search: () -> Unit, result: String) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("当前网络", color = Muted, fontSize = 13.sp)
        GlassCard {
            Text("当前公网 IP", color = Muted, fontSize = 13.sp)
            Text(ip?.ip ?: if (busy) "检测中…" else "暂不可用", color = Ink, fontSize = 25.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
            Text(listOfNotNull(ip?.city?.takeIf(String::isNotBlank), ip?.region?.takeIf(String::isNotBlank), ip?.country?.takeIf(String::isNotBlank)).joinToString(" · ").ifBlank { "点击刷新获取网络概况" }, color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 7.dp))
            ip?.isp?.takeIf(String::isNotBlank)?.let { Text(it, color = Ink, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp)) }
            Row(horizontalArrangement = Arrangement.spacedBy(9.dp), modifier = Modifier.padding(top = 16.dp)) { ip?.flags?.forEach { Tag(it) }; if (ip?.flags.isNullOrEmpty()) Tag("IP 归属地") }
        }
        GlassCard {
            SectionTitle("查询 IP", "输入 IPv4 或 IPv6 地址")
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(lookup, onLookup, Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text("例如 1.1.1.1") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii), colors = inputColors())
            Button(onClick = search, enabled = !busy && lookup.isNotBlank(), modifier = Modifier.fillMaxWidth().padding(top = 10.dp), shape = RoundedCornerShape(14.dp)) { Text("查询 IP 详情") }
        }
        if (result.isNotBlank()) ResultCard(result)
    }
}

@Composable
private fun DiagnosticsScreen(query: String, onQuery: (String) -> Unit, busy: Boolean, run: (String, suspend () -> String) -> Unit, result: String) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        PageHeading("网络检测", "测试网站连通、延迟与连接质量")
        GlassCard { SectionTitle("目标地址", "域名或 HTTPS URL"); OutlinedTextField(query, onQuery, Modifier.fillMaxWidth().padding(top = 10.dp), singleLine = true, placeholder = { Text("https://example.com") }, colors = inputColors()) }
        ActionCard("网站连通与延迟", "发起 HTTPS 请求并测量响应时间", Icons.Filled.Speed) { run("连通检测") { val host = query.trim().let { if (it.startsWith("http://") || it.startsWith("https://")) it else "https://$it" }; "响应时间约 ${OneIpApi.probeSite(host)} ms" } }
        ActionCard("速度测试", "测量当前网络的下载与上传速度", Icons.Filled.Download) { run("速度测试") { val r = OneIpApi.speedTest(); "延迟 ${r.latencyMs} ms\n下载 ${"%.1f".format(r.downloadMbps)} Mbps\n上传 ${"%.1f".format(r.uploadMbps)} Mbps" } }
        ActionCard("全球 Ping", "通过 One IP 测点查询远程主机", Icons.Filled.Public) { run("全球 Ping") { OneIpApi.runGlobalPing(query) } }
        Text("Android 不提供浏览器 WebRTC 候选地址与浏览器指纹；这些浏览器专属检测会在后续原生页面中说明适用范围。", color = Muted, fontSize = 12.sp)
        if (result.isNotBlank()) ResultCard(result)
    }
}

@Composable
private fun ToolsScreen(query: String, onQuery: (String) -> Unit, busy: Boolean, run: (String, suspend () -> String) -> Unit, result: String) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        PageHeading("网络工具", "查询注册信息与出口地址")
        GlassCard { SectionTitle("IP / 域名 / ASN", "WHOIS 注册信息查询"); OutlinedTextField(query, onQuery, Modifier.fillMaxWidth().padding(top = 10.dp), singleLine = true, placeholder = { Text("IP、域名或 AS 编号") }, colors = inputColors()); Button(onClick = { run("WHOIS") { OneIpApi.lookupWhois(query).toPrettyString() } }, enabled = !busy && query.isNotBlank(), modifier = Modifier.fillMaxWidth().padding(top = 10.dp), shape = RoundedCornerShape(14.dp)) { Text("查询 WHOIS") } }
        ActionCard("查询我的出口 IP", "查看当前网络的 IP 归属与风险标记", Icons.Filled.TravelExplore) { run("当前 IP") { infoText(OneIpApi.currentIp()) } }
        ActionCard("DNS 与 WebRTC", "浏览器泄漏检测在 Android 原生环境不适用；可在设备的系统网络设置中查看 DNS。", Icons.Filled.Dns) { run("说明") { "Android 系统应用无法读取浏览器 WebRTC 暴露的局域网候选地址；网页 DNS 泄漏检测也不能等价映射到系统解析器。" } }
        if (result.isNotBlank()) ResultCard(result)
    }
}

@Composable
private fun StatusScreen(busy: Boolean, run: (String, suspend () -> String) -> Unit, result: String) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        PageHeading("服务状态", "查看 AI 与云服务的公开运行状态")
        listOf("9" to "OpenAI", "4" to "Claude", "0" to "Cloudflare", "1" to "Supabase", "7" to "GitHub").forEach { (id, name) -> ActionCard(name, "查看官方状态页与近期事件", Icons.Filled.MonitorHeart) { run(name) { val s = OneIpApi.serviceStatus(id, name); "${s.indicator} · ${s.description}\n${s.incidents.joinToString("\n").ifBlank { "暂无近期事件" }}" } } }
        if (result.isNotBlank()) ResultCard(result)
    }
}

@Composable
private fun PageHeading(title: String, subtitle: String) { Column(Modifier.padding(top = 4.dp, bottom = 2.dp)) { Text(title, color = Ink, fontSize = 23.sp, fontWeight = FontWeight.Bold); Text(subtitle, color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 5.dp)) } }
@Composable
private fun SectionTitle(title: String, subtitle: String) { Column { Text(title, color = Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold); Text(subtitle, color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 3.dp)) } }

@Composable
private fun GlassCard(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().glass(22.dp).padding(16.dp), content = content)
}

@Composable
private fun ActionCard(title: String, description: String, icon: ImageVector, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().glass(18.dp).clickable(onClick = onClick).padding(15.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(42.dp).clip(RoundedCornerShape(14.dp)).background(Color(0x2679D8FF)), contentAlignment = Alignment.Center) { Icon(icon, null, tint = Cyan, modifier = Modifier.size(21.dp)) }
        Column(Modifier.weight(1f).padding(start = 12.dp, end = 8.dp)) { Text(title, color = Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold); Text(description, color = Muted, fontSize = 11.sp, lineHeight = 15.sp, modifier = Modifier.padding(top = 3.dp)) }
        Icon(Icons.Filled.ChevronRight, null, tint = Muted)
    }
}

@Composable
private fun ResultCard(text: String) { GlassCard { Text("检测结果", color = Cyan, fontSize = 13.sp, fontWeight = FontWeight.SemiBold); Text(text, color = Ink, fontSize = 13.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 8.dp)) } }
@Composable
private fun Tag(text: String) { Text(text, color = Cyan, fontSize = 11.sp, modifier = Modifier.clip(CircleShape).background(Color(0x2679D8FF)).padding(horizontal = 10.dp, vertical = 5.dp)) }

@Composable
private fun FloatingNavigation(selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(horizontal = 20.dp).shadow(18.dp, RoundedCornerShape(30.dp)).clip(RoundedCornerShape(30.dp)).background(Brush.verticalGradient(listOf(Color(0xF02B3C58), Color(0xE516223A)))).border(1.dp, Color.White.copy(alpha = .16f), RoundedCornerShape(30.dp)).padding(6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        tabs.forEachIndexed { index, tab -> val active = selected == index
            Column(Modifier.weight(1f).clip(RoundedCornerShape(23.dp)).clickable { onSelect(index) }.background(if (active) Color(0x2679D8FF) else Color.Transparent).padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(tab.icon, tab.label, tint = if (active) Cyan else Color(0xFFBBC8DC), modifier = Modifier.size(20.dp)); Text(tab.label, color = if (active) Ink else Color(0xFFBBC8DC), fontSize = 10.sp, modifier = Modifier.padding(top = 3.dp))
            }
        }
    }
}

private fun Modifier.glass(radius: Int) = clip(RoundedCornerShape(radius.dp)).background(Glass).border(1.dp, Color.White.copy(alpha = .11f), RoundedCornerShape(radius.dp))
@Composable private fun inputColors() = OutlinedTextFieldDefaults.colors(focusedTextColor = Ink, unfocusedTextColor = Ink, focusedBorderColor = Cyan, unfocusedBorderColor = Color.White.copy(alpha = .2f), cursorColor = Cyan, focusedPlaceholderColor = Muted, unfocusedPlaceholderColor = Muted)
private fun infoText(info: IpInfo) = buildString { append("IP：${info.ip}"); if (info.country.isNotBlank()) append("\n位置：${listOf(info.city, info.region, info.country).filter(String::isNotBlank).joinToString(" · ")}"); if (info.isp.isNotBlank()) append("\n运营商：${info.isp}"); if (info.asn.isNotBlank()) append("\nASN：${info.asn}"); if (info.organization.isNotBlank()) append("\n组织：${info.organization}"); if (info.network.isNotBlank()) append("\n网段：${info.network}"); if (info.flags.isNotEmpty()) append("\n标记：${info.flags.joinToString("、")}") }
private fun JSONObject.toPrettyString(): String = keys().asSequence().map { key -> "$key: ${opt(key)}" }.joinToString("\n").ifBlank { "没有可显示的注册信息" }
