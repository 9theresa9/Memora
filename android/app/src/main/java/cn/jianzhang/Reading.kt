@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package cn.jianzhang

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.zIndex
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

@Composable
fun Reading(j:Journal,p:Place) {
    val record=j.db.find(p.id)
    when (p.name) {
        "cover" -> Cover(j)
        "photo" -> if (record!=null) PhotoReader(j,p,record) else MissingPage(j)
        else -> Box(Modifier.fillMaxSize(),contentAlignment=Alignment.TopCenter) {
            val max=if (p.name=="entries") 880.dp else 680.dp
            Column(Modifier.widthIn(max=max).fillMaxSize()) {
                if (p.name!="timeline") {
                    Row(Modifier.fillMaxWidth().padding(horizontal=8.dp),verticalAlignment=Alignment.CenterVertically) {
                        TextButton(onClick={j.back()}) {
                            Text(when(p.name) { "home" -> "合上书"; "login" -> "返回封面"; else -> "返回" })
                        }
                        if (p.name=="home") {
                            Text((if (j.sample) "体验账号 · " else "已连接 · ")+j.owner,
                                Modifier.weight(1f),color=Muted,fontSize=13.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                            TextButton(onClick={j.go(Place("settings"))}) { Text("整理") }
                        }
                    }
                    Hairline()
                }
                when (p.name) {
                    "login" -> Login(j)
                    "home" -> Contents(j)
                    "timeline" -> Timeline(j,p)
                    "dates" -> Dates(j)
                    "filters" -> Search(j)
                    "entries" -> Collection(j,p)
                    "review" -> Yearbook(j,p)
                    "entry","stage","fragment" -> if (record!=null) Details(j,record) else MissingPage(j,false)
                    else -> MissingPage(j,false)
                }
            }
        }
    }
}

@Composable
private fun Hairline() = HorizontalDivider(color=Brass.copy(alpha=.23f))

@Composable
private fun MissingPage(j:Journal,back:Boolean=true) {
    Column(Modifier.padding(20.dp)) {
        Caption("暂时无法读取这一页。")
        if (back) TextButton(onClick={j.back()}) {Text("返回")}
    }
}

@Composable
private fun Cover(j:Journal) {
    val opening=remember { Animatable(0f) }
    val scope=rememberCoroutineScope()
    BoxWithConstraints(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Paper,Color(0xFFEBDFCC)))),
        contentAlignment=Alignment.Center) {
        val width=minOf(maxWidth*.83f,maxHeight*.55f,374.dp)
        val height=width*1.55f
        val shape=RoundedCornerShape(5.dp)
        Box(Modifier.size(width,height).offset(y=(-12).dp)) {
            Box(Modifier.matchParentSize().offset(x=5.dp,y=10.dp).shadow(19.dp,shape)
                .background(Ink,shape))
            repeat(5) { n ->
                Box(Modifier.matchParentSize().offset(x=(5-n).dp,y=(9-n*2).dp)
                    .background(if (n%2==0) Gilt else Paper,shape))
            }
            Canvas(Modifier.align(Alignment.BottomEnd).offset(x=-width*.17f,y=width*.10f).size(width*.065f,width*.13f)) {
                drawPath(Path().apply {
                    lineTo(size.width,0f)
                    lineTo(size.width,size.height)
                    lineTo(size.width/2,size.height*.78f)
                    lineTo(0f,size.height)
                    close()
                },Rust)
            }
            Box(Modifier.matchParentSize()
                .clickable(role=Role.Button) {
                    if (!opening.isRunning && opening.value==0f) scope.launch {
                        opening.animateTo(1f, tween(460,easing=FastOutSlowInEasing))
                        if (j.screen.name=="cover") j.go(Place("login"))
                    }
                }.semantics {contentDescription="翻开简章"}) {
                HardcoverArt(Modifier.matchParentSize().graphicsLayer {
                    transformOrigin=TransformOrigin(0f,.5f)
                    cameraDistance=16f*density
                    rotationY=-88f*opening.value
                }.clip(shape))
            }
        }
        if (maxHeight>=490.dp) Text("轻 触 翻 开",Modifier.align(Alignment.BottomCenter).padding(bottom=12.dp),
            color=Brass,fontSize=14.sp)
    }
}

