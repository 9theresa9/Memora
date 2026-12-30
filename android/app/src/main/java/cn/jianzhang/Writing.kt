@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package cn.jianzhang

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val paperText = TextStyle(
    color = Ink, fontSize = 18.sp, fontFamily = FontFamily.Serif, lineHeight = 31.sp
)

internal fun kindName(kind: String) = when (kind) {
    "topic" -> "专题"
    "stage" -> "章节"
    "fragment" -> "片段"
    "note" -> "感悟"
    else -> "经历"
}

private fun Record.editorTitle() = when (kind) {
    "note" -> "补写感悟"
    "convert" -> "整理为经历"
    else -> (if (id.isBlank()) "新建" else "编辑") + kindName(kind)
}

@Composable
fun Writing(j: Journal, p: Place) {
    val editing = p.name == "edit"
    val draft = j.form
    val record = draft.record
    val locked = j.needsCheck || draft.uncertain || draft.hadFiles
    val canSave = !j.busy && !j.picking && !j.storingDraft && !j.writeLocked
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 680.dp).fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = { j.back() }, enabled = !j.busy && !j.picking) { Text("返回") }
                Spacer(Modifier.weight(1f))
                if (editing && !locked) {
                    if (j.storingDraft || j.picking) {
                        Text(if (j.picking) "读取照片…" else "暂存中…", color = Muted)
                    }
                    TextButton(onClick = { j.submit() }, enabled = canSave) {
                        Text(if (record.kind == "convert") "确认整理" else "保存")
                    }
                }
            }
            HorizontalDivider(color = Brass.copy(alpha = .24f))
            if (editing) {
                if (locked) CheckAttempt(j, draft) else Editor(j, draft, canSave)
            } else {
                Organize(j, p)
            }
        }
    }
}

@Composable
internal fun ArchivePage(content: LazyListScope.() -> Unit) {
    LazyColumn(
        Modifier.fillMaxSize().testTag("archiveList"),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 44.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        content = content
    )
}

@Composable
internal fun ArchiveField(
    label: String, value: String, tag: String, limit: Int,
    numeric: Boolean = false, update: (String) -> Unit
) {
    OutlinedTextField(
        value, onValueChange = { next ->
            if (next.length <= limit && (!numeric || next.all { it in '0'..'9' })) update(next)
        },
        modifier = Modifier.fillMaxWidth().testTag(tag),
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = if (numeric) KeyboardType.Number else KeyboardType.Text),
        shape = RoundedCornerShape(12.dp)
    )
}

@Composable
private fun LetterField(
    label: String, value: String, limit: Int, lines: Int = 4,
    tag: String = "body", update: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), color = Ink)
            Caption("${value.length} / $limit")
        }
        BasicTextField(
            value = value,
            onValueChange = { if (it.length <= limit) update(it) },
            modifier = Modifier.fillMaxWidth().testTag(tag).semantics { contentDescription = label }
                .background(Paper, RoundedCornerShape(8.dp))
                .drawBehind {
                    val x = 12.dp.toPx()
                    drawLine(Rust.copy(.35f), Offset(x, 0f), Offset(x, size.height), 1.dp.toPx())
                    val leading = paperText.lineHeight.toPx()
                    var y = 12.dp.toPx() + leading
                    while (y < size.height) {
                        drawLine(Brass.copy(.16f), Offset(0f, y), Offset(size.width, y))
                        y += leading
                    }
                }.padding(start = 21.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
            minLines = lines,
            maxLines = 16,
            textStyle = paperText,
            cursorBrush = SolidColor(Ink)
        )
    }
}

