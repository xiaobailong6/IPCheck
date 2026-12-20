package com.linshipro.ipcheck

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

private val cachedIcons=object:LruCache<String,Bitmap>(2*1024*1024) {
    override fun sizeOf(key:String,value:Bitmap)=value.byteCount
}
private val iconSlots=Semaphore(2)

@Composable fun SiteIcon(url:String) {
    var visible by remember { mutableStateOf(false) }
    var icon by remember(url) { mutableStateOf(cachedIcons.get(url)) }
    LaunchedEffect(visible,url) {
        if(!visible || icon!=null || url.isBlank()) return@LaunchedEffect
        delay(350)
        icon=optional {
            iconSlots.withPermit {
                cachedIcons.get(url) ?: OneIpApi.request(url,3000) { c ->
                    check(c.responseCode==200)
                    val data=ByteArray(128*1024)
                    var used=0
                    c.inputStream.use {stream->
                        while(used<data.size) {
                            val n=stream.read(data,used,data.size-used)
                            if(n<0) break
                            used+=n
                        }
                    }
                    val options=BitmapFactory.Options().apply { inJustDecodeBounds=true }
                    BitmapFactory.decodeByteArray(data,0,used,options)
                    check(options.outWidth in 1..512 && options.outHeight in 1..512)
                    options.inJustDecodeBounds=false
                    options.inSampleSize=(maxOf(options.outWidth,options.outHeight)/48).coerceAtLeast(1)
                    requireNotNull(BitmapFactory.decodeByteArray(data,0,used,options)).also {cachedIcons.put(url,it)}
                }
            }
        }
    }
    val box=Modifier.padding(end=5.dp).size(15.dp).onGloballyPositioned { visible=!it.boundsInWindow().isEmpty }
    val bitmap=icon
    if(bitmap==null) Icon(Icons.Outlined.Language,null,box,muted)
    else Image(bitmap.asImageBitmap(),null,box)
}
