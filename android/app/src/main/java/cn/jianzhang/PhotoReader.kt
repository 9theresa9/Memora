package cn.jianzhang

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import android.os.Build
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.nio.ByteBuffer

// Display a sampled bitmap; exporting always fetches the exact original separately.
private fun decodePicture(source: ByteArray, edge: Int): Bitmap? {
    if (Build.VERSION.SDK_INT>=28) {
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(source))) { decoder,info,_ ->
            val largest=maxOf(info.size.width,info.size.height)
            if (largest>edge) {
                val ratio=edge.toFloat()/largest
                decoder.setTargetSize((info.size.width*ratio).toInt().coerceAtLeast(1),
                    (info.size.height*ratio).toInt().coerceAtLeast(1))
            }
        }
    }
    val opts=BitmapFactory.Options().apply { inJustDecodeBounds=true }
    BitmapFactory.decodeByteArray(source,0,source.size,opts)
    if (opts.outWidth<1 || opts.outHeight<1) return null
    opts.inJustDecodeBounds=false
    opts.inSampleSize=1
    while (maxOf(opts.outWidth,opts.outHeight)/opts.inSampleSize>edge) opts.inSampleSize*=2
    val bitmap=BitmapFactory.decodeByteArray(source,0,source.size,opts) ?: return null
    val exif=runCatching { ExifInterface(ByteArrayInputStream(source)) }.getOrNull() ?: return bitmap
    val orientation=exif.getAttributeInt(ExifInterface.TAG_ORIENTATION,ExifInterface.ORIENTATION_NORMAL)
    val rotation=when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90,ExifInterface.ORIENTATION_TRANSPOSE -> 90f
        ExifInterface.ORIENTATION_ROTATE_180 -> 180f
        ExifInterface.ORIENTATION_ROTATE_270,ExifInterface.ORIENTATION_TRANSVERSE -> 270f
        else -> 0f
    }
    val matrix=Matrix().apply {
        setRotate(rotation)
        when(orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL,ExifInterface.ORIENTATION_TRANSPOSE,
            ExifInterface.ORIENTATION_TRANSVERSE -> postScale(-1f,1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> postScale(1f,-1f)
        }
    }
    return if (matrix.isIdentity) bitmap else Bitmap.createBitmap(bitmap,0,0,bitmap.width,bitmap.height,matrix,true)
}

@Composable
fun Picture(j:Journal,kind:String,key:String,full:Boolean,modifier:Modifier) {
    if (j.sample) {
        Landscape(key.toIntOrNull() ?: 0,modifier)
        return
    }
    val owner=j.owner
    androidx.compose.runtime.key(owner,kind,key,full) {
        var bitmap by remember { mutableStateOf<Bitmap?>(null) }
        var fallback by remember { mutableStateOf(false) }
        var failed by remember { mutableStateOf(false) }
        var retry by remember { mutableIntStateOf(0) }
        LaunchedEffect(retry) {
            failed=false
            suspend fun fetch(original:Boolean): Bitmap? {
                return try {
                    val bytes=j.photo(kind,key,original).data
                    withContext(Dispatchers.Default) { decodePicture(bytes,if(original) 2560 else 1200) }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) { null }
            }
            val image=fetch(full)
            val display=if (image==null && full && j.online && owner==j.owner) fetch(false) else image
            if (j.online && owner==j.owner) {
                fallback=full && image==null && display!=null
                bitmap=display
                failed=display==null
            }
        }
        Box(modifier.background(if(full) Color.Black else PageTint),contentAlignment=Alignment.Center) {
            val value=bitmap
            when {
                value!=null -> Image(value.asImageBitmap(),null,Modifier.fillMaxSize(),
                    contentScale=if (full) ContentScale.Fit else ContentScale.Crop)
                failed -> TextButton(onClick={retry++}) {
                    Text(if (full) "暂时无法读取，点此重试" else "重试", color=if (full) Paper else Ink)
                }
                else -> CircularProgressIndicator(Modifier.size(24.dp),color=if (full) Paper else Ink)
            }
            if (fallback) Text("当前为缩略图",Modifier.align(Alignment.BottomCenter)
                .background(Color.Black.copy(alpha=.8f)).padding(6.dp),color=Paper,fontSize=13.sp)
        }
    }
}

