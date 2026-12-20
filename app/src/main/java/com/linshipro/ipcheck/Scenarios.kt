package com.linshipro.ipcheck

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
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

@Composable fun ScenarioTests() {
    val catalog=catalog("scenarios")
    var group by rememberSaveable { mutableStateOf("ai") }
    Choices(scenarioNames.keys.toList(),group,{id->
        val names=scenarioNames.getValue(id)
        tr(names.first,names.second)
    }) {group=it}
    key(group) {
        val sites=catalog.filter {it.str("group")==group}
        val results=remember {mutableStateMapOf<String,Pair<Int,Int>>()}
        RunControl {
            results.clear()
            coroutineScope {
                sites.forEach { site -> launch {
                    val url=site.str("url")
                    val sample=optional {OneIpApi.probe(url)}
                    ensureActive()
                    results[url]=sample ?: (0 to 0)
                } }
            }
        }
        if(results.isNotEmpty()) {
            LinearProgressIndicator(progress={results.size.toFloat()/sites.size},modifier=Modifier.fillMaxWidth())
            Note(tr("收到 HTTP 响应仅说明站点可达，无法确认登录、播放或地区授权。","HTTP response time does not verify login, playback or regional access."))
        }
        sites.forEach { site ->
            val result=results[site.str("url")]
            val value=when {
                result==null -> "—"
                result.first==0 -> tr("无响应","No response")
                else -> "HTTP "+result.first+" · "+result.second+" ms"
            }
            Fact(site.localized("name",English.current),value,when {
                result==null -> muted
                result.first==0 -> colors.error
                result.first<400 -> good
                else -> muted
            })
        }
    }
}
