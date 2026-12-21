package com.linshipro.ipcheck

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.lifecycle.ViewModelProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import org.json.JSONArray

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.core.view.WindowCompat

enum class Page(val tab: Int, val zh: String, val en: String, val icon: ImageVector) {
    HOME(0,"网络概览","Network overview",Icons.Outlined.Search),
    IP(1,"IP 查询","IP lookup",Icons.Outlined.TravelExplore),
    DNS(1,"DNS 泄漏","DNS leak",Icons.Outlined.Dns),
    RTC(1,"WebRTC 泄漏","WebRTC leak",Icons.Outlined.Videocam),
    SITES(1,"网站连通性","Connectivity",Icons.Outlined.Language),
    SPEED(1,"网站测速","Speed test",Icons.Outlined.Speed),
    WHOIS(1,"WHOIS","WHOIS",Icons.Outlined.ManageSearch),
    PING(1,"全球 Ping","Global ping",Icons.Outlined.Radar),
    ENV(2,"运行环境","Environment",Icons.Outlined.Devices),
    PRINT(2,"环境指纹","Fingerprint",Icons.Outlined.Fingerprint),
    CHECKS(2,"环境一致性","Consistency",Icons.Outlined.FactCheck),
    PRIVACY(2,"权限与隐私","Permissions",Icons.Outlined.Shield),
    GPT(3,"ChatGPT · Codex 网络检测","ChatGPT · Codex",Icons.Outlined.AutoAwesome),
    CLAUDE(3,"Claude AI 网络检测","Claude AI",Icons.Outlined.Flare),
    STATUS(4,"服务状态","Service status",Icons.Outlined.MonitorHeart),
    TERMS(0,"使用条款","Terms",Icons.Outlined.Info),
    POLICY(0,"隐私说明","Privacy",Icons.Outlined.PrivacyTip)
}

val English = compositionLocalOf { false }
val Hidden = compositionLocalOf { false }
typealias Navigate = (Page, String) -> Unit
val Go = staticCompositionLocalOf<Navigate> { { _, _ -> } }
@Composable fun tr(zh: String, en: String) = if (English.current) en else zh
@Composable fun Page.title() = tr(zh,en)
val colors @Composable get() = MaterialTheme.colorScheme
val muted @Composable get() = colors.onSurfaceVariant
val good @Composable get() = if (colors.background.luminance() < .5f) Color(0xff6ee7b7) else Color(0xff16832d)
@Composable fun masked(value: String) = if (Hidden.current) obscure(value) else value

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val prefs = getSharedPreferences("ui", MODE_PRIVATE)
        val memory = ViewModelProvider(this)[SessionMemory::class.java]
        setContent {
            val systemDark = isSystemInDarkTheme()
            var dark by remember { mutableStateOf(prefs.getBoolean("dark", systemDark)) }
            var en by remember { mutableStateOf(prefs.getBoolean("en", false)) }
            var hide by remember { mutableStateOf(prefs.getBoolean("hide", false)) }
            val view = LocalView.current
            SideEffect {
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
            val palette = if (dark) darkColorScheme(
                primary=Color(0xff79b8ff), background=Color(0xff0d1117), surface=Color(0xff161b22),
                onSurface=Color(0xffe6edf3), onSurfaceVariant=Color(0xffc9d1d9),
                outlineVariant=Color(0xff30363d), surfaceVariant=Color(0xff21262d)
            ) else lightColorScheme(
                primary=Color(0xff1976d2), background=Color(0xfffafafa), surface=Color.White,
                onSurface=Color(0xff1a1a1a), onSurfaceVariant=Color(0xff57606a),
                outlineVariant=Color(0xffe1e4e8), surfaceVariant=Color(0xfff5f7fa)
            )
            MaterialTheme(colorScheme=palette) {
                CompositionLocalProvider(English provides en, Hidden provides hide, LocalContentColor provides palette.onSurface) {
                    WaitingMotionHost {
                    Shell(memory, dark, { dark=!dark; prefs.edit().putBoolean("dark",dark).apply() },
                        { en=!en; prefs.edit().putBoolean("en",en).apply() },
                        { hide=!hide; prefs.edit().putBoolean("hide",hide).apply() })
                    }
                }
            }
        }
    }
}