@Composable
private fun ZoomablePhoto(j:Journal,r:Record,index:Int,active:Boolean,onZoom:(Boolean)->Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds(),contentAlignment=Alignment.Center) {
        val width=constraints.maxWidth.toFloat()
        val height=constraints.maxHeight.toFloat()
        var zoom by remember { mutableFloatStateOf(1f) }
        var pan by remember { mutableStateOf(Offset.Zero) }
        fun adjust(scale:Float,move:Offset) {
            zoom=scale.coerceIn(1f,4f)
            val dx=width*(zoom-1f)/2f
            val dy=height*(zoom-1f)/2f
            pan=Offset(move.x.coerceIn(-dx,dx),move.y.coerceIn(-dy,dy))
            if (active) onZoom(zoom>1f)
        }
        fun toggle()=adjust(if (zoom>1f) 1f else 2f,Offset.Zero)
        LaunchedEffect(active,width,height) { adjust(1f,Offset.Zero) }
        val transform=rememberTransformableState { delta,offset,_ ->
            adjust(zoom*delta,pan+offset)
        }
        val description="照片 ${index+1}，共 ${r.photos.size} 张"
        Box(Modifier.fillMaxSize()
            .semantics {
                contentDescription=description
                customActions=listOf(CustomAccessibilityAction(if (zoom>1f) "还原" else "放大") {toggle();true})
            }
            .pointerInput(active,width,height) {detectTapGestures(onDoubleTap={toggle()})}
            .transformable(state=transform,canPan={zoom>1f})
            .graphicsLayer {
                scaleX=zoom
                scaleY=zoom
                translationX=pan.x
                translationY=pan.y
            },
            contentAlignment=Alignment.Center) {
            Picture(j,r.kind,r.photos[index],true,
                if (j.sample) Modifier.fillMaxWidth().aspectRatio(1.45f) else Modifier.fillMaxSize())
        }
    }
}

@Composable
internal fun PhotoReader(j:Journal,p:Place,r:Record) {
    if (r.deleted || r.photos.isEmpty()) {
        Column { TextButton(onClick={j.back()}) {Text("返回")}; Caption("这张照片暂不可用。") }
        return
    }
    val pager=rememberPagerState(initialPage=p.index.coerceIn(0,r.photos.lastIndex)) {r.photos.size}
    val scope=rememberCoroutineScope()
    val index=pager.currentPage.coerceIn(0,r.photos.lastIndex)
    var zoomed by remember { mutableStateOf(false) }
    val current by rememberUpdatedState(p)
    LaunchedEffect(pager) {
        snapshotFlow {pager.settledPage}.collect { i ->
            if (j.screen==current && current.index!=i) j.update(current.copy(index=i))
        }
    }
    fun move(i:Int) {
        if (i in r.photos.indices) scope.launch {pager.animateScrollToPage(i)}
    }
    BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xFF0B1317))) {
        val short=maxHeight<420.dp
        Column(Modifier.fillMaxSize(),horizontalAlignment=Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().padding(horizontal=8.dp),verticalAlignment=Alignment.CenterVertically) {
                TextButton(onClick={j.back()}) { Text("返回",color=Paper) }
                Text(r.label,Modifier.weight(1f),color=Paper,maxLines=1,overflow=TextOverflow.Ellipsis)
                Text("${index+1} / ${r.photos.size}",Modifier.padding(horizontal=8.dp),color=Gilt)
            }
            HorizontalPager(pager,Modifier.fillMaxWidth().weight(1f).testTag("photoPager"),userScrollEnabled=!zoomed,
                key={r.photos[it]}) { i ->
                ZoomablePhoto(j,r,i,index==i) {zoomed=it}
            }
            if (!short && j.sample) {
                val title=photoNames.getOrNull(r.photos[index].toIntOrNull() ?: -1).orEmpty()
                Text("合成风景 · $title",fontSize=13.sp,color=Paper)
            }
            if (!short && r.photos.size>1) {
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(8.dp),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                    r.photos.forEachIndexed { i,id ->
                        val shape=RoundedCornerShape(8.dp)
                        val line=if (index==i) Modifier.border(2.dp,Gilt,shape) else Modifier
                        Picture(j,r.kind,id,false,Modifier.size(48.dp).clip(shape).then(line)
                            .clickable(role=Role.Button) {move(i)}.semantics {
                                selected=i==index
                                contentDescription="跳到第 ${i+1} 张"
                            })
                    }
                }
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),verticalAlignment=Alignment.CenterVertically) {
                if (index>0) TextButton(onClick={move(index-1)}) { Text("上一张",color=Paper) }
                if (index<r.photos.lastIndex) TextButton(onClick={move(index+1)}) { Text("下一张",color=Paper) }
                if (j.online) TextButton(onClick={j.request("original",r,r.photos[index])}) {Text("保存原图",color=Gilt)}
                if (r.converted.isEmpty()) TextButton(onClick={j.request("remove",r,r.photos[index])}) {
                    Text("移除照片",color=Color(0xFFFFB6A0))
                }
            }
        }
    }
}
