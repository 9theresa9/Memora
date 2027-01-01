@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package cn.jianzhang

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun Organize(j: Journal, p: Place) {
    when (p.name) {
        "fragments" -> key(p.trash) { Inbox(j, p) }
        "topics" -> Topics(j)
        "topic" -> Topic(j, p)
        "compare" -> key(p.id) { Comparison(j, p) }
        "settings" -> Settings(j)
        "drafts" -> DraftList(j)
        "session" -> Sessions(j)
        "history", "events" -> key(p.index) { History(j, p) }
        "export" -> Export(j)
    }
}

@Composable
private fun ArchiveSection(text: String) {
    Text(text, color = Ink, fontSize = 19.sp, lineHeight = 28.sp, fontFamily = FontFamily.Serif)
}

@Composable
private fun Inbox(j: Journal, p: Place) {
    val list = j.db.rows("fragment", p.trash)
    ArchivePage {
        item { PageTitle(if (p.trash) "已回收片段" else "片段箱") }
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!p.trash) Button(onClick = { j.edit(Record("fragment")) }) { Text("记一个片段") }
                TextButton(onClick = { j.update(p.copy(trash = !p.trash)) }) {
                    Text(if (p.trash) "回到片段箱" else "片段回收站")
                }
            }
        }
        if (!p.trash && !j.sample) item {
            LineLink("核对片段正文","按内容去重计数，保留所有原文与照片"){j.checkFragments()}
        }
        if (list.isEmpty()) item { Caption(if (p.trash) "没有已回收的片段。" else "这里还没有片段。") }
        items(list, key = { it.id }) { record ->
            val status = if (record.converted.isBlank()) "待整理" else "已整理"
            val detail = listOfNotNull(record.whenText, status,
                if (record.photos.isNotEmpty()) "${record.photos.size} 张照片" else null)
            LineLink(record.label, detail.joinToString("  ·  ")) { j.show(record) }
        }
    }
}

@Composable
private fun Topics(j: Journal) {
    val topics = j.db.rows("topic")
    ArchivePage {
        item { PageTitle("人生专题") }
        item { Caption("把不同章节里的经历，收在同一个主题里。") }
        item { Button(onClick = { j.edit(Record("topic")) }) { Text("新建专题") } }
        if (topics.isEmpty()) item { Caption("还没有专题。") }
        items(topics, key = { it.id }) { topic ->
            LineLink(topic.label, "收录 ${topic.links.size} 段经历") { j.show(topic) }
        }
    }
}

@Composable
private fun Topic(j: Journal, p: Place) {
    val topic = j.db.find(p.id) ?: return Caption("这个专题暂不可用。")
    ArchivePage {
        item { PageTitle(topic.label) }
        if (topic.body.isNotBlank()) item { SelectionContainer { Text(topic.body, color = Ink, lineHeight = 28.sp) } }
        item { OutlinedButton(onClick = { j.edit(topic) }) { Text("整理专题") } }
        if (topic.links.isEmpty()) item { Caption("还没有收录经历。") }
        itemsIndexed(topic.links, key = { _, id -> id }) { index, id ->
            val source = j.db.find(id)?.takeUnless { it.deleted }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text((index + 1).toString().padStart(2, '0'), Modifier.padding(top = 11.dp), color = Brass)
                Column(Modifier.weight(1f)) {
                    if (source != null) {
                        LineLink(source.label, source.whenText) { j.show(source) }
                        Text(source.body.take(160), color = Muted, maxLines = 4, lineHeight = 24.sp)
                    } else {
                        Text("原经历暂不可用", color = Ink)
                        Caption("仍保留这个位置，恢复原经历后会重新显示。")
                    }
                }
            }
        }
    }
}

