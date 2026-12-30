package cn.jianzhang

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs

val Ink = Color(0xFF143946)
val Muted = Color(0xFF4A6369)
val Brass = Color(0xFF81541F)
val Rust = Color(0xFF9A402D)
val Gilt = Color(0xFFFAD898)
val Paper = Color(0xFFFFFBF1)
val PageTint = Color(0xFFF7F1E5)

@Composable
fun PageTitle(title: String) {
    Text(title, Modifier.semantics { heading() }, color=Ink, fontFamily=FontFamily.Serif,
        fontSize=26.sp, lineHeight=36.sp)
}

@Composable
fun Caption(text: String) {
    Text(text, color=Muted, fontSize=14.sp, lineHeight=22.sp)
}

@Composable
fun LineLink(title: String, description: String="", onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(role=Role.Button,onClick=onClick)
        .heightIn(min=56.dp).padding(vertical=10.dp),
        horizontalArrangement=Arrangement.spacedBy(12.dp), verticalAlignment=Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement=Arrangement.spacedBy(4.dp)) {
            Text(title, color=Ink, fontSize=18.sp, lineHeight=26.sp, maxLines=3, overflow=TextOverflow.Ellipsis)
            if (description.isNotBlank()) Caption(description)
        }
        Text("›", color=Brass, fontSize=24.sp)
    }
}

private fun DrawScope.land(color: Color, vararg coords: Float) {
    val path = Path().apply {
        moveTo(coords[0],coords[1])
        for (n in 2 until coords.size step 2) lineTo(coords[n],coords[n+1])
        close()
    }
    drawPath(path,color)
}

private fun DrawScope.cloud(right: Boolean, y: Float, sizeFactor: Float, tint: Color) {
    val path = Path().apply {
        fun x(i: Int) = if (right) 320f-i*sizeFactor else i*sizeFactor
        fun h(i: Int) = y + i*sizeFactor
        moveTo(x(0),h(0))
        cubicTo(x(25),h(-3),x(34),h(3),x(40),h(11))
        cubicTo(x(60),h(5),x(70),h(17),x(73),h(25))
        cubicTo(x(89),h(23),x(99),h(32),x(108),h(45))
        cubicTo(x(118),h(41),x(139),h(49),x(146),h(55))
        lineTo(x(48),h(56))
        lineTo(x(110),h(60))
        lineTo(x(0),h(63))
        close()
    }
    drawPath(path,tint)
}

private fun DrawScope.ripples(seed: Int, color: Color, glint: Boolean) {
    val path = Path()
    for (i in 0..122) {
        val j=i+seed
        val depth=(j*127+j*j*11)%997 / 997f
        val y=334f+depth*(if (glint) 104 else 165)
        val f=(j*j*47+j*353)%991 / 991f
        val x=if (glint) 88f+(f-0.5f)*(20+depth*98) else f*320
        val d=(2+(i*31)%19)*(0.28f+depth)
        path.moveTo(x,y)
        path.lineTo(x+d*0.46f,y-depth)
        path.lineTo(x+d,y)
        path.lineTo(x+d*0.61f,y+depth+0.45f)
        path.close()
    }
    drawPath(path,color)
}

private fun DrawScope.sailboat() {
    drawLine(Ink,Offset(214f,285f),Offset(214f,350f),1.2f)
    land(Rust,214f,284f,201f,287f,214f,289f)
    land(Gilt,212f,291f,186f,343f,212f,340f)
    land(Paper,212f,291f,197f,341f,212f,340f)
    drawPath(Path().apply {
        moveTo(216f,296f)
        quadraticTo(233f,318f,236f,344f)
        lineTo(216f,340f)
        close()
    },Color(0xFFFFF1C8))
    land(Ink,183f,346f,242f,346f,233f,353f,193f,353f)
    drawLine(Paper,Offset(176f,354f),Offset(249f,354f))
    drawLine(Paper.copy(alpha=.65f),Offset(197f,358f),Offset(226f,358f))
}

private fun DrawScope.skyAndSea() {
    drawRect(Brush.verticalGradient(listOf(Color(0xFF103B60),Color(0xFF24719A),Color(0xFF8EC8D6),
        Color(0xFFFFE5AF)),endY=336f), size=Size(320f,500f))
    drawCircle(Color(0xFFFFF3CB),23f,Offset(88f,293f))
    cloud(true,202f,1.09f,Paper.copy(alpha=.90f))
    cloud(true,209f,1.08f,Color(0xFFAACFD5))
    cloud(false,231f,.89f,Paper.copy(alpha=.88f))
    cloud(false,236f,.84f,Color(0xFFD4E1D9))
    cloud(true,267f,.65f,Paper.copy(alpha=.65f))
    for ((x,y,s) in listOf(Triple(206f,189f,7f),Triple(224f,181f,5f),Triple(244f,153f,8f),
        Triple(240f,167f,4f),Triple(266f,159f,3f))) {
        val bird=Path().apply {
            moveTo(x-s,y-s*.45f)
            quadraticTo(x-s*.25f,y-s*.5f,x,y)
            quadraticTo(x+s*.3f,y-s*.8f,x+s,y-s*.75f)
        }
        drawPath(bird,Paper,style=Stroke(1.1f))
    }
    land(Color(0xFF7CA4AC),150f,334f,197f,326f,232f,313f,245f,315f,284f,296f,320f,288f,320f,335f)
    land(Color(0xFF4B7D8E),211f,334f,255f,323f,264f,316f,278f,318f,320f,301f,320f,336f)
    drawRect(Brush.verticalGradient(listOf(Color(0xFF56A3AE),Color(0xFF17667F),Color(0xFF08273F)),
        startY=332f,endY=500f),Offset(0f,332f),Size(320f,168f))
    ripples(23,Color(0x798FDEDD),false)
    ripples(506,Color(0x800A3E59),false)
    ripples(56,Color(0xDDFFF3C7),true)
    sailboat()
}

