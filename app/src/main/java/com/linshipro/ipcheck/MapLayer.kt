package com.linshipro.ipcheck

import android.content.Context
import android.graphics.BitmapFactory
import android.net.http.HttpResponseCache
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.*
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONObject
import kotlin.math.*

data class Coordinates(val lat:Double,val lon:Double)

fun coordinates(data:JSONObject):Coordinates? {
    fun valid(lat:Double,lon:Double)=if(lat in -90.0..90.0 && lon in -180.0..180.0) Coordinates(lat,lon) else null
    return valid(data.optDouble("latitude"),data.optDouble("longitude"))
        ?: data.rows("geo_sources").firstNotNullOfOrNull {valid(it.optDouble("lat"),it.optDouble("lon"))}
}

internal fun Coordinates.tilePoint(zoom:Int):Pair<Double,Double> {
    val count=(1 shl zoom).toDouble()
    val latRad=Math.toRadians(lat.coerceIn(-85.05112878,85.05112878))
    return (lon+180.0)/360.0*count to ((1.0-asinh(tan(latRad))/PI)/2.0*count).coerceIn(0.0,count)
}

private val mapSlots=Semaphore(3)
private val mapCacheLock=Any()
private suspend fun tile(context:Context,zoom:Int,x:Int,y:Int):ImageBitmap=mapSlots.withPermit {
    withContext(Dispatchers.IO) {
        synchronized(mapCacheLock) {
            if(HttpResponseCache.getInstalled()==null)
                HttpResponseCache.install(File(context.cacheDir,"map-tiles"),32L*1024*1024)
        }
        val wrapped=Math.floorMod(x,1 shl zoom)
        val c=URL("https://tile.openstreetmap.org/$zoom/$wrapped/$y.png").openConnection() as HttpURLConnection
        try {
            c.useCaches=true
            c.connectTimeout=4500
            c.readTimeout=6000
            c.instanceFollowRedirects=false
            c.setRequestProperty("User-Agent","IPCheck/1.2 (Android; com.linshipro.ipcheck)")
            check(c.responseCode==200 && c.contentType?.startsWith("image/png")==true)
            val bytes=c.inputStream.use { stream ->
                val data=ByteArray(512*1024)
                var n=0
                while(n<data.size) {
                    val count=stream.read(data,n,data.size-n)
                    if(count<0) break
                    n+=count
                }
                data.copyOf(n)
            }
            val opts=BitmapFactory.Options().apply {inJustDecodeBounds=true}
            BitmapFactory.decodeByteArray(bytes,0,bytes.size,opts)
            check(opts.outWidth==256 && opts.outHeight==256)
            requireNotNull(BitmapFactory.decodeByteArray(bytes,0,bytes.size)).asImageBitmap()
        } finally {c.disconnect()}
    }
}

@Composable fun LocationTiles(point:Coordinates,background:Boolean,modifier:Modifier=Modifier) {
    if(Hidden.current) return
    val context=LocalContext.current.applicationContext
    val uri=LocalUriHandler.current
    val dark=colors.surface.luminance()<.5f
    val surface=colors.surface
    var zoom by remember(point) {mutableIntStateOf(6)}
    var visible by remember {mutableStateOf(false)}
    val density=LocalDensity.current
    BoxWithConstraints(modifier.clip(RoundedCornerShape(if(background) 0.dp else 9.dp))
        .onGloballyPositioned {visible=!it.boundsInWindow().isEmpty}) {
        val edge=with(density) {256.dp.toPx()}
        val (cx,cy)=point.tilePoint(zoom)
        val left=cx-constraints.maxWidth/(2.0*edge)
        val top=cy-constraints.maxHeight/(2.0*edge)
        val right=2*cx-left
        val bottom=2*cy-top
        val region=remember(point,zoom,left,top) {
            buildList {
                for(y in max(0,floor(top).toInt()) until min(1 shl zoom,ceil(bottom).toInt()))
                    for(x in floor(left).toInt() until ceil(right).toInt()) add(x to y)
            }
        }
        val images=remember(point,zoom,region) {mutableStateMapOf<Pair<Int,Int>,ImageBitmap>()}
        LaunchedEffect(region,visible,zoom) {
            if(visible) {
                delay(125)
                region.filterNot {it in images}.forEach { p->launch {
                    optional {tile(context,zoom,p.first,p.second)}?.let { images[p]=it }
                } }
            }
        }
        val alpha by animateFloatAsState(if(images.size==region.size && images.isNotEmpty()) 1f else 0f,
            tween(380),label="tiles")
        if(alpha<1f) WorldMap(point.lat,point.lon,compact=true)
        val filter=remember(dark,background) {
            when {
                dark -> ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(
                    -.22f,-.56f,-.08f,0f,235f, -.22f,-.56f,-.08f,0f,241f,
                    -.22f,-.56f,-.08f,0f,249f, 0f,0f,0f,1f,0f)))
                background -> ColorFilter.colorMatrix(ColorMatrix().apply {setToSaturation(.45f)})
                else -> null
            }
        }
        Canvas(Modifier.matchParentSize()) {
            images.forEach { (p,img) ->
                val dx=((p.first-left)*edge).roundToInt()
                val dy=((p.second-top)*edge).roundToInt()
                val side=ceil(edge).toInt()+1
                drawImage(img,dstOffset=IntOffset(dx,dy),dstSize=IntSize(side,side),alpha=alpha,colorFilter=filter)
            }
            if(background) {
                drawRect(surface.copy(.45f))
                drawRect(Brush.horizontalGradient(0f to surface,.45f to surface.copy(0f)))
            }
            if(alpha>0f) {
                drawCircle(Color.White,7.dp.toPx(),center,alpha=alpha)
                drawCircle(Color(0xff3976d2),5.dp.toPx(),center,alpha=alpha)
            }
        }
        if(!background) {
            Column(Modifier.align(Alignment.TopEnd).padding(7.dp).glassSurface(RoundedCornerShape(14.dp))) {
                Link(" ＋ ") {zoom=(zoom+1).coerceAtMost(14)}
                Link(" − ") {zoom=(zoom-1).coerceAtLeast(2)}
            }
            Link(tr("打开地图 ↗","Open map ↗")) {
                val lat=point.lat
                val lon=point.lon
                uri.openUri(if(lat in 3.8..53.6 && lon in 73.5..135.1)
                    "https://uri.amap.com/marker?position=$lon,$lat&coordinate=wgs84&src=ipcheck"
                    else "https://www.openstreetmap.org/?mlat=$lat&mlon=$lon#map=$zoom/$lat/$lon")
            }
        }
        if(alpha>0f) Text("© OpenStreetMap contributors",Modifier.align(Alignment.BottomEnd)
            .glassSurface(RoundedCornerShape(topStart=8.dp)).clickable {uri.openUri("https://www.openstreetmap.org/copyright")}
            .padding(horizontal=5.dp,vertical=2.dp),color=muted,fontSize=9.sp,lineHeight=12.sp)
    }
}