@Composable private fun Shell(memory: SessionMemory, dark: Boolean, theme: ()->Unit, language: ()->Unit, privacy: ()->Unit) {
    var stack by rememberSaveable { mutableStateOf(listOf("HOME/")) }
    val savedPages = rememberSaveableStateHolder()
    var visited by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var navHeight by remember { mutableIntStateOf(0) }
    val bottomSpace=with(LocalDensity.current) {if(navHeight>0) navHeight.toDp()+12.dp else 112.dp}
    val route = stack.last()
    LaunchedEffect(route) {
        val retained = retainedPageRoutes(visited, route)
        visited.filterNot { it in retained }.forEach { savedPages.removeState(it) }
        visited = retained
    }
    val page = Page.valueOf(route.substringBefore('/'))
    val go: Navigate = remember { { p, input ->
        val target = p.name + "/" + input
        if (p == Page.HOME) stack = listOf("HOME/")
        else if (stack.last() != target) stack = listOf("HOME/") + (stack.drop(1) + target).takeLast(12)
    } }
    BackHandler(stack.size > 1) { stack = stack.dropLast(1) }
    val uri = LocalUriHandler.current
    val info=catalog("field-help")
    val help=remember(info) {info.associateBy {it.str("name")}}
    CompositionLocalProvider(Go provides go,FieldHelp provides help) {
        Box(Modifier.fillMaxSize().glassBackdrop().safeDrawingPadding().imePadding(), contentAlignment=Alignment.TopCenter) {
            AnimatedContent(targetState=route,transitionSpec={
                val forward=Page.valueOf(targetState.substringBefore('/')).ordinal>=Page.valueOf(initialState.substringBefore('/')).ordinal
                val dir=if(forward) 1 else -1
                (slideInHorizontally(tween(260)) {dir*it/9}+fadeIn(tween(205))) togetherWith
                    (slideOutHorizontally(tween(180)) {-dir*it/12}+fadeOut(tween(135)))
            },label="page") { current ->
                savedPages.SaveableStateProvider(current) {
                val session = remember(memory, current) { memory.page(current) }
                CompositionLocalProvider(Session provides session, DeviceSession provides memory.device) {
                val page=Page.valueOf(current.substringBefore('/'))
                val arg=current.substringAfter('/')
                Column(Modifier.widthIn(max=760.dp).fillMaxSize().verticalScroll(rememberScrollState())
                    .padding(start=12.dp,end=12.dp,top=8.dp,bottom=bottomSpace), verticalArrangement=Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        IconButton(onClick={ go(Page.HOME,"") }) {
                            Image(painterResource(R.drawable.ipcheck),"IPCheck",Modifier.size(30.dp))
                        }
                        Spacer(Modifier.weight(1f))
                        SmallAction(Icons.Outlined.Search, Page.IP.title()) { searching=true }
                        SmallAction(if (Hidden.current) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                            tr("切换 IP 遮罩","Toggle IP masking"),privacy)
                        SmallAction(Icons.Outlined.Translate,"中文 / English",language)
                        SmallAction(if(dark) Icons.Outlined.LightMode else Icons.Outlined.DarkMode,tr("切换主题","Theme"),theme)
                    }
                    if (page.tab in 1..3) Choices(Page.entries.filter { it.tab==page.tab },page,{it.title()}) { go(it,"") }
                    when(page) {
                        Page.HOME -> Home()
                        Page.IP -> Lookup(arg,false)
                        Page.WHOIS -> Lookup(arg,true)
                        Page.SITES -> Sites(arg)
                        Page.GPT, Page.CLAUDE -> Ai(page==Page.GPT)
                        Page.STATUS -> Status(arg)
                        Page.DNS -> DnsPage()
                        Page.RTC -> Exposure()
                        Page.SPEED -> Speed()
                        Page.PING -> Ping(arg)
                        Page.ENV, Page.PRINT, Page.CHECKS, Page.PRIVACY -> Device(page)
                        Page.TERMS, Page.POLICY -> Panel(page.title()) {
                            Note("IPCheck · One IP · AGPL-3.0")
                            if (page==Page.TERMS) Note(tr("仅用于诊断自己的网络。第三方数据可能延迟，信誉分与服务可用性仅供参考。","Use for your network diagnostics. Third-party scores and service data may be delayed."))
                            else Note(tr("启动时检测网络出口、服务状态和连通性。查询会发送到 One IP、ipbot 或相应站点。DNS、STUN、测速和全球 Ping 使用各页标明的服务。隐藏 IP 仅影响显示。偏好及每个 AI 诊断页最近 20 次出口变更保存在本机，可在对应页清空历史。IP 和 WHOIS 查询各缓存最近 10 条，可在查询页清空。地图服务会收到所在区域的图块请求。站点图标取自 DuckDuckGo 或 One IP。","Overview checks egress, availability and status. Requests go to One IP, ipbot or the sites shown. DNS, STUN, speed and ping use the listed providers. Masking affects display only. Preferences and up to 20 exit changes per AI page are stored locally. Clear history on that page. Up to ten IP and WHOIS lookups each can be cleared in the app. Map providers receive tile requests for the region. Icons come from DuckDuckGo or One IP."))
                        }
                    }
                    when(page) {
                        Page.DNS -> Faq("dns")
                        Page.RTC,Page.PRIVACY -> Faq("rtc")
                        Page.WHOIS -> Faq("whois")
                        else -> Unit
                    }
                    Directory()
                    Row(Modifier.horizontalScroll(rememberScrollState()),verticalAlignment=Alignment.CenterVertically) {
                        Note("IPCheck  ·  ")
                        Link(tr("文档","Guide")) { uri.openUri("https://huzhihui.com/blog/one-ip-guide") }
                        listOf(Page.TERMS,Page.POLICY).forEach { p -> Link(p.title()) { go(p,"") } }
                    }
                }
                }
                }
            }
            val nav = listOf(Page.HOME,Page.SITES,Page.ENV,Page.GPT,Page.STATUS)
            val tabIcons = listOf(Icons.Outlined.Search, Icons.Outlined.Cable, Icons.Outlined.Language,
                Icons.Outlined.AutoAwesome, Icons.Outlined.MonitorHeart)
            val labels = if(English.current) listOf("Home","Network","Browser","AI","Status") else listOf("概览","网络","浏览器","AI","状态")
            val shape = RoundedCornerShape(36.dp)
            Row(Modifier.align(Alignment.BottomCenter).onSizeChanged {navHeight=it.height}
                .padding(horizontal=14.dp,vertical=10.dp).widthIn(max=490.dp)
                .fillMaxWidth().glassSurface(shape,raised=true).padding(4.dp)) {
                nav.forEachIndexed { i,p ->
                    val active = i==page.tab
                    val tint by animateColorAsState(if(active) colors.primary else muted,label="tab color")
                    val interaction=remember {androidx.compose.foundation.interaction.MutableInteractionSource()}
                    val tabScale=animateFloatAsState(if(active) 1.06f else 1f,spring(.86f,480f),label="tab icon")
                    val bg by animateColorAsState(if(active) colors.primary.copy(.12f) else Color.Transparent,label="tab")
                    Column(Modifier.weight(1f).heightIn(min=56.dp).pressFeedback(interaction).clip(shape).background(bg).selectable(active,interactionSource=interaction,indication=LocalIndication.current,role=Role.Tab,
                        onClick={ stack=if (i==0) listOf("HOME/") else listOf("HOME/",p.name+"/") }).padding(vertical=6.dp),
                        horizontalAlignment=Alignment.CenterHorizontally) {
                        Icon(tabIcons[i],null,Modifier.size(22.dp).graphicsLayer {scaleX=tabScale.value;scaleY=tabScale.value},tint)
                        Text(labels[i],fontSize=11.sp,lineHeight=16.sp,color=tint,maxLines=1,overflow=TextOverflow.Ellipsis)
                    }
                }
            }
        }
        if(searching) GlassDialog(Page.IP.title(),{searching=false}) {
            Search("",tr("输入 IPv4 或 IPv6","IPv4 or IPv6")) { searching=false; go(Page.IP,it) }
        }
    }
}