@Composable
private fun Login(j:Journal) {
    var server by rememberSaveable { mutableStateOf(false) }
    var origin by remember {mutableStateOf("")}
    var user by remember {mutableStateOf("")}
    var secret by remember {mutableStateOf("")}
    val focus=LocalFocusManager.current
    ArchivePage {
        item {
            Landscape(0,Modifier.fillMaxWidth().aspectRatio(if (server) 3.3f else 2f).clip(RoundedCornerShape(10.dp)))
        }
        item { PageTitle("翻开你的书册") }
        if (server) {
            item { Caption("只连接你信任的简章 HTTPS 服务。") }
            item {
                OutlinedTextField(origin,{origin=it;secret=""},Modifier.fillMaxWidth(),
                    label={Text("HTTPS 服务地址")},singleLine=true,
                    keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Uri))
            }
            item {
                OutlinedTextField(user,{user=it;secret=""},Modifier.fillMaxWidth(),label={Text("账号")},singleLine=true)
            }
            item {
                OutlinedTextField(secret,{secret=it},Modifier.fillMaxWidth(),label={Text("密码")},singleLine=true,
                    keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password),
                    visualTransformation=PasswordVisualTransformation())
            }
            item {
                Button(onClick={focus.clearFocus(); j.login(origin.trim(),user.trim(),secret); secret=""},
                    enabled=!j.busy && origin.isNotBlank() && user.isNotBlank() && secret.isNotEmpty(),
                    modifier=Modifier.fillMaxWidth().heightIn(min=48.dp)) {Text("登录简章")}
                TextButton(onClick={secret="";user="";origin="";server=false}) {Text("切换到体验账号")}
            }
        } else {
            item { Caption("那些平凡的、闪光的日子，慢慢写下，好好记得。") }
            item {
                Button(onClick={j.demo()},modifier=Modifier.fillMaxWidth().heightIn(min=48.dp)) {
                    Text("以「海风」登录体验")
                }
            }
            item { OutlinedButton(onClick={j.demo("山岚")},modifier=Modifier.fillMaxWidth().heightIn(min=48.dp)) {
                Text("用空白账号「山岚」体验")
            } }
            item { Caption("体验账号只用合成数据，重启应用后清空，请勿输入私人内容。") }
            item { TextButton(onClick={server=true}) {Text("登录自己的简章服务器")} }
        }
    }
}