// Cover lettering is part of the illustration. The outer button provides the spoken label.
@Composable
internal fun HardcoverArt(modifier: Modifier) {
    Canvas(modifier) {
        scale(size.width/320f,size.height/500f,Offset.Zero) {
            skyAndSea()
            drawRect(Gilt, Offset(22f,12f), Size(286f,476f),style=Stroke(1.1f))
            drawRect(Gilt.copy(alpha=.68f),Offset(26f,16f),Size(278f,468f),style=Stroke(.6f))
            drawRect(Brush.horizontalGradient(listOf(Ink,Color(0x508ABCD3),Color(0xBF10334B),
                Color(0xFA0A2A3D),Color(0x48FFFFFF),Color.Transparent),endX=22f),size=Size(22f,500f))
            for (y in listOf(46f,50f,448f,452f)) drawLine(Gilt,Offset(0f,y),Offset(12f,y),1.2f)
            val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textAlign=Paint.Align.CENTER
                typeface=Typeface.SERIF
                textSize=52f
                color=Color(0xFFFFEBC1).toArgb()
                setShadowLayer(2f,0f,1.5f,Ink.toArgb())
            }
            drawIntoCanvas {
                it.nativeCanvas.drawText("简",165f,116f,paint)
                it.nativeCanvas.drawText("章",165f,179f,paint)
            }
            drawRect(Rust,Offset(149f,198f),Size(32f,21f))
            drawRect(Gilt,Offset(151f,200f),Size(28f,17f),style=Stroke(.6f))
            paint.clearShadowLayer()
            paint.textSize=11f
            paint.color=Paper.toArgb()
            drawIntoCanvas {
                it.nativeCanvas.drawText("日记",165f,212f,paint)
                paint.textSize=13f
                it.nativeCanvas.drawText("把日子，慢慢收成一本书。",165f,452f,paint)
            }
        }
    }
}

@Composable
fun Plate(code: Int, modifier: Modifier=Modifier) = Landscape(code,modifier)

// Synthetic account artwork only; server image failures never show a substitute.
@Composable
fun Landscape(code: Int, modifier: Modifier) {
    val i = Math.floorMod(code,6)
    val a=listOf(0xFF347A9D,0xFFAB4F41,0xFF266854,0xFF6A7B89,0xFF497189,0xFF102842)[i]
    val b=listOf(0xFFFFEAC1,0xFFFFCE8B,0xFFFFF0C2,0xFFEAECE5,0xFFBFE5E9,0xFF91ACBB)[i]
    Canvas(modifier) {
        val w=size.width
        val h=size.height
        val horizon=h*if (i==2) .8f else .64f
        val sun=w*if (i%2==0) .27f else .71f
        drawRect(Brush.verticalGradient(listOf(Color(a),Color(b)),endY=horizon))
        drawCircle(Paper.copy(alpha=.9f),minOf(w,h)*.105f,Offset(sun,h*.37f))
        val ridge=Path().apply {
            moveTo(0f,horizon)
            for (n in 0..16) {
                val t=n/16f
                lineTo(w*t,horizon-h*(abs(t-.4f)*.51f+(n*17+i*5)%13/160f))
            }
            lineTo(w,horizon)
            close()
        }
        drawPath(ridge,Ink.copy(alpha=.47f))
        drawRect(Brush.verticalGradient(listOf(Color(a),Ink),startY=horizon,endY=h),
            Offset(0f,horizon),Size(w,h-horizon))
        repeat(24) { n ->
            val y=horizon+(h-horizon)*(n/26f)
            val x=sun+((n*29)%43-23)*w/300f
            drawLine(Gilt.copy(alpha=.68f),Offset(x,y),Offset(x+((n*7)%14+4)*w/300f,y),1.3f)
        }
        if (i==0 || i==4) {
            val s=minOf(w/160f,h/195f)
            translate(.7f*w-212f*s,.68f*h-353f*s) { scale(s,s,Offset.Zero) { sailboat() } }
        }
    }
}