@Composable
private fun Editor(j: Journal, d: Draft, canSave: Boolean) {
    val r = d.record
    val draftable = r.kind in listOf("entry", "fragment", "topic")
    val pick = if (j.online && r.kind in listOf("entry", "fragment")) rememberPhotoImport(j, d) else null
    val showWarning = remember(d.id, j.pending.isEmpty()) { mutableStateOf(false) }
    ArchivePage {
        item { PageTitle(r.editorTitle()) }
        when (r.kind) {
            "stage" -> {
                item { ArchiveField("章节名称（必填）", r.title, "title", 80) { j.setRecord(r.copy(title = it)) } }
                item { ArchiveField("开始年份", r.start, "start", 4, true) { j.setRecord(r.copy(start = it)) } }
                item {
                    FilterChip(selected = r.ongoing, onClick = { j.setRecord(r.copy(ongoing = !r.ongoing)) },
                        label = { Text("这一章还在继续") })
                }
                if (!r.ongoing) item {
                    ArchiveField("结束年份", r.end, "end", 4, true) { j.setRecord(r.copy(end = it)) }
                }
                item { LetterField("这一章的简介", r.body, 10000, 6) { j.setRecord(r.copy(body = it)) } }
            }
            "topic" -> {
                item { ArchiveField("专题名称（必填）", r.title, "title", 120) { j.setRecord(r.copy(title = it)) } }
                item { LetterField("专题说明", r.body, 10000) { j.setRecord(r.copy(body = it)) } }
                arrangeTopic(j, r)
            }
            "note" -> {
                item { Caption((j.db.find(r.id)?.label ?: "") + "  ·  感悟只会追加，原文保持不变。") }
                item { LetterField("后来写下的感悟", r.body, 50000, 8) { j.setRecord(r.copy(body = it)) } }
            }
            else -> {
                if (r.kind != "fragment") item {
                    ArchiveField("经历标题（可留空）", r.title, "title", 120) { j.setRecord(r.copy(title = it)) }
                }
                if (r.kind == "convert") {
                    item {
                        val source = j.db.find(r.id)
                        Text(source?.body ?: r.body, style = paperText)
                        Caption("沿用片段的日期和 ${source?.photos?.size ?: 0} 张照片。整理后保留原片段。")
                    }
                } else item {
                    val fragment = r.kind == "fragment"
                    LetterField(if (fragment) "片段正文（必填）" else "发生的事（必填）",
                        r.body, if (fragment) 10000 else 100000, if (fragment) 5 else 8) {
                        j.setRecord(r.copy(body = it))
                    }
                }
                if (r.kind != "fragment") item {
                    LetterField("当时的感受", r.feelings, 30000, 4, "feelings") { j.setRecord(r.copy(feelings = it)) }
                }
                if (r.kind != "convert") {
                    item { DateControls(j, r) }
                    item { Attachments(j, d, pick) }
                }
                if (r.kind != "fragment") item { StageChoice(j, r) }
                if (r.kind == "entry") {
                    item {
                        Caption("经历类别")
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            genres.forEachIndexed { index, genre ->
                                FilterChip(selected = genre == r.category,
                                    onClick = { j.setRecord(r.copy(category = genre)) },
                                    label = { Text(labels[index]) })
                            }
                        }
                    }
                    item { ArchiveField("地点", r.place, "place", 160) { j.setRecord(r.copy(place = it)) } }
                    item { ArchiveField("心情", r.mood, "mood", 60) { j.setRecord(r.copy(mood = it)) } }
                    item { ArchiveField("标签", r.tags, "tags", 300) { j.setRecord(r.copy(tags = it)) } }
                    item {
                        FilterChip(selected = r.star, onClick = { j.setRecord(r.copy(star = !r.star)) },
                            label = { Text("珍藏这个时刻") })
                    }
                }
            }
        }
        if (r.issue.isNotEmpty()) item { Text(r.issue, color = Rust) }
        if (draftable) {
            item {
                Caption(when {
                    j.sample -> "仅暂存本次体验的文字，照片不会写入草稿。"
                    d.revision > 0 -> "已有文字草稿 · 第 ${d.revision} 版。暂存保留七天，不含照片。"
                    else -> "编辑后自动暂存文字七天，照片只保留在本页。"
                })
                OutlinedButton(
                    onClick = { if (j.pending.isEmpty()) j.saveDraft() else showWarning.value = true },
                    enabled = canSave, modifier = Modifier.fillMaxWidth()
                ) { Text("暂存文字并返回") }
            }
        }
        item { TextButton(onClick = { j.back() }, enabled = !j.busy && !j.picking) { Text("取消") } }
    }
    if (showWarning.value) {
        AlertDialog(
            onDismissRequest = { showWarning.value = false },
            title = { Text("只暂存文字？") },
            text = { Text("这次选中的 ${j.pending.size} 张照片不会上传，恢复草稿后需要重新选择。") },
            confirmButton = {
                TextButton(onClick = { showWarning.value = false; j.saveDraft() }, enabled = canSave) { Text("只暂存文字") }
            },
            dismissButton = { TextButton(onClick = { showWarning.value = false }) { Text("继续编辑") } }
        )
    }
}

@Composable
private fun DateControls(j: Journal, r: Record) {
    Caption("记得多具体")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        precisionKeys.forEachIndexed { index, precision ->
            FilterChip(selected = r.precision == precision, onClick = {
                j.setRecord(r.copy(precision = precision, date = r.date.take(listOf(10, 7, 4, 0)[index])))
            }, label = { Text(precisionLabels[index]) })
        }
    }
    if (r.precision != "UNKNOWN") {
        val pattern = when (r.precision) {
            "DAY" -> "YYYY-MM-DD"
            "MONTH" -> "YYYY-MM"
            else -> "YYYY"
        }
        ArchiveField("发生时间 · $pattern", r.date, "date", pattern.length, r.precision == "YEAR") {
            j.setRecord(r.copy(date = it))
        }
    }
}