@Composable
private fun Comparison(j: Journal, p: Place) {
    val source = j.db.find(p.id)?.takeIf { it.kind == "entry" && !it.deleted }
    ArchivePage {
        item { PageTitle("当时与现在") }
        if (source == null) {
            item { ArchiveField("查找一段经历", j.query, "compareSearch", 200) { j.query = it } }
            val candidates = j.db.entries.filter { it.matches(j.query) }
            if (candidates.isEmpty()) item { Caption("没有找到符合条件的经历。") }
            items(candidates, key = { it.id }) { entry ->
                LineLink(entry.label, "${entry.whenText}  ·  ${entry.notes.size} 则感悟") {
                    j.update(p.copy(id = entry.id, note = 0))
                }
            }
        } else {
            item {
                ArchiveSection(source.label)
                TextButton(onClick = {
                    j.query = ""
                    j.update(p.copy(id = "", note = 0))
                }) { Text("换一段经历") }
            }
            item {
                Moment("当时  /  ${source.whenText}", source.feelings.ifBlank { "当时没有留下感受。" })
            }
            if (source.notes.isEmpty()) item { Caption("还没有后来写下的感悟。") }
            else {
                val selected = p.note.coerceIn(source.notes.indices)
                item { Caption("选择后来写下的感悟") }
                item {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        source.notes.forEachIndexed { index, note ->
                            FilterChip(selected == index, onClick = { j.update(p.copy(note = index)) },
                                label = { Text("感悟 ${index + 1}  ·  ${note.date}") })
                        }
                    }
                }
                item {
                    Crossfade(targetState = source.notes[selected], label = "感悟对照") { note ->
                        Moment("现在  /  ${note.date}", note.text)
                    }
                }
            }
            item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { j.edit(Record("note", id = source.id)) }) { Text("补写感悟") }
                    TextButton(onClick = { j.show(source) }) { Text("翻开原经历") }
                }
            }
        }
    }
}

@Composable
private fun Moment(caption: String, text: String) {
    Column(Modifier.fillMaxWidth().background(Paper, RoundedCornerShape(12.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(caption, fontSize = 14.sp, color = Brass)
        SelectionContainer { Text(text, color = Ink, lineHeight = 30.sp, fontSize = 18.sp) }
    }
}

private fun statusText(d: Draft): String = when {
    d.hadFiles -> "原提交含照片，请核对"
    d.uncertain -> "提交结果待核对"
    else -> when (d.status) {
        "NEW" -> "新记录"
        "CURRENT" -> "版本一致"
        "STALE" -> "原记录已有更新"
        "DELETED" -> "原记录已回收"
        "CONVERTED" -> "片段已整理"
        "SUBMITTED" -> "原提交已保存"
        else -> "原记录需要核对"
    }
}

@Composable
private fun DraftList(j: Journal) {
    var opened by remember(j.owner) { mutableStateOf("") }
    ArchivePage {
        item { PageTitle("文字草稿") }
        item {
            Caption(if (j.sample) "只保留本次体验的文字。" else "暂存的文字保留七天，照片需重新选择。")
            if (j.online) TextButton(onClick = { j.reload() }, enabled = !j.busy) { Text("刷新列表") }
        }
        if (j.db.drafts.isEmpty()) item { Caption("没有待恢复的文字。") }
        items(j.db.drafts, key = { it.id }) { d ->
            val r = d.record
            val title = r.title.ifBlank { r.body.take(28) }.ifBlank { "未命名${kindName(r.kind)}" }
            LineLink(title, "${kindName(r.kind)}  ·  ${statusText(d)}") {
                opened = if (opened == d.id) "" else d.id
            }
            if (opened == d.id) {
                Caption("第 ${d.revision} 版" + if (d.expires.isNotEmpty()) "  ·  ${d.expires} 到期" else "")
                DraftContents(j, d)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = { j.recover(d) }, enabled = !j.busy) { Text("查看并恢复") }
                    TextButton(onClick = { j.request("discard", key = d.id) }, enabled = !j.busy) {
                        Text("丢弃", color = Rust)
                    }
                }
            }
        }
    }
}

@Composable
internal fun DraftContents(j: Journal, d: Draft) {
    val text = remember(d, j.db) {
        val r = d.record
        listOfNotNull(
            r.title, r.body, r.feelings, r.date, r.place, r.mood, r.tags,
            j.db.find(r.stage)?.title,
            if (r.kind == "entry") r.genre + if (r.star) "  ·  已珍藏" else "" else null,
            r.links.joinToString("\n") { id -> j.db.find(id)?.takeUnless { it.deleted }?.label ?: "原经历暂不可用" }
        ).filter { it.isNotBlank() }.joinToString("\n\n").ifBlank { "没有填写文字。" }
    }
    BasicTextField(
        value = text, onValueChange = {}, readOnly = true, maxLines = 10,
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "草稿文字" }
            .background(Paper, RoundedCornerShape(10.dp)).padding(14.dp),
        textStyle = TextStyle(fontSize = 16.sp, lineHeight = 26.sp, color = Ink, fontFamily = FontFamily.Serif)
    )
}