@Composable
private fun Contents(j:Journal) {
    val db=j.db
    var search by remember {mutableStateOf(false)}
    if (search) QuickFind(j) {search=false}
    val entries=remember(db) {db.entries}
    val counts=remember(entries) {entries.groupingBy {it.stage}.eachCount()}
    val recent=entries.firstOrNull {it.photos.isNotEmpty()}
    ArchivePage {
        item {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { PageTitle("我的人生书册") }
                TextButton(onClick={j.edit(Record("stage"))}) {Text("＋ 新章")}
            }
        }
        val memories=db.anniversaries.mapNotNull(db::find).filter{it.kind=="entry" && !it.deleted && it.precision=="DAY"}
        if(memories.isNotEmpty()) item {Section("往年今日")}
        items(memories){r->RecordLink(j,r)}
        if (recent!=null) item { PhotoLink(j,recent,0,"查看近照 · "+recent.label,2.7f) }
        item {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Section("目录")
                TextButton(onClick={search=true}) {Text("搜索")}
                Spacer(Modifier.weight(1f))
                TextButton(onClick={j.timeline("")}) {Text("全部时间轴")}
            }
        }
        if (db.stages.isEmpty()) item { Caption("还没有章节。可以先写一段经历，想好名字再归入章节。") }
        itemsIndexed(db.stages,key={_,s->"chapter-"+s.id}) { index,s ->
            Column {
                Row(Modifier.fillMaxWidth().clickable(role=Role.Button) {j.timeline(s.id)}
                    .heightIn(min=60.dp).padding(bottom=12.dp),verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.spacedBy(16.dp)) {
                    Text((index+1).toString().padStart(2,'0'),fontSize=23.sp,color=Brass)
                    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                        Text(s.title,fontSize=20.sp,lineHeight=28.sp,color=Ink)
                        Caption(s.years+"  ·  ${counts[s.id] ?: 0} 段经历")
                    }
                    Text("›",color=Brass,fontSize=23.sp)
                }
                Hairline()
            }
        }
        item { Button(onClick={j.edit(Record("entry"))},modifier=Modifier.fillMaxWidth().heightIn(min=48.dp)) {
            Text("写一页")
        } }
        item { LineLink("经历与相册","搜索、珍藏与所有书页") {j.go(Place("entries"))} }
        item { LineLink("年度回望","沿着时间，翻阅这一年") {j.review()} }
        if (entries.isNotEmpty()) item {Section("最近的书页")}
        items(entries.take(3)) {r -> RecordLink(j,r)}
        val latest=db.find(db.latest)
        if (latest!=null && !latest.deleted && latest.notes.isNotEmpty()) {
            item { Section("后来，再读这一页") }
            item { LineLink(latest.notes.first().text,latest.label) {j.show(latest)} }
        }
        item { Hairline(); Spacer(Modifier.height(16.dp)); Section("书末") }
        item { LineLink("片段箱","先收好一个念头") {j.go(Place("fragments"))} }
        item { LineLink("人生专题","跨章节编排经历") {j.go(Place("topics"))} }
        item { LineLink("当时与现在","对照感受与后来写下的感悟") {j.query="";j.go(Place("compare"))} }
        item { LineLink("文字草稿","恢复或丢弃暂存的文字") {j.go(Place("drafts"))} }
        item { LineLink("整理与备份","回收站、会话与导出") {j.go(Place("settings"))} }
    }
}

@Composable
private fun Section(title:String) {
    Text(title,Modifier.semantics {heading()},fontSize=19.sp,lineHeight=28.sp,color=Brass)
}

@Composable
private fun PhotoLink(j:Journal,r:Record,index:Int,label:String,ratio:Float=1.65f) {
    Picture(j,r.kind,r.photos[index],false,Modifier.fillMaxWidth().aspectRatio(ratio)
        .clip(RoundedCornerShape(9.dp)).clickable(role=Role.Button) {j.openPhoto(r,index)}
        .semantics {contentDescription=label})
}

@Composable
private fun RecordLink(j:Journal,r:Record) {
    LineLink(r.label,(if (r.star) "★  " else "")+r.whenText+"   ·   "+r.genre) {j.show(r)}
}

@Composable
private fun Favorite(j:Journal,r:Record) {
    TextButton(onClick={j.star(r)},modifier=Modifier.semantics {selected=r.star}) {
        Text(if (r.star) "取消珍藏" else "珍藏",color=if (r.star) Brass else Ink)
    }
}

@Composable
private fun Prose(body:String) {
    SelectionContainer {
        Text(body,color=Ink,fontSize=18.sp,lineHeight=32.sp,fontFamily=FontFamily.Serif)
    }
}

// Bound paragraph layout even for the longest legal entry and a large accessibility font.
private fun LazyListScope.paragraphs(body:String) {
    if (body.isEmpty()) return
    val blocks=mutableListOf<String>()
    var start=0
    while (start<body.length) {
        var end=minOf(start+900,body.length)
        if (end<body.length) {
            val line=body.lastIndexOf('\n',end-1)
            if (line>=start+400) end=line+1
            else if (body[end-1].isHighSurrogate()) end--
        }
        blocks.add(body.substring(start,end))
        start=end
    }
    items(blocks) { Prose(it) }
}

