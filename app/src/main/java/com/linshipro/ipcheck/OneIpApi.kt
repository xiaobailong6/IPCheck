package com.linshipro.ipcheck

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID
import kotlin.math.roundToInt

private const val API_ROOT = "https://ip.huzhihui.com/api"

 data class IpInfo(
    val ip: String,
    val country: String = "",
    val region: String = "",
    val city: String = "",
    val isp: String = "",
    val asn: String = "",
    val organization: String = "",
    val score: String = "",
    val network: String = "",
    val flags: List<String> = emptyList()
)

data class NativeServiceStatus(val name: String, val indicator: String, val description: String, val fetchedAt: String, val incidents: List<String>)
data class PingNodeInfo(val id: String, val city: String, val country: String, val probes: Int)
data class SpeedTestInfo(val latencyMs: Int, val downloadMbps: Double, val uploadMbps: Double)

object OneIpApi {
    suspend fun currentIp(): IpInfo = withContext(Dispatchers.IO) {
        get("/me").toIpInfo()
    }

    suspend fun lookupIp(rawAddress: String): IpInfo = withContext(Dispatchers.IO) {
        get("/ip/profile/${encode(rawAddress.trim())}").toIpInfo()
    }

    suspend fun lookupGeo(rawAddress: String): IpInfo = withContext(Dispatchers.IO) {
        get("/geoip/${encode(rawAddress.trim())}").toIpInfo()
    }

    suspend fun lookupWhois(query: String): JSONObject = withContext(Dispatchers.IO) {
        get("/whois/lookup/${encode(query.trim())}")
    }

    suspend fun serviceStatus(id: String, name: String): NativeServiceStatus = withContext(Dispatchers.IO) {
        val data = get("/status/$id")
        val status = data.optJSONObject("status") ?: JSONObject()
        val incidents = mutableListOf<String>()
        data.optJSONArray("incidents").asObjects().forEach { incidents += it.optString("name") + " · " + it.optString("status") }
        NativeServiceStatus(name, status.optString("indicator", "unknown"), status.optString("description", ""), data.optString("fetchedAt"), incidents)
    }

    suspend fun pingNodes(): List<PingNodeInfo> = withContext(Dispatchers.IO) {
        getArray("/ping/nodes").asObjects().map {
            PingNodeInfo(it.optString("id"), it.optString("city", it.optString("name")), it.optString("cc"), it.optInt("probes"))
        }
    }

    suspend fun runGlobalPing(host: String): String = withContext(Dispatchers.IO) {
        val body = JSONObject().put("host", host.trim()).put("protocol", "icmp").toString()
        val error = runCatching { post("/ping/start", body) }.exceptionOrNull()
        if (error != null) throw IllegalStateException("原站全球 Ping 需要 Turnstile 人机验证，当前原生页面尚未接入验证组件。测点查询可用，测量请求未能启动。", error)
        error?.message ?: ""
    }

    suspend fun tlsFingerprint(): JSONObject = withContext(Dispatchers.IO) {
        get("/browser/tls-fingerprint")
    }

    suspend fun probeSite(url: String): Int = withContext(Dispatchers.IO) {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 5_000
        connection.readTimeout = 5_000
        connection.requestMethod = "HEAD"
        connection.instanceFollowRedirects = true
        val start = System.nanoTime()
        try {
            connection.responseCode
            ((System.nanoTime() - start) / 1_000_000).toInt()
        } finally {
            connection.disconnect()
        }
    }