@Composable
private fun StageChoice(j: Journal, r: Record) {
    Caption(if (r.kind == "convert") "归入章节（必选）" else "归入章节")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (r.kind != "convert") {
            FilterChip(selected = r.stage.isEmpty(), onClick = { j.setRecord(r.copy(stage = "")) },
                label = { Text("暂不归章") })
        }
        j.db.stages.forEach { stage ->
            FilterChip(selected = stage.id == r.stage, onClick = { j.setRecord(r.copy(stage = stage.id)) },
                label = { Text(stage.title) })
        }
    }
    if (j.db.stages.isEmpty()) Caption("可从目录中新建章节。")
}

private fun LazyListScope.arrangeTopic(j: Journal, r: Record) {
    item {
        Text("翻阅顺序  ${r.links.size} / 200", color = Ink)
        Caption("专题引用原经历。原文更新后，这里也会更新。")
    }
    itemsIndexed(r.links, key = { _, id -> "link-$id" }) { index, id ->
        val target = j.db.find(id)?.takeUnless { it.deleted }
        fun move(delta: Int) {
            val ordered = r.links.toMutableList()
            ordered.add(index + delta, ordered.removeAt(index))
            j.setRecord(r.copy(links = ordered))
        }
        Column(Modifier.animateItem()) {
            Text("${index + 1}   " + (target?.label ?: "原经历暂不可用"), color = Ink)
            FlowRow {
                if (index > 0) TextButton(onClick = { move(-1) }) { Text("上移") }
                if (index < r.links.lastIndex) TextButton(onClick = { move(1) }) { Text("下移") }
                TextButton(onClick = { j.setRecord(r.copy(links = r.links - id)) }) {
                    Text("移除", color = Rust)
                }
            }
        }
    }
    item { ArchiveField("查找要收录的经历", j.query, "topicSearch", 200) { j.query = it } }
    val candidates = j.db.entries.filter { it.matches(j.query) && it.id !in r.links }
    if (r.links.size >= 200) item { Caption("已收录 200 段，需要先移除一段。") }
    else if (candidates.isEmpty()) item { Caption("没有符合条件的其他经历。") }
    else items(candidates, key = { "candidate-${it.id}" }) { entry ->
        LineLink("＋ " + entry.label, entry.whenText) {
            j.setRecord(r.copy(links = r.links + entry.id))
        }
    }
}

@Composable
private fun CheckAttempt(j: Journal, d: Draft) {
    val current = j.db.find(d.record.id)
    val hasSelection = j.pending.isNotEmpty()
    ArchivePage {
        item {
            PageTitle("先核对服务器上的记录")
            Text(when {
                d.hadFiles -> "原提交带有照片，草稿只保留了文字。请核对原记录和照片，不能仅按文字重试。"
                hasSelection -> "这次选中的照片未写入草稿，离开后需重新选择。请先核对服务器上的版本。"
                else -> "提交结果或原记录版本需要核对，暂时无法继续编辑。"
            }, color = Rust)
        }
        item { DraftContents(j, d) }
        item {
            OutlinedButton(onClick = { j.refreshForCheck() }, enabled = !j.busy) { Text("读取服务器版本") }
        }
        if (j.checked) {
            if (current != null) {
                item {
                    Text("服务器版本 ${current.version}  ·  ${current.photos.size} 张照片", color = Ink)
                    SelectionContainer { Text(current.body, style = paperText) }
                }
                if (!current.deleted && current.converted.isBlank() && !d.hadFiles && !hasSelection &&
                    !d.uncertain && d.record.kind in listOf("entry", "fragment", "topic", "stage")) {
                    item {
                        OutlinedButton(onClick = { j.adoptVersion() }, enabled = !j.busy) {
                            Text("保留草稿文字，以新版号继续编辑")
                        }
                    }
                }
                item {
                    TextButton(onClick = { j.acceptServer() }, enabled = !j.busy) {
                        Text(if (hasSelection) "放弃本次选择与修改，采用服务器版本" else "已核对，采用服务器版本")
                    }
                }
            } else item { Caption("请先返回列表，核对是否已经生成正式记录。") }
            if (d.uncertain && !d.hadFiles && j.pending.isEmpty() && d.status != "SUBMITTED" &&
                (d.record.id.isEmpty() || d.record.kind in listOf("note", "convert"))) {
                item {
                    OutlinedButton(onClick = { j.retryText() }, enabled = !j.busy) { Text("按原提交键重试") }
                }
            }
        }
        item { TextButton(onClick = { j.back() }) { Text("取消") } }
    }
}