@Composable
private fun Details(j:Journal,r:Record) {
    val entry=r.kind=="entry"
    val chapter=r.kind=="stage"
    val parent=j.db.find(r.stage)
    ArchivePage {
        item {Caption(if (chapter) r.years else if(entry) r.whenText+"   ·   "+r.genre else "片段   /   "+r.whenText)}
        if (entry || chapter) item {PageTitle(r.label)}
        if (entry && parent!=null) item { LineLink(parent.label) {j.show(parent)} }
        paragraphs(r.body)
        if (r.feelings.isNotBlank()) {
            item {Section("当时的感受")}
            paragraphs(r.feelings)
        }
        val meta=listOf(r.place,r.mood,r.tags).filter {it.isNotBlank()}.joinToString("   ·   ")
        if (meta.isNotEmpty()) item {Caption(meta)}
        if (r.deleted) {
            item { Caption("已在回收站，恢复后可查看照片。") }
            item { Button(onClick={j.request("restore",r)}) {Text(if (entry) "恢复经历" else "恢复片段")} }
        } else {
            if (r.converted.isBlank()) {
                item {
                    FlowRow(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                        TextButton(onClick={j.edit(r)}) {
                            Text(if(chapter) "整理这一章" else if(entry) "编辑经历" else "编辑片段")
                        }
                        when {
                            chapter -> TextButton(onClick={j.edit(Record("entry",stage=r.id))}) {Text("写一页")}
                            entry -> Favorite(j,r)
                            else -> TextButton(onClick={j.edit(Record("convert",id=r.id,body=r.body,version=r.version))}) {
                                Text("整理为经历")
                            }
                        }
                    }
                }
            } else {
                val target=j.db.find(r.converted)
                item {
                    if (target==null || target.deleted) Caption("已整理，关联经历暂不可用。")
                    else LineLink("已整理 · "+target.label) {j.show(target)}
                }
            }
            if (r.photos.isNotEmpty()) item {Section("记忆里的画面")}
            itemsIndexed(r.photos,key={_,id->"photo-$id"}) {i,_ ->
                val label="查看照片 ${i+1} / ${r.photos.size}"
                Column(Modifier.fillMaxWidth().clickable(role=Role.Button) {j.openPhoto(r,i)}) {
                    Picture(j,r.kind,r.photos[i],false,Modifier.fillMaxWidth().aspectRatio(1.65f).clip(RoundedCornerShape(8.dp)))
                    Text(label,Modifier.padding(vertical=8.dp),color=Muted,fontSize=14.sp)
                }
            }
            if (r.converted.isBlank() && r.removed.isNotEmpty()) {
                item {Section("已移除的照片")}
                itemsIndexed(r.removed) {i,key ->
                    TextButton(onClick={
                        if (r.photos.size>=6) j.message("请先移除一张照片。")
                        else j.request("restorePhoto",r,key)
                    }) {Text("恢复照片 ${i+1}")}
                }
            }
            if (entry || chapter) {
                item { Section("后来，再读这一页") }
                r.notes.forEach {note ->
                    item {Caption(note.date)}
                    paragraphs(note.text)
                }
                item {TextButton(onClick={j.edit(Record("note",id=r.id))}) {Text("补写感悟")}}
                if (entry) item { LineLink("当时与现在","对照感受与后来写下的感悟") {
                    j.query="";j.go(Place("compare",r.id))
                } }
            }
            if (chapter) {
                item {Section("本章经历")}
                items(j.db.entries.filter{it.stage==r.id}) { RecordLink(j,it) }
            } else item { TextButton(onClick={j.request("trash",r)}) {Text("移入回收站",color=Rust)} }
        }
    }
}