@Composable fun Directory() {
    val go=Go.current
    Panel(tr("更多工具","All tools")) {
        val columns=if(LocalDensity.current.fontScale>1.3f) 1 else 2
        Page.entries.filter { it.tab!=0 }.chunked(columns).forEach { pair ->
            Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                pair.forEach { p ->
                    Row(Modifier.weight(1f).heightIn(min=56.dp).glassSurface(RoundedCornerShape(14.dp))
                        .pressClick { go(p,"") }.padding(10.dp),verticalAlignment=Alignment.CenterVertically) {
                        Icon(p.icon,null,Modifier.size(18.dp),colors.primary)
                        Text(p.title(),Modifier.weight(1f).padding(start=7.dp),fontSize=12.sp,lineHeight=17.sp)
                    }
                }
            }
        }
    }
}

@Composable fun SmallAction(icon: ImageVector,label:String, action:()->Unit) {
    IconButton(onClick=action,modifier=Modifier.padding(2.dp).size(48.dp)
        .glassSurface(androidx.compose.foundation.shape.CircleShape)) { Icon(icon,label,Modifier.size(19.dp),muted) }
}
@OptIn(ExperimentalLayoutApi::class)
@Composable fun Panel(title:String="", action: (@Composable ()->Unit)?=null, help:String?=null, body:@Composable ColumnScope.()->Unit) {
    Column(Modifier.fillMaxWidth().glassSurface(raised=true).padding(14.dp),
        verticalArrangement=Arrangement.spacedBy(9.dp)) {
        if(title.isNotBlank()) {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Text(masked(title),Modifier.weight(1f,fill=false),fontWeight=FontWeight.SemiBold,fontSize=14.sp,lineHeight=20.sp)
                if(help!=null) HelpIcon(title,help)
            }
            if(action!=null) FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End,
                verticalArrangement=Arrangement.spacedBy(4.dp)) {action()}
        }
        body()
    }
}
@Composable fun Note(value:String, tint:Color=muted) {
    Text(masked(value),fontSize=12.sp,lineHeight=18.sp,color=tint)
}
@Composable fun Link(value:String,click:()->Unit) {
    Text(masked(value),Modifier.sizeIn(minWidth=48.dp,minHeight=48.dp).clip(RoundedCornerShape(12.dp)).pressClick(click)
        .wrapContentSize(Alignment.Center).padding(horizontal=8.dp,vertical=8.dp),
        color=colors.primary,fontSize=12.sp,lineHeight=17.sp,fontWeight=FontWeight.Medium)
}
@Composable fun Fact(name:String,value:String,tint:Color=colors.onSurface) {
    if(value.isBlank() || value=="null") return
    Row(Modifier.fillMaxWidth().padding(vertical=3.dp),verticalAlignment=Alignment.CenterVertically) {
        Row(Modifier.weight(.42f),verticalAlignment=Alignment.CenterVertically) {
            Text(masked(name), Modifier.weight(1f,fill=false),fontSize=13.sp,lineHeight=18.sp,color=muted)
            val explanation=fieldExplanation(name)
            if(explanation!=null) HelpIcon(name,explanation)
        }
        Text(masked(value),Modifier.weight(.58f),fontSize=13.sp,lineHeight=18.sp,color=tint,
            textAlign=TextAlign.End,fontWeight=FontWeight.Medium)
    }
}
@Composable fun Badge(value:String, tint:Color=colors.primary) {
    Text(masked(value),Modifier.glassSurface(RoundedCornerShape(9.dp),tint).padding(horizontal=7.dp,vertical=4.dp),
        color=tint,fontWeight=FontWeight.Medium,fontSize=11.sp,lineHeight=15.sp)
}
@Composable fun <T> Choices(items:List<T>,selected:T,label:@Composable (T)->String,select:(T)->Unit) {
    val scroll=rememberScrollState()
    Row(Modifier.fillMaxWidth().horizontalScroll(scroll),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
        items.forEach { item ->
            val on=item==selected
            Text(label(item),Modifier.heightIn(min=48.dp).glassSurface(RoundedCornerShape(14.dp),if(on) colors.primary else muted)
                .background(if(on) colors.primary.copy(.12f) else Color.Transparent)
                .selectable(on,role=Role.Tab,onClick={select(item)}).wrapContentHeight(Alignment.CenterVertically)
                .padding(horizontal=12.dp,vertical=10.dp),
                fontSize=13.sp,lineHeight=18.sp,color=if(on) colors.primary else muted)
        }
    }
    LaunchedEffect(selected) {
        val index=items.indexOf(selected)
        if(index>=0 && items.size>1) {
            val max=snapshotFlow { scroll.maxValue }.first { it!=Int.MAX_VALUE }
            scroll.scrollTo((index.toLong()*max/(items.size-1)).toInt())
        }
    }
}
@Composable fun Search(initial:String,hint:String,button:String=tr("查询","Search"),submit:(String)->Unit) {
    var input by rememberSaveable(initial) { mutableStateOf(initial) }
    val keyboard=androidx.compose.ui.platform.LocalFocusManager.current
    fun send() { if(input.isNotBlank()) { keyboard.clearFocus(); submit(input.trim()) } }
    val field:@Composable (Modifier)->Unit={modifier->
        OutlinedTextField(input,{input=it.take(255)},modifier.glassSurface(RoundedCornerShape(16.dp)),
            shape=RoundedCornerShape(16.dp),placeholder={Note(hint)},singleLine=true,
            visualTransformation=if(Hidden.current) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions=KeyboardOptions(imeAction=ImeAction.Search),keyboardActions=KeyboardActions(onSearch={send()}))
    }
    val fontScale=LocalDensity.current.fontScale
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if(maxWidth<340.dp || fontScale>1.3f) Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
            field(Modifier.fillMaxWidth())
            GlassButton(onClick={send()},enabled=input.isNotBlank(),modifier=Modifier.align(Alignment.End)) {Text(button,fontSize=13.sp)}
        } else Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            field(Modifier.weight(1f))
            GlassButton(onClick={send()},enabled=input.isNotBlank()) {Text(button,fontSize=13.sp)}
        }
    }
}
@Composable fun Refresh(onClick:()->Unit) = Link(tr("重新检测","Refresh"),onClick)

@Composable fun Pending(label:String=tr("加载中","Loading")) {
    Row(Modifier.heightIn(min=28.dp).clearAndSetSemantics {
        stateDescription=label;progressBarRangeInfo=ProgressBarRangeInfo.Indeterminate
    },verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        WaitingOrb()
        Note(label)
    }
}

@Composable fun <T:Any> Load(id:String, fetch:suspend ()->T, errorLabel:String="",
    pending:@Composable ()->Unit={Pending()}, render:@Composable (T)->Unit) {
    var retry by rememberSession("retry:$id") { mutableIntStateOf(0) }
    SessionGroup("load:$id",retry) {
    var result by rememberSession("result") { mutableStateOf<T?>(null) }
    var failed by rememberSession("error") { mutableStateOf<String?>(null) }
    SessionEffect("fetch") {
        try { val value=fetch(); ensureActive(); result=value }
        catch(e:Exception) { ensureActive(); failed=e.message ?: "Error" }
    }
    val value=result
    if(value!=null) render(value)
    else if(failed!=null) Row(verticalAlignment=Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { Note(errorLabel+failed.orEmpty().take(160),colors.error) }
        Refresh { retry++ }
    } else pending()
    }
}
