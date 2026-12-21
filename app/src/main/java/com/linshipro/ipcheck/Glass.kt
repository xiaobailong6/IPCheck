package com.linshipro.ipcheck

import android.animation.ValueAnimator
import android.os.Build
import android.view.WindowManager
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver

/** Static optical layers: no per-card live blur or animated full-screen shader. */
@Composable fun Modifier.glassSurface(
    shape:Shape=RoundedCornerShape(20.dp),
    accent:Color=colors.primary
):Modifier {
    val surface=colors.surface
    val dark=surface.luminance()<.5f
    val fill=Brush.linearGradient(listOf(
        lerp(surface,accent,if(dark) .13f else .045f).copy(.96f),
        surface.copy(if(dark) .88f else .82f),
        lerp(surface,accent,.07f).copy(.94f)))
    val edge=Brush.linearGradient(listOf(
        Color.White.copy(if(dark) .18f else .72f),
        accent.copy(if(dark) .09f else .12f),
        Color.White.copy(if(dark) .06f else .45f)))
    // Keep every optical layer inside the rounded outline; no external elevation band.
    return clip(shape).background(fill).border(1.dp,edge,shape)
}

@Composable fun Modifier.glassBackdrop():Modifier {
    val base=colors.background
    val blue=colors.primary.copy(.12f)
    val aqua=Color(0xff52cbb5).copy(if(base.luminance()<.5f) .07f else .09f)
    return drawWithCache {
        val top=Brush.radialGradient(listOf(blue,Color.Transparent),
            center=Offset(size.width,.05f*size.height),radius=size.width*1.25f)
        val bottom=Brush.radialGradient(listOf(aqua,Color.Transparent),
            center=Offset(0f,size.height*.8f),radius=size.width*1.4f)
        onDrawBehind {drawRect(base);drawRect(top);drawRect(bottom)}
    }
}

@Composable fun GlassButton(onClick:()->Unit,modifier:Modifier=Modifier,enabled:Boolean=true,
    content:@Composable RowScope.()->Unit) {
    val interaction=remember {MutableInteractionSource()}
    val tint=if(enabled) colors.primary else muted.copy(.6f)
    val shape=RoundedCornerShape(16.dp)
    Button(onClick=onClick,enabled=enabled,shape=shape,
        modifier=modifier.heightIn(min=48.dp).pressFeedback(interaction).glassSurface(shape,tint),
        interactionSource=interaction,elevation=null,
        colors=ButtonDefaults.buttonColors(containerColor=Color.Transparent,contentColor=tint,
            disabledContainerColor=Color.Transparent,disabledContentColor=tint),
        contentPadding=PaddingValues(horizontal=16.dp,vertical=10.dp),content=content)
}

val LocalAppLifecycle=staticCompositionLocalOf<Lifecycle> {error("Missing activity lifecycle")}
private val LocalWaitingAnimation=compositionLocalOf {false}

/** Receive the actual activity lifecycle, including when LocalContext is a theme wrapper. */
@Composable fun WaitingMotionHost(lifecycle:Lifecycle,content:@Composable ()->Unit) {
    var resumed by remember(lifecycle) {mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))}
    var systemAnimations by remember(lifecycle) {mutableStateOf(ValueAnimator.areAnimatorsEnabled())}
    DisposableEffect(lifecycle) {
        val observer=LifecycleEventObserver {_,_->
            resumed=lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            systemAnimations=ValueAnimator.areAnimatorsEnabled()
        }
        lifecycle.addObserver(observer)
        onDispose {lifecycle.removeObserver(observer)}
    }
    val durationScale=rememberCoroutineScope().coroutineContext[MotionDurationScale]
    val enabled=durationScale?.scaleFactor?.let {it>0f} ?: systemAnimations
    CompositionLocalProvider(LocalAppLifecycle provides lifecycle,
        LocalWaitingAnimation provides (resumed && enabled),content=content)
}

/** Intersect with the root window as well as any ancestor clipping (scroll containers). */
internal fun LayoutCoordinates.isVisibleInWindow():Boolean {
    if(!isAttached) return false
    val bounds=boundsInWindow()
    val window=findRootCoordinates().boundsInWindow()
    return !bounds.isEmpty && !window.isEmpty && bounds.overlaps(window)
}

/** Compose owns the rotation and changing arc; no optional custom clock can freeze it. */
@Composable fun WaitingOrb(modifier:Modifier=Modifier,compact:Boolean=false,
    label:String=tr("正在检测","Testing")) {
    var visible by remember {mutableStateOf(false)}
    val animate=LocalWaitingAnimation.current && visible
    val tint=colors.primary
    Box(modifier.size(if(compact) 16.dp else 22.dp)
        .onGloballyPositioned {visible=it.isVisibleInWindow()}
        .clearAndSetSemantics {contentDescription=label;progressBarRangeInfo=ProgressBarRangeInfo.Indeterminate},
        contentAlignment=Alignment.Center) {
        if(animate) CircularProgressIndicator(Modifier.fillMaxSize(),color=tint,strokeWidth=2.dp,
            trackColor=tint.copy(.12f))
        else Icon(Icons.Outlined.HourglassEmpty,null,Modifier.fillMaxSize(),tint)
    }
}