@Composable
private fun QuickFind(j:Journal,onClose:()->Unit) {
    var text by remember { mutableStateOf("") }
    val q=text.trim()
    val actions=listOf<Pair<String,()->Unit>>(
        "写一页" to {j.edit(Record("entry"))}, "开启新章节" to {j.edit(Record("stage"))},
        "全部时间轴" to {j.timeline("")}, "经历与相册" to {j.go(Place("entries"))},
        "年度回望" to {j.review()}, "片段箱" to {j.go(Place("fragments"))},
        "人生专题" to {j.go(Place("topics"))}, "当时与现在" to {j.query="";j.go(Place("compare"))},
        "文字草稿" to {j.go(Place("drafts"))}, "整理与备份" to {j.go(Place("settings"))},
        "回收站" to {j.go(Place("entries",trash=true))}
    )
    val fragments=remember(j.db,q) {
        if (q.isBlank()) emptyList() else j.db.rows("fragment").filter {it.matches(q)}.take(5)
    }
    AlertDialog(onDismissRequest=onClose,title={Text("搜索与快速跳转")},text={
        Column {
            OutlinedTextField(text,{text=it},Modifier.fillMaxWidth(),singleLine=true,label={Text("查找经历、片段或功能")})
            LazyColumn(Modifier.heightIn(max=320.dp)) {
                if (q.isNotEmpty()) item {
                    LineLink("搜索经历「$q」") {onClose(); j.go(Place("entries",filters=Filters(q=q)))}
                }
                items(actions.filter {it.first.contains(q)}) { (label,go) ->
                    LineLink(label) { onClose();go() }
                }
                items(fragments) { r -> LineLink(r.label,"片段 · "+r.whenText) {onClose();j.show(r)} }
            }
        }
    },confirmButton={ TextButton(onClick=onClose) {Text("关闭")} })
}

private fun selectedEntries(j:Journal,p:Place): List<Record> {
    val all=if (p.trash) j.db.rows("entry",true).sortedByDescending {it.canonical} else j.db.entries
    return all.filter(p.filters::accepts)
}

@Composable
private fun Timeline(j:Journal,p:Place) {
    val list=remember(j.db,p.filters) {selectedEntries(j,p)}
    val chapter=j.db.find(p.id)
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),verticalAlignment=Alignment.CenterVertically) {
            TextButton(onClick={j.back()}) {Text("返回")}
            TextButton(onClick={j.go(Place("dates"))}) {Text("时间目录")}
            if (chapter!=null) TextButton(onClick={j.show(chapter)}) {Text("本章简介与感悟")}
            TextButton(onClick={j.beginFilter()}) {Text("筛选")}
        }
        if (list.isEmpty()) {
            ArchivePage {
                item { Caption("这里还没有符合条件的经历。") }
                item { Button(onClick={j.edit(Record("entry",stage=p.id))}) {Text("写一页")} }
                item { TextButton(onClick={j.update(p.copy(filters=Filters(stage=p.id),index=0))}) {Text("清空筛选")} }
            }
        } else {
            val pager=rememberPagerState(initialPage=p.index.coerceIn(list.indices)) {list.size}
            val scope=rememberCoroutineScope()
            val current by rememberUpdatedState(p)
            LaunchedEffect(pager,p.filters,list.size) {
                // A date selection takes precedence over restored pager state.
                pager.scrollToPage(current.index.coerceIn(list.indices))
                snapshotFlow { pager.settledPage }.collect { i ->
                    if (j.screen==current && current.index!=i) j.update(current.copy(index=i))
                }
            }
            val index=pager.currentPage.coerceIn(list.indices)
            val record=list[index]
            HorizontalPager(state=pager,modifier=Modifier.fillMaxWidth().weight(1f).padding(horizontal=12.dp).testTag("folioPager"),
                key={list[it].id}) { i ->
                val r=list[i]
                val shape=RoundedCornerShape(topStart=3.dp,bottomStart=3.dp,topEnd=11.dp,bottomEnd=11.dp)
                Box(Modifier.fillMaxSize().zIndex(-i.toFloat()).graphicsLayer {
                    // Cancel the built-in slide so the front leaf rotates over the stationary next sheet.
                    val travel=pager.currentPage-i+pager.currentPageOffsetFraction
                    translationX=travel*size.width
                    transformOrigin=TransformOrigin(0f,.5f)
                    cameraDistance=18f*density
                    rotationY=-89.9f*travel.coerceIn(0f,1f)
                    alpha=if (travel>=1f) 0f else 1f
                }.shadow(4.dp,shape).background(Paper,shape)
                    .border(1.dp,Brass.copy(alpha=.38f),shape).padding(5.dp)
                    .background(Brush.horizontalGradient(listOf(Color(0x27AE803C),Color.Transparent),endX=42f))) {
                    LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(18.dp),
                        verticalArrangement=Arrangement.spacedBy(16.dp)) {
                        item { Caption((j.db.find(r.stage)?.title ?: "未归章")+"   /   "+r.whenText) }
                        item { PageTitle(r.label) }
                        if (r.photos.isNotEmpty()) item {PhotoLink(j,r,0,"打开照片 · "+r.label,2.25f)}
                        paragraphs(r.body)
                        if (r.feelings.isNotEmpty()) {
                            item {Section("那时的感受")}
                            paragraphs(r.feelings)
                        }
                        r.notes.firstOrNull()?.let { note ->
                            item {Section("后来，重新读懂")}
                            paragraphs(note.text)
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal=16.dp),verticalAlignment=Alignment.CenterVertically) {
                Favorite(j,record)
                Spacer(Modifier.weight(1f))
                TextButton(onClick={j.show(record)}) {Text("读完整这一页")}
            }
            Hairline()
            Row(Modifier.fillMaxWidth().padding(horizontal=8.dp),verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.SpaceBetween) {
                if (index>0) TextButton(onClick={scope.launch {pager.animateScrollToPage(index-1)}}) {Text("上一页")}
                else TextButton(onClick={j.back()}) {Text("目录")}
                Text("${index+1} / ${list.size}",color=Muted,modifier=Modifier.semantics {liveRegion=LiveRegionMode.Polite})
                if (index<list.lastIndex) TextButton(onClick={scope.launch {pager.animateScrollToPage(index+1)}}) {Text("下一页")}
                else TextButton(onClick={j.edit(Record("entry",stage=p.id))}) {Text("写一页")}
            }
        }
    }
}

