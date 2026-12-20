package com.linshipro.ipcheck

import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import org.json.JSONObject

val FieldHelp=staticCompositionLocalOf<Map<String,JSONObject>> { emptyMap() }

@Composable fun fieldExplanation(label:String):String? {
    val name=when(label) {
        "rDNS" -> "PTR"
        "注册地","Registered" -> "origin"
        "ASN 类型","ASN type" -> "kind"
        "ASN 下 IPv4 地址数","IPv4 addresses in ASN" -> "count"
        "代理","Proxy" -> "proxy"
        "IP 信誉分","IP score" -> "score"
        else -> label
    }
    return FieldHelp.current[name]?.localized("note",English.current)
}

@Composable fun Faq(group:String) {
    val entries=catalog("faq").filter {it.str("group")==group}
    var active by rememberSaveable(group) {mutableIntStateOf(-1)}
    val en=English.current
    Panel(tr("常见问题  FAQ","Frequently asked questions")) {
        entries.forEachIndexed {i,row ->
            if(i>0) HorizontalDivider(color=colors.outlineVariant)
            Disclosure(row.localized("name",en),active==i,{active=if(active==i) -1 else i}) {
                Note(row.localized("note",en))
            }
        }
    }
}
