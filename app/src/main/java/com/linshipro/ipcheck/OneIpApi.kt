package com.linshipro.ipcheck

import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.net.InetAddress
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

fun JSONObject.str(vararg keys:String):String = keys.firstNotNullOfOrNull {
    if(isNull(it)) null else optString(it).trim().takeIf(String::isNotEmpty)
}.orEmpty()
fun JSONObject.joinFields(vararg keys:String) = keys.map { str(it) }.filter(String::isNotBlank).distinct().joinToString(" · ")
fun JSONArray.rows() = (0 until length()).mapNotNull { optJSONObject(it) }
fun JSONObject.rows(key:String) = optJSONArray(key)?.rows().orEmpty()
fun JSONObject.items(key:String):String = optJSONArray(key)?.let { a ->
    (0 until a.length()).joinToString(" · ") { a.optString(it) }
}.orEmpty()

private val v4=Regex("""(?:\d{1,3}\.){3}\d{1,3}""")
private val v6=Regex("""[0-9a-fA-F:.]+""")
fun validIp(s:String):Boolean {
    if(v4.matches(s)) return s.split('.').all { it.toInt() in 0..255 }
    return s.count { it==':' }>=2 && v6.matches(s) && runCatching { InetAddress.getByName(s) }.isSuccess
}
fun sameIp(a:String,b:String) = validIp(a) && validIp(b) && InetAddress.getByName(a)==InetAddress.getByName(b)
private val possibleIp = Regex("""(?:[0-9A-Fa-f]{0,4}:){2,7}(?:\d{1,3}\.){3}\d{1,3}|(?:\d{1,3}\.){3}\d{1,3}|(?:[0-9a-fA-F]{0,4}:){2,7}[0-9a-fA-F]{0,4}""")
fun obscure(text:String):String {
    val decoded=text.replace("%3A",":",ignoreCase=true)
    return possibleIp.replace(decoded) { if(validIp(it.value)) "••••••" else it.value }
}
fun median(ms:List<Int>):Int? {
    val ok=ms.filter { it>=0 }.sorted()
    if(ok.isEmpty()) return null
    return ((ok[(ok.size-1)/2]+ok[ok.size/2])/2.0).roundToInt()
}
suspend fun <T> optional(block:suspend ()->T):T? = try { block() } catch(e:Exception) {
    currentCoroutineContext().ensureActive()
    null
}
private val slots=Semaphore(6)
private const val API="https://ip.huzhihui.com/api"
private const val NETEASE="https://necaptcha.nosdn.127.net/ab7f4275c1744aa28e0a8f3a1c58c532.png"
private const val BYTE="https://perfops.byte-test.com/500b-bench.jpg"
private fun encode(s:String)=URLEncoder.encode(s,"UTF-8")

object OneIpApi {
    suspend fun <T> request(url:String, timeout:Int=6000, action:(HttpURLConnection)->T):T =
        slots.withPermit {
            withContext(Dispatchers.IO) {
                require(url.startsWith("https://"))
                val c=URL(url).openConnection() as HttpURLConnection
                try {
                    c.connectTimeout=timeout
                    c.readTimeout=timeout
                    c.instanceFollowRedirects=false
                    c.useCaches=false
                    c.setRequestProperty("User-Agent","IPCheck/1.2 Android")
                    c.setRequestProperty("Cache-Control","no-cache")
                    action(c)
                } finally { c.disconnect() }
            }
        }

    suspend fun text(url:String, post:JSONObject?=null, limit:Int=2_000_000):String =
        request(url,if(url.startsWith(API)) 13000 else 6500) { c ->
            if(post!=null) {
                c.requestMethod="POST"
                c.doOutput=true
                c.setRequestProperty("Content-Type","application/json")
                c.outputStream.use { it.write(post.toString().toByteArray()) }
            }
            val code=c.responseCode
            if(code !in 200..299) {
                val raw=c.errorStream?.bufferedReader()?.use {
                    val buffer=CharArray(2048)
                    String(buffer,0,it.read(buffer).coerceAtLeast(0))
                }
                val msg=runCatching {
                    val body=JSONObject(raw.orEmpty())
                    body.optJSONObject("error")?.str("message") ?: body.opt("error") as? String
                }.getOrNull()
                throw IOException("HTTP $code "+msg.orEmpty().take(100))
            }
            c.inputStream.use { stream ->
                val bytes=ByteArrayOutputStream()
                val buf=ByteArray(8192)
                while(true) {
                    val read=stream.read(buf)
                    if(read<0) break
                    if(bytes.size()+read>limit) throw IOException("Response too large")
                    bytes.write(buf,0,read)
                }
                bytes.toString("UTF-8")
            }
        }