    suspend fun speedTest(): SpeedTestInfo = withContext(Dispatchers.IO) {
        val root = "https://speed.cloudflare.com"
        val latencySamples = (1..3).map {
            val url = URL("$root/__down?bytes=0&r=${UUID.randomUUID()}")
            val connection = url.openConnection() as HttpURLConnection
            connection.connectTimeout = 8_000
            connection.readTimeout = 8_000
            val start = System.nanoTime()
            try { connection.inputStream.use { it.readBytes() }; (System.nanoTime() - start) / 1_000_000.0 } finally { connection.disconnect() }
        }.sorted()
        val downloadBytes = 8_000_000
        val downloadConnection = URL("$root/__down?bytes=$downloadBytes&r=${UUID.randomUUID()}").openConnection() as HttpURLConnection
        downloadConnection.connectTimeout = 8_000
        downloadConnection.readTimeout = 20_000
        val downloadStart = System.nanoTime()
        val received = try { downloadConnection.inputStream.use { it.readBytes().size } } finally { downloadConnection.disconnect() }
        val downloadSeconds = (System.nanoTime() - downloadStart) / 1_000_000_000.0
        val uploadPayload = ByteArray(2_000_000)
        java.security.SecureRandom().nextBytes(uploadPayload)
        val uploadConnection = URL("$root/__up?r=${UUID.randomUUID()}").openConnection() as HttpURLConnection
        uploadConnection.connectTimeout = 8_000
        uploadConnection.readTimeout = 20_000
        uploadConnection.requestMethod = "POST"
        uploadConnection.doOutput = true
        uploadConnection.setFixedLengthStreamingMode(uploadPayload.size)
        val uploadStart = System.nanoTime()
        try {
            uploadConnection.outputStream.use { it.write(uploadPayload) }
            uploadConnection.inputStream.use { it.readBytes() }
        } finally { uploadConnection.disconnect() }
        val uploadSeconds = (System.nanoTime() - uploadStart) / 1_000_000_000.0
        SpeedTestInfo(latencySamples[1].roundToInt(), received * 8.0 / downloadSeconds / 1_000_000, uploadPayload.size * 8.0 / uploadSeconds / 1_000_000)
    }

    private fun get(path: String): JSONObject = requestJson(URL(API_ROOT + path), null)
    private fun post(path: String, body: String): JSONObject = requestJson(URL(API_ROOT + path), body)

    private fun getArray(path: String): JSONArray {
        val connection = URL(API_ROOT + path).openConnection() as HttpURLConnection
        connection.connectTimeout = 12_000
        connection.readTimeout = 12_000
        return try {
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val text = stream.bufferedReader().use { it.readText() }
            if (status !in 200..299) throw IllegalStateException(JSONObject(text).optString("error", "HTTP $status"))
            JSONArray(text)
        } finally { connection.disconnect() }
    }

    private fun requestJson(url: URL, body: String?): JSONObject {
        val connection = url.openConnection() as HttpURLConnection
        connection.connectTimeout = 12_000
        connection.readTimeout = 12_000
        connection.setRequestProperty("Accept", "application/json")
        connection.setRequestProperty("Cache-Control", "no-cache")
        if (body != null) {
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            connection.outputStream.bufferedWriter().use { it.write(body) }
        }
        return try {
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            val response = runCatching { JSONObject(text) }.getOrElse { JSONObject() }
            if (status !in 200..299) throw IllegalStateException(response.optString("error", "HTTP $status"))
            response
        } finally { connection.disconnect() }
    }

    private fun JSONObject.toIpInfo(): IpInfo {
        val flags = mutableListOf<String>()
        if (optBoolean("is_vpn")) flags += "VPN"
        if (optBoolean("is_proxy")) flags += "代理"
        if (optBoolean("is_tor")) flags += "Tor"
        if (optBoolean("is_datacenter")) flags += "数据中心"
        if (optBoolean("is_abuser")) flags += "滥用风险"
        val risk = optJSONObject("risk")
        if (risk?.optBoolean("vpn") == true) flags += "VPN"
        if (risk?.optBoolean("proxy") == true) flags += "代理"
        val asnValue = opt("asn")?.takeUnless { it == JSONObject.NULL }?.toString().orEmpty()
        return IpInfo(
            ip = optString("ip"),
            country = optString("country", optString("country_name")),
            region = optString("region"),
            city = optString("city"),
            isp = optString("isp", optString("org")),
            asn = asnValue,
            organization = optString("asOrganization", optString("organization", optString("company_name"))),
            score = opt("trust_score")?.takeUnless { it == JSONObject.NULL }?.toString().orEmpty(),
            network = optString("cidr", optString("range")),
            flags = flags.distinct()
        )
    }

    private fun encode(value: String): String = URLEncoder.encode(value, Charsets.UTF_8.name())
    private fun JSONArray?.asObjects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
}