@Composable
private fun Dates(j:Journal) {
    val target=j.stack.lastOrNull() ?: return
    val list=remember(j.db,target.filters) {selectedEntries(j,target)}
    ArchivePage {
        item {PageTitle("时间目录")}
        itemsIndexed(list,key={_,r->r.id}) { i,r ->
            LineLink(r.label, r.whenText+if(i==target.index) "   ·   正在阅读" else "") {j.chooseDate(i)}
        }
    }
}

@Composable
private fun Search(j:Journal) {
    val filter=j.filter
    var suggestions by remember(filter,j.accountKey,j.db) {mutableStateOf(emptyList<Record>())}
    LaunchedEffect(filter,j.accountKey,j.db){
        if(j.stack.lastOrNull()?.trash!=true && filter.validDay && (filter.q.isNotBlank() || filter.day.isNotEmpty()))
            suggestions=j.suggest(filter)
    }
    ArchivePage {
        item { PageTitle("找一段记忆") }
        item { OutlinedTextField(filter.q,{j.filter=filter.copy(q=it)},Modifier.fillMaxWidth().testTag("searchTerm"),
            label={Text("标题、正文、感受、标签或地点")},singleLine=true) }
        item { OutlinedTextField(filter.day,{j.filter=filter.copy(day=it.trim())},Modifier.fillMaxWidth().testTag("searchDay"),
            label={Text("精确日期 YYYY-MM-DD")},singleLine=true,isError=!filter.validDay) }
        if(!filter.validDay) item {Caption("请填写有效的年月日，例如 2024-03-01。")}
        if(suggestions.isNotEmpty()) item {Caption("相关经历")}
        items(suggestions){r-> RecordLink(j,r)}
        item { OutlinedTextField(filter.year,{j.filter=filter.copy(year=it)},Modifier.fillMaxWidth(),
            label={Text("全部年份")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number),singleLine=true) }
        item {
            Caption("经历类别")
            FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                genres.forEachIndexed { i,category ->
                    FilterChip(selected=filter.category==category,onClick={
                        j.filter=filter.copy(category=if(filter.category==category) "" else category)
                    },label={Text(labels[i])})
                }
            }
        }
        item {Caption("人生章节")}
        item { FilterChip(selected=filter.stage.isEmpty(),onClick={j.filter=filter.copy(stage="")},label={Text("全部章节")}) }
        items(j.db.stages) { stage ->
            FilterChip(selected=filter.stage==stage.id,onClick={j.filter=filter.copy(stage=stage.id)},label={Text(stage.title)})
        }
        item { FilterChip(selected=filter.onlyStars,onClick={j.filter=filter.copy(onlyStars=!filter.onlyStars)},
            label={Text("只看珍藏")}) }
        item {
            Button(enabled=filter.validDay,onClick={j.applyFilter(filter.copy(q=filter.q.trim(),year=filter.year.trim()))},
                modifier=Modifier.fillMaxWidth().heightIn(min=48.dp)) {Text("查找")}
            TextButton(onClick={j.applyFilter(Filters())}) {Text("清除筛选")}
        }
    }
}

