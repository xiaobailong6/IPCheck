package com.linshipro.ipcheck

import java.net.InetAddress
import java.nio.ByteBuffer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class DiagnosticsTest {
    @Test fun addresses() {
        assertTrue(validIp("203.0.113.1"))
        assertFalse(validIp("256.10.2.1"))
        assertFalse(validIp("example.com"))
        assertTrue(sameIp("2001:db8::1","2001:0db8:0:0:0:0:0:1"))
        assertFalse(sameIp("2001:db8::1","203.0.113.1"))
        assertEquals("••••••/24 · [••••••]",obscure("192.0.2.1/24 · [2001:db8::1]"))
        assertEquals("12:34:56",obscure("12:34:56"))
    }

    @Test fun latencyMedianSkipsFailures() {
        assertNull(median(listOf(-1,-1)))
        assertEquals(31,median(listOf(40,21,-1)))
        assertEquals(30,median(listOf(40,30,10,-1)))
    }

    @Test fun profileNeedsExplicitEvidence() {
        val data=JSONObject("""{"trust_score":92,"isResidential":true,"is_mobile":false,
            "is_datacenter":false,"company_type":"isp","countryCode":"GB","registered_country_code":"GB",
            "is_vpn":false,"is_proxy":false,"is_tor":false,"is_crawler":false,"is_abuser":false}""")
        assertNull(profileLevel(data))
        data.put("is_bogon",false)
        assertEquals("S",profileLevel(data))
        assertEquals("A",profileLevel(data.put("countryCode","US")))
        assertEquals("B",profileLevel(data.put("trust_score",75)))
        assertEquals("C",profileLevel(data.put("trust_score",74)))
        assertNull(profileLevel(data.put("is_proxy",true)))
        assertNull(profileLevel(data.put("is_proxy",false).put("is_public_service",true)))
    }

    @Test fun measurementOptions() {
        val v6=measurementRequest("2001:db8::1",false,"",emptyList())
        assertEquals("ping",v6.getString("type"))
        assertEquals(6,v6.rows("locations").size)
        assertFalse(v6.has("measurementOptions"))
        assertFalse(v6.has("limit"))
        val http=measurementRequest("example.com",true,"custom",listOf("DE" to "Berlin"))
        assertEquals("Berlin",http.rows("locations").single().str("city"))
        assertEquals("HTTPS",http.getJSONObject("measurementOptions").str("protocol"))
        assertEquals(8,measurementRequest("example.com",false,"preset",emptyList()).rows("locations").size)
    }

    @Test fun dnsSources() {
        val fastly=JSONObject("""{"dns_resolver_info":{"ip":"192.0.2.1","cc":"JP","as_name":"Example"}}""")
        val surf=JSONObject("""{"2001:db8::1":{"CountryCode":"DE","ISP":"Test"},"error":{}}""")
        val browser=JSONObject("""{"192.0.2.2":["GB","London","Example"]}""")
        assertEquals("JP",parseResolvers("Fastly",fastly).single().cc)
        assertEquals("2001:db8::1",parseResolvers("Surfshark",surf).single().ip)
        assertEquals("London · Example",parseResolvers("BrowserLeaks",browser).single().description)
        assertTrue(parseResolvers("Fastly",JSONObject()).isEmpty())
    }

    @Test fun stunChecksLengthTransactionPaddingAndFamily() {
        val tx=ByteArray(12) {it.toByte()}
        val magic=0x2112A442
        for(ip in listOf("192.0.2.33","2001:db8::a")) {
            val bytes=InetAddress.getByName(ip).address
            val mask=ByteBuffer.allocate(16).putInt(magic).put(tx).array()
            val packet=ByteBuffer.allocate(36+bytes.size)
                .putShort(0x101).putShort((16+bytes.size).toShort()).put(mask)
                .putShort(0x8022.toShort()).putShort(1).putInt(0)
                .putShort(0x20).putShort((4+bytes.size).toShort())
                .putShort(if(bytes.size==4) 1.toShort() else 2.toShort()).putShort(3456)
                .put(ByteArray(bytes.size) { (bytes[it].toInt() xor mask[it].toInt()).toByte() }).array()
            assertTrue(sameIp(ip,mappedAddress(packet,tx).orEmpty()))
            assertNull(mappedAddress(packet,ByteArray(12)))
            assertNull(mappedAddress(packet.copyOf(packet.size-1),tx))
            assertNull(mappedAddress(packet.copyOf(12),tx))
        }
    }
}