@Composable fun Modifier.pressFeedback(source:MutableInteractionSource):Modifier {
    val pressed by source.collectIsPressedAsState()
    val factor=animateFloatAsState(if(pressed) .975f else 1f,
        animationSpec=spring(dampingRatio=.78f,stiffness=620f),label="press")
    return graphicsLayer { scaleX=factor.value;scaleY=factor.value }
}

@Composable fun Modifier.pressClick(onClick:()->Unit):Modifier {
    val source=remember {MutableInteractionSource()}
    return pressFeedback(source).clickable(interactionSource=source,indication=LocalIndication.current,
        role=Role.Button,onClick=onClick)
}

@Composable fun GlassDialog(title:String,onClose:()->Unit,body:@Composable ColumnScope.()->Unit) {
    Dialog(onDismissRequest=onClose,properties=DialogProperties(usePlatformDefaultWidth=false)) {
        val window=(LocalView.current.parent as? DialogWindowProvider)?.window
        DisposableEffect(window) {
            if(window!=null && Build.VERSION.SDK_INT>=31) {
                val params=window.attributes
                params.setBlurBehindRadius(22)
                window.attributes=params
                window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            }
            window?.setDimAmount(.32f)
            onDispose { }
        }
        val shape=RoundedCornerShape(26.dp)
        val entrance=remember {Animatable(0f)}
        LaunchedEffect(Unit) {entrance.animateTo(1f,tween(230,easing=LinearOutSlowInEasing))}
        val dismiss=remember {MutableInteractionSource()}
        Box(Modifier.fillMaxSize().clickable(interactionSource=dismiss,indication=null,
            onClickLabel=tr("关闭","Close"),onClick=onClose).safeDrawingPadding().imePadding()
            .padding(horizontal=20.dp,vertical=24.dp),contentAlignment=Alignment.Center) {
            val inside=remember {MutableInteractionSource()}
            Column(Modifier.widthIn(max=440.dp).fillMaxWidth().graphicsLayer {
                alpha=entrance.value
                scaleX=.91f+.09f*entrance.value
                scaleY=scaleX
                translationY=(1f-entrance.value)*14.dp.toPx()
            }.glassSurface(shape)
                .clickable(interactionSource=inside,indication=null) {}
                .padding(start=20.dp,end=16.dp,top=12.dp,bottom=20.dp)) {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text(masked(title),Modifier.weight(1f),fontSize=17.sp,lineHeight=23.sp,fontWeight=FontWeight.SemiBold)
                    IconButton(onClick=onClose) {Icon(Icons.Outlined.Close,tr("关闭","Close"),Modifier.size(20.dp),muted)}
                }
                Column(Modifier.fillMaxWidth().weight(1f,fill=false).verticalScroll(rememberScrollState())
                    .padding(end=4.dp),verticalArrangement=Arrangement.spacedBy(9.dp),content=body)
            }
        }
    }
}

@Composable fun HelpIcon(label:String,description:String) {
    var isShowing by remember {mutableStateOf(false)}
    IconButton(onClick={isShowing=true},modifier=Modifier.size(48.dp)) {
        Icon(Icons.Outlined.Info,tr("说明 · ","Explain · ")+label,Modifier.size(16.dp),muted)
    }
    if(isShowing) GlassDialog(label,{isShowing=false}) {
        Text(masked(description),fontSize=14.sp,lineHeight=23.sp,color=colors.onSurface)
    }
}

@Composable fun Disclosure(label:String,expanded:Boolean,toggle:()->Unit,body:@Composable ()->Unit) {
    val rotation=animateFloatAsState(if(expanded) 180f else 0f,label="disclosure")
    Row(Modifier.fillMaxWidth().heightIn(min=48.dp).clip(RoundedCornerShape(12.dp)).pressClick(toggle).padding(vertical=9.dp,horizontal=4.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Text(masked(label),Modifier.weight(1f),fontSize=13.sp,lineHeight=19.sp,fontWeight=FontWeight.Medium)
        Icon(Icons.Outlined.ExpandMore,if(expanded) tr("收起","Collapse") else tr("展开","Expand"),
            Modifier.size(20.dp).graphicsLayer {rotationZ=rotation.value},muted)
    }
    AnimatedVisibility(expanded,enter=expandVertically()+fadeIn(),exit=shrinkVertically()+fadeOut()) {
        Column(Modifier.fillMaxWidth().padding(horizontal=4.dp,vertical=5.dp),verticalArrangement=Arrangement.spacedBy(7.dp)) {
            body()
        }
    }
}

@Composable fun CountUp(value:Int,tint:Color,large:Boolean=false) {
    val animated=remember {Animatable(value.toFloat())}
    LaunchedEffect(value) {animated.animateTo(value.toFloat(),tween(if(large) 620 else 275))}
    Text(animated.value.toInt().toString(),fontSize=if(large) 44.sp else 24.sp,
        lineHeight=if(large) 46.sp else 30.sp,fontWeight=FontWeight.Bold,color=tint)
}