@Composable
private fun Collection(j:Journal,p:Place) {
    val list=remember(j.db,p.filters,p.trash) {selectedEntries(j,p)}
    val size=5
    val page=p.index.coerceIn(0,maxOf(0,(list.size-1)/size))
    val batch=list.drop(size*page).take(size)
    val state=rememberLazyListState()
    val scope=rememberCoroutineScope()
    fun jump(index:Int) {
        j.update(p.copy(index=index))
        scope.launch {state.scrollToItem(0)}
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val columns=if (maxWidth>=660.dp && p.album && !p.trash) 2 else 1
        LazyColumn(Modifier.fillMaxSize().testTag("archiveList"),state=state,verticalArrangement=Arrangement.spacedBy(16.dp),
            contentPadding=PaddingValues(start=20.dp,end=20.dp,top=16.dp,bottom=40.dp)) {
            item {
                PageTitle(if (p.trash) "回收站" else "经历与相册")
                FlowRow(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    if (!p.trash) {
                        FilterChip(selected=p.album,onClick={j.update(p.copy(album=true))},label={Text("相册")})
                        FilterChip(selected=!p.album,onClick={j.update(p.copy(album=false))},label={Text("列表")})
                    }
                    TextButton(onClick={j.beginFilter()}) {Text("查找与筛选")}
                    if (p.filters!=Filters()) TextButton(onClick={j.update(p.copy(filters=Filters(),index=0))}) {Text("清除筛选")}
                }
                Caption("共 ${list.size} 段   ·   第 ${page+1} 页")
            }
            if (list.isEmpty()) item { Caption(if (p.trash) "回收站是空的。" else "没有找到符合条件的经历。") }
            items(batch.chunked(columns),key={group->group.first().id}) {group ->
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(16.dp)) {
                    for (r in group) {
                        Column(Modifier.weight(1f).background(Paper,RoundedCornerShape(14.dp)).padding(12.dp)) {
                            AnimatedVisibility(p.album && !p.trash && r.photos.isNotEmpty(),
                                enter=fadeIn()+expandVertically(),exit=fadeOut()+shrinkVertically()) {
                                if (!r.deleted && r.photos.isNotEmpty()) PhotoLink(j,r,0,"浏览照片 · "+r.label)
                            }
                            RecordLink(j,r)
                            Text(j.db.previews[r.id] ?: r.body,fontSize=15.sp,lineHeight=24.sp,color=Muted,maxLines=3,overflow=TextOverflow.Ellipsis)
                            if (p.trash) TextButton(onClick={j.request("restore",r)}) {Text("恢复经历")}
                            else Row(verticalAlignment=Alignment.CenterVertically) {
                                Favorite(j,r)
                                Spacer(Modifier.weight(1f))
                                Caption("${r.photos.size} 张照片")
                            }
                        }
                    }
                    if (group.size<columns) Spacer(Modifier.weight(1f))
                }
            }
            item {
                Row(Modifier.fillMaxWidth()) {
                    if (page>0) TextButton(onClick={jump(page-1)}) {Text("上一页")}
                    Spacer(Modifier.weight(1f))
                    if ((page+1)*size<list.size) TextButton(onClick={jump(page+1)}) {Text("下一页")}
                }
            }
            if (!p.trash) item {Button(onClick={j.edit(Record("entry"))}) {Text("写一页")}}
        }
    }
}