    suspend fun api(path:String):JSONObject {
        val raw=text(API+path)
        return try { JSONObject(raw) } catch(_:Exception) { throw IOException("Invalid API response") }
    }
    suspend fun profile(ip:String)=api("/ip/profile/"+encode(ip)).also { check(sameIp(it.str("ip"),ip)) }
    suspend fun geo(ip:String)=api("/geoip/"+encode(ip)).also {check(sameIp(it.str("ip"),ip))}
    suspend fun network(ip:String)=api("/ip/network/"+encode(ip))
    suspend fun sources(ip:String)=api("/ip/lookup/"+encode(ip))
    suspend fun whois(query:String)=api("/whois/lookup/"+encode(query))
    suspend fun status(id:String)=api("/status/"+encode(id)).also { check(it.has("status")) }
    suspend fun nodes()=JSONArray(text("$API/ping/nodes",limit=8_000_000)).rows()
    suspend fun trace(domain:String):Map<String,String> = text("https://$domain/cdn-cgi/trace",limit=32000)
        .lineSequence().filter { '=' in it }.associate { it.substringBefore('=') to it.substringAfter('=').trim() }
        .also { require(validIp(it["ip"].orEmpty())) }

    private suspend fun header(url:String)=request(url,3500) { c ->
        c.requestMethod="HEAD"
        check(c.responseCode in 200..299)
        listOf("cdn-user-ip","x-request-ip","x-response-cinfo").mapNotNull { c.getHeaderField(it)?.trim() }.first(::validIp)
    }
    suspend fun domestic():String = optional { header(NETEASE).also { check(':' !in it) } }
        ?: header(BYTE).also { check(':' !in it) }
    suspend fun echo(ipv6:Boolean=false):String {
        for(host in if(ipv6) listOf("api") else listOf("api4","api")) {
            val ip=optional { JSONObject(text("https://$host.ipbot.net/api/me")).str("ip") }.orEmpty()
            if(validIp(ip) && (':' in ip)==ipv6) return ip
        }
        throw IOException(if(ipv6) "IPv6 —" else "IPv4 —")
    }
    fun siteUrl(row:JSONObject):String = row.str("domain").takeIf {it.isNotBlank()}?.let { "https://$it/" }
        ?: row.str("url").ifBlank { NETEASE }
    suspend fun egress(row:JSONObject):String {
        val url=row.str("url")
        val ip=when(row.str("method")) {
            "cftrace" -> trace(row.str("domain"))["ip"].orEmpty()
            "ip-json" -> JSONObject(text(url)).str("ip")
            "ip-text" -> Regex("""(?i)IP(?:地址)?[^\d]{0,30}((?:\d{1,3}\.){3}\d{1,3})""")
                .find(text(url).replace(Regex("<[^>]*>")," "))?.groupValues?.get(1).orEmpty()
            "unsupported" -> ""
            else -> header(url.ifBlank { NETEASE })
        }
        require(validIp(ip))
        return ip
    }

    suspend fun probe(url:String,timeout:Int=4000):Pair<Int,Int> = request(url,timeout) { c ->
        val start=System.nanoTime()
        val code=c.responseCode
        check(code in 100..599)
        code to ((System.nanoTime()-start)/1_000_000).toInt()
    }
    suspend fun sample(url:String, update:(List<Int>)->Unit) {
        val samples=mutableListOf<Int>()
        repeat(8) {
            val ms=optional { probe(url).second } ?: -1
            currentCoroutineContext().ensureActive()
            samples.add(ms)
            update(samples.toList())
            if(samples.takeLast(2)==listOf(-1,-1)) return
            delay(200)
        }
    }
}
