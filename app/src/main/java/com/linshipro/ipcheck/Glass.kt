package com.linshipro.ipcheck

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
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider

@Composable fun Modifier.pressFeedback(source:MutableInteractionSource):Modifier {
    val pressed by source.collectIsPressedAsState()
    val factor by animateFloatAsState(if(pressed) .94f else 1f,
        animationSpec=spring(dampingRatio=.78f,stiffness=620f),label="press")
    return graphicsLayer { scaleX=factor;scaleY=factor }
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
        val dark=colors.surface.luminance()<.5f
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
            }.clip(shape).background(Brush.linearGradient(listOf(
                lerp(colors.surface,colors.primary,.06f).copy(.98f),
                colors.surface.copy(.90f),lerp(colors.surface,colors.primary,.09f).copy(.97f))))
                .border(1.dp,Brush.linearGradient(listOf(Color.White.copy(if(dark) .34f else .98f),
                    colors.primary.copy(.14f),Color.White.copy(.45f))),shape)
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
    IconButton(onClick={isShowing=true},modifier=Modifier.size(30.dp)) {
        Icon(Icons.Outlined.Info,tr("说明 · ","Explain · ")+label,Modifier.size(16.dp),muted)
    }
    if(isShowing) GlassDialog(label,{isShowing=false}) {
        Text(masked(description),fontSize=14.sp,lineHeight=23.sp,color=colors.onSurface)
    }
}

@Composable fun Disclosure(label:String,expanded:Boolean,toggle:()->Unit,body:@Composable ()->Unit) {
    val rotation by animateFloatAsState(if(expanded) 180f else 0f,label="disclosure")
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).pressClick(toggle).padding(vertical=9.dp,horizontal=4.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Text(masked(label),Modifier.weight(1f),fontSize=13.sp,lineHeight=19.sp,fontWeight=FontWeight.Medium)
        Icon(Icons.Outlined.ExpandMore,if(expanded) tr("收起","Collapse") else tr("展开","Expand"),
            Modifier.size(20.dp).graphicsLayer {rotationZ=rotation},muted)
    }
    AnimatedVisibility(expanded,enter=expandVertically()+fadeIn(),exit=shrinkVertically()+fadeOut()) {
        Column(Modifier.fillMaxWidth().padding(horizontal=4.dp,vertical=5.dp),verticalArrangement=Arrangement.spacedBy(7.dp)) {
            body()
        }
    }
}

@Composable fun CountUp(value:Int,tint:Color,large:Boolean=false) {
    val animated=remember {Animatable(0f)}
    LaunchedEffect(value) {animated.animateTo(value.toFloat(),tween(if(large) 620 else 275))}
    Text(animated.value.toInt().toString(),fontSize=if(large) 44.sp else 24.sp,
        lineHeight=if(large) 46.sp else 30.sp,fontWeight=FontWeight.Bold,color=tint)
}