@Composable
private fun Yearbook(j:Journal,p:Place) {
    val year=p.year.toIntOrNull() ?: return
    val list=remember(j.db,p.year) {j.db.entries.filter {it.year==p.year}}
    val lead=list.firstOrNull {it.star && it.photos.isNotEmpty()} ?: list.firstOrNull {it.photos.isNotEmpty()}
        ?: list.firstOrNull {it.star} ?: list.firstOrNull()
    val highlights=list.filter {it.star}.reversed()
    val ordinary=list.filterNot {it.star}.reversed()
    val chapters=list.map {it.stage}.filter {it.isNotEmpty()}.toSet().size
    ArchivePage {
        item {
            Section("年度回望")
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
                TextButton(onClick={j.changeYear(year-1)},enabled=year>1) {Text("上一年")}
                AnimatedContent(targetState=p.year,transitionSpec={
                    val direction=if (targetState>initialState) 1 else -1
                    (slideInVertically {it*direction}+fadeIn()) togetherWith
                        (slideOutVertically {-it*direction}+fadeOut())
                },label="回望年份") {value ->
                    Text(value,fontSize=32.sp,color=Ink,lineHeight=42.sp)
                }
                TextButton(onClick={j.changeYear(year+1)},enabled=year<9999) {Text("下一年")}
            }
            LazyRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                items(j.db.years,key={it}) { value ->
                    FilterChip(selected=value==p.year,onClick={value.toIntOrNull()?.let { j.changeYear(it) }},
                        label={Text(value+" 年")})
                }
            }
        }
        if (lead==null) {
            item { Caption("这一年还没有写下经历。") }
            item { Button(onClick={j.edit(Record("entry",date=p.year,precision="YEAR"))}) {Text("写下第一段经历")} }
        } else {
            item {
                Column(verticalArrangement=Arrangement.spacedBy(12.dp)) {
                    if (lead.photos.isNotEmpty()) PhotoLink(j,lead,0,"回望照片 · "+lead.label)
                    Caption(listOf(lead.whenText,lead.place,j.db.find(lead.stage)?.label.orEmpty())
                        .filter {it.isNotEmpty()}.joinToString("   ·   "))
                    val excerpt=lead.feelings.ifBlank {lead.notes.firstOrNull()?.text ?: lead.body}
                    Text("「"+excerpt.take(96)+(if (excerpt.length>96) "…" else "")+"」",
                        fontSize=21.sp,lineHeight=34.sp,color=Ink)
                    TextButton(onClick={j.show(lead)}) { Text("重读 · "+lead.label) }
                    Caption("${list.size} 段经历   ·   ${highlights.size} 次珍藏   ·   $chapters 章")
                    Caption(list.groupingBy {it.genre}.eachCount().entries.joinToString("  ·  ") {"${it.key} ${it.value}"})
                    TextButton(onClick={j.go(Place("entries",filters=Filters(year=p.year)))}) {Text("查看全部经历")}
                }
            }
            for ((title,records) in listOf("珍藏的那几页" to highlights,"日子之间" to ordinary)) {
                if (records.isNotEmpty()) item {Section(title)}
                items(records,key={r->"year-"+r.id}) { r ->
                    Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        RecordLink(j,r)
                        if (r.photos.isNotEmpty()) PhotoLink(j,r,0,"打开照片 · "+r.label,2.2f)
                        Text(r.body.take(600),fontSize=17.sp,lineHeight=29.sp,color=Ink,maxLines=8,overflow=TextOverflow.Ellipsis)
                        if (r.feelings.isNotBlank()) Caption("当时的感受 · "+r.feelings.take(120))
                        r.notes.firstOrNull()?.let { Caption("后来写下 · "+it.text.take(120)) }
                        Favorite(j,r)
                        Hairline()
                    }
                }
            }
            item { Section("收录索引") }
            items(list) { RecordLink(j,it) }
        }
    }
}
