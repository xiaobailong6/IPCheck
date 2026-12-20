package com.linshipro.ipcheck

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Color as AndroidColor
import android.os.Bundle
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.QueryStats
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView

private const val SITE_URL = "https://ip.huzhihui.com/"

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = AndroidColor.rgb(12, 18, 35)
        window.navigationBarColor = AndroidColor.rgb(12, 18, 35)
        window.decorView.systemUiVisibility = 0
        setContent {
            MaterialTheme {
                IPCheckApp()
            }
        }
    }
}

private data class AppTab(val title: String, val icon: ImageVector, val route: String)

private val appTabs = listOf(
    AppTab("总览", Icons.Filled.Explore, "/"),
    AppTab("网络", Icons.Filled.NetworkCheck, "/ping"),
    AppTab("浏览器", Icons.Filled.Language, "/browser/environment"),
    AppTab("服务", Icons.Filled.QueryStats, "/status")
)

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun IPCheckApp() {
    val context = LocalContext.current
    var selectedTab by remember { mutableIntStateOf(0) }
    var pageReady by remember { mutableStateOf(false) }
    val webView = remember {
        WebView(context).apply {
            setBackgroundColor(AndroidColor.TRANSPARENT)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.databaseEnabled = false
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.javaScriptCanOpenWindowsAutomatically = false
            settings.setSupportMultipleWindows(false)
            webViewClient = object : WebViewClient() {
                private val blockedAdHosts = setOf(
                    "pagead2.googlesyndication.com",
                    "googleads.g.doubleclick.net",
                    "adservice.google.com",
                    "securepubads.g.doubleclick.net"
                )

                override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                    val host = request?.url?.host?.lowercase().orEmpty()
                    if (host in blockedAdHosts || host.endsWith(".doubleclick.net") || host.endsWith(".googlesyndication.com")) {
                        return WebResourceResponse("text/plain", "utf-8", null)
                    }
                    return super.shouldInterceptRequest(view, request)
                }

                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val uri = request?.url ?: return false
                    return uri.scheme != "https" || !(uri.host == "ip.huzhihui.com" || uri.host?.endsWith(".huzhihui.com") == true)
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    view?.evaluateJavascript(
                        """(function(){var s=document.createElement('style');s.textContent='[class*="adsbygoogle"], [id*="ad-container"], iframe[src*="doubleclick"], iframe[src*="googlesyndication"]{display:none!important}';document.head.appendChild(s)})()""",
                        null
                    )
                    pageReady = true
                }
            }
            loadUrl(SITE_URL)
        }
    }

    BackHandler { if (webView.canGoBack()) webView.goBack() else (context as? Activity)?.finish() }

    DisposableEffect(webView) {
        onDispose { webView.stopLoading(); webView.destroy() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF101A32), Color(0xFF0A1020), Color(0xFF11182B))))
    ) {
        AndroidView(
            factory = { webView },
            modifier = Modifier.fillMaxSize().padding(top = 76.dp, bottom = 104.dp)
        )

        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 10.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(Color(0xB91A2740))
                .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(24.dp))
                .padding(horizontal = 16.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier.size(34.dp).clip(CircleShape)
                    .background(Brush.linearGradient(listOf(Color(0xFF72D9FF), Color(0xFF8789FF)))),
                contentAlignment = Alignment.Center
            ) {
                Text("IP", color = Color(0xFF0B1530), fontSize = 13.sp, fontWeight = FontWeight.Black)
            }
            Column(modifier = Modifier.padding(start = 10.dp)) {
                Text("IPCheck", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text("网络与 IP 诊断", color = Color(0xFFA7B6D2), fontSize = 11.sp)
            }
            Spacer(Modifier.weight(1f))
            Box(Modifier.size(7.dp).clip(CircleShape).background(if (pageReady) Color(0xFF66E3B2) else Color(0xFFFFC76B)))
            Text(if (pageReady) "已连接" else "连接中", Modifier.padding(start = 6.dp), color = Color(0xFFC4D0E6), fontSize = 11.sp)
        }

        FloatingNavigation(
            selected = selectedTab,
            onSelect = { index ->
                selectedTab = index
                pageReady = false
                webView.loadUrl(SITE_URL.trimEnd('/') + appTabs[index].route)
            },
            modifier = Modifier.align(Alignment.BottomCenter)
                .padding(bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 12.dp)
        )
    }
}

@Composable
private fun FloatingNavigation(selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .shadow(18.dp, RoundedCornerShape(30.dp))
            .clip(RoundedCornerShape(30.dp))
            .background(Brush.verticalGradient(listOf(Color(0xE52B3C58), Color(0xE516223A))))
            .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(30.dp))
            .padding(horizontal = 7.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        appTabs.forEachIndexed { index, tab ->
            val active = selected == index
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(23.dp))
                    .clickable { onSelect(index) }
                    .background(if (active) Color(0xFF6FD9FF).copy(alpha = 0.16f) else Color.Transparent)
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(tab.icon, contentDescription = tab.title, tint = if (active) Color(0xFF9DE7FF) else Color(0xFFBBC8DC), modifier = Modifier.size(20.dp))
                Text(tab.title, color = if (active) Color.White else Color(0xFFBBC8DC), fontSize = 10.sp, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal, modifier = Modifier.padding(top = 3.dp))
            }
        }
    }
}