@Composable
private fun Settings(j: Journal) {
    ArchivePage {
        item { PageTitle("整理与备份") }
        item { Caption("当前账号 · ${j.owner}" + if (j.sample) "（独立模拟）" else "（已连接 HTTPS）") }
        item { LineLink("回收站", "恢复经历、照片和感悟") { j.go(Place("entries", trash = true)) } }
        item { LineLink("片段回收站", "恢复片段和原照片") { j.go(Place("fragments", trash = true)) } }
        item { LineLink("文字草稿", "经历、片段与专题") { j.go(Place("drafts")) } }
        item { LineLink("登录会话", "管理当前服务进程中的会话") { j.go(Place("session")) } }
        item { LineLink("安全记录", "查看事件、结果与时间") { j.go(Place("events")) } }
        item {
            HorizontalDivider(color = Brass.copy(.28f))
            Spacer(Modifier.height(16.dp))
            ArchiveSection("个人导出与系统备份")
            Caption(j.db.backup)
            Caption("照片关联容量 · "+(j.db.photoBytes?.let{"$it 字节"} ?: "未知"))
            if(!j.sample) LineLink(if(j.dedicatedStar) "独立珍藏已开启" else "启用独立珍藏",
                "仅在确认服务支持后开启，本次登录有效"){ j.dedicatedStar=!j.dedicatedStar }
        }
        item {
            LineLink("个人内容导出", if (j.sample) "查看合成内容清单" else "保存文字与照片 ZIP") {
                j.go(Place("export"))
            }
        }
        item { LineLink("导出生成记录", "单独核对设备上的文件是否已保存") { j.go(Place("history")) } }
        if (j.online) item { TextButton(onClick = { j.reload() }, enabled = !j.busy) { Text("重新读取服务器") } }
        item {
            OutlinedButton(onClick = { j.request("logout") }, modifier = Modifier.fillMaxWidth(), enabled = !j.busy) {
                Text("退出登录", color = Rust)
            }
        }
    }
}

@Composable
private fun Sessions(j: Journal) {
    val all = j.db.sessions
    ArchivePage {
        item { PageTitle("登录会话") }
        item { Caption("只显示当前服务进程的活动会话。时间信息无法准确识别设备。") }
        items(all, key = { it.handle }) { session ->
            ArchiveSection(if (session.current) "当前会话" else "其他会话")
            Caption(session.detail)
            TextButton(onClick = { j.request("revoke", key = session.handle) }, enabled = !j.busy) {
                Text(if (session.current) "结束当前会话" else "结束此会话", color = Rust)
            }
        }
        if (all.any { !it.current }) item {
            OutlinedButton(onClick = { j.request("others") }, enabled = !j.busy) { Text("结束其他会话") }
        }
    }
}

@Composable
private fun History(j: Journal, p: Place) {
    val events = p.name == "events"
    val data = if (events) j.db.events else j.db.exports
    val last = maxOf(0, (data.size - 1) / 20)
    val index = p.index.coerceIn(0, last)
    ArchivePage {
        item { PageTitle(if (events) "安全记录" else "导出生成记录") }
        item {
            Caption(when {
                j.sample -> "只显示本次体验中的模拟记录。"
                events -> "最近 90 天内至多 1,000 条记录。"
                else -> "记录只表示服务器已生成 ZIP，请另外核对设备上的完整文件。"
            })
        }
        if (data.isEmpty()) item { Caption("还没有记录。") }
        items(data.drop(index * 20).take(20)) { line ->
            Text(line, color = Ink, lineHeight = 25.sp)
            HorizontalDivider(color = Brass.copy(.18f))
        }
        if (last > 0) item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = { j.update(p.copy(index = index - 1)) }, enabled = index > 0) { Text("上一页") }
                Caption("${index + 1} / ${last + 1}")
                TextButton(onClick = { j.update(p.copy(index = index + 1)) }, enabled = index < last) { Text("下一页") }
            }
        }
    }
}

@Composable
private fun Export(j: Journal) {
    ArchivePage {
        item { PageTitle("个人内容导出") }
        item {
            Caption(if (j.sample) "体验账号生成模拟清单，只在本页查看。"
                else "ZIP 包含私人文字、回收内容与原片，可能带有拍摄位置。请保存到可信位置。导出不含凭据，无法用于整站恢复。")
        }
        item {
            Button(onClick = { j.request("export") }, enabled = !j.busy && !j.writeLocked,
                modifier = Modifier.fillMaxWidth()) {
                Text(if (j.sample) "生成模拟清单" else "导出个人 ZIP")
            }
        }
        item { LineLink("查看生成记录", "文件保存状态需单独确认") { j.go(Place("history")) } }
        if (j.sample && j.report.isNotEmpty()) {
            items(j.report.lines()) { line -> Text(line, color = Ink, lineHeight = 24.sp) }
        }
    }
}
