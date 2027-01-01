package cn.jianzhang

import java.time.LocalDate
import java.util.UUID

val genres = listOf("DAILY","WORK","GROWTH","TRAVEL","RELATIONSHIPS","MILESTONE")
val labels = listOf("日常生活","工作与事业","学习与成长","旅行与远方","人与关系","重要转折")
val precisionKeys = listOf("DAY","MONTH","YEAR","UNKNOWN")
val precisionLabels = listOf("日","月","年","不详")
val photoNames = listOf("白帆","暮色","青山","薄雾","晴昼","月夜")
fun uuid(): String = UUID.randomUUID().toString()

data class Note(val text:String, val date:String, val id:String=uuid())
data class Record(
    val kind:String, val id:String="", val title:String="", val body:String="", val feelings:String="",
    val stage:String="", val date:String="", val precision:String="UNKNOWN", val category:String="DAILY",
    val mood:String="", val place:String="", val tags:String="", val star:Boolean=false,
    val start:String="", val end:String="", val ongoing:Boolean=false, val version:Int=0,
    val deleted:Boolean=false, val converted:String="", val photos:List<String> = emptyList(),
    val removed:List<String> = emptyList(), val links:List<String> = emptyList(), val notes:List<Note> = emptyList()
) {
    val label get() = if (kind=="fragment") body.take(20) else title.ifBlank { "未命名的经历" }
    val year get() = if (precision=="UNKNOWN") "" else date.take(4)
    val whenText get() = if (year.isEmpty()) "时间不详" else date
    val years get() = start.ifEmpty{"起点未记"} + when { ongoing -> " — 至今"; end.isNotEmpty() -> " — $end"; else -> "" }
    val genre get() = labels.getOrNull(genres.indexOf(category)) ?: labels.first()
    val canonical get() = when (precision) {
        "YEAR" -> "$year-01-01"
        "MONTH" -> "${date.take(7)}-01"
        "DAY" -> date
        else -> ""
    }
    val validDate get() = precision=="UNKNOWN" || (date.length==when(precision) {
        "YEAR" -> 4; "MONTH" -> 7; "DAY" -> 10; else -> -1
    } && runCatching { LocalDate.parse(canonical).year in 1..9999 }.getOrDefault(false))
    val issue:String get() {
        if (kind in listOf("entry","fragment","note") && body.isBlank()) return "请先写下正文。"
        if (kind in listOf("stage","topic") && title.isBlank()) return "请先填写名称。"
        if (kind=="convert" && stage.isBlank()) return "请先选择一个人生章节。"
        if (kind in listOf("entry","fragment") && !validDate) return "请按所选精度填写有效日期，或选不详。"
        if (kind=="stage") {
            if (listOf(start,if(ongoing) "" else end).any{it.isNotBlank() && (it.toIntOrNull() ?: 0) !in 1..9999}) return "年份应在 1 到 9999 之间。"
            if (!ongoing && (end.toIntOrNull() ?: 9999)<(start.toIntOrNull() ?: 1)) return "结束年份不能早于开始年份。"
        }
        if (photos.size>6) return "最多可保留六张照片。"
        if (title.length>(if(kind=="stage") 80 else 120) || body.length>when(kind) {
                "entry" -> 100000; "note" -> 50000; else -> 10000
            } || feelings.length>30000 || mood.length>60 || place.length>160 || tags.length>300 || links.size>200)
            return "内容超过长度或数量限制，请精简后重试。"
        return ""
    }
    fun matches(q:String) = q.isBlank() || listOf(title,body,feelings,tags,place,mood).any{it.contains(q.trim(),true)}
}
data class Upload(val data:ByteArray, val mime:String) {
    val ext get() = if(mime=="image/jpeg") "jpg" else mime.substringAfter('/')
}
data class Draft(val record:Record, val id:String=uuid(), val key:String=uuid(), val revision:Int=0,
                 val status:String="CURRENT",val expires:String="",val hadFiles:Boolean=false,val uncertain:Boolean=false)
data class LoginSession(val handle:String,val current:Boolean,val detail:String)
data class Filters(val q:String="",val year:String="",val category:String="",val stage:String="",val onlyStars:Boolean=false,val day:String="") {
    val validDay get()=day.isEmpty() || Record("entry",precision="DAY",date=day).validDate
    fun accepts(r:Record) = (day.isEmpty() || r.precision=="DAY" && r.date==day) && r.matches(q) && (year.isEmpty() || r.year==year) &&
        (category.isEmpty() || r.category==category) && (stage.isEmpty() || r.stage==stage) && (!onlyStars || r.star)
}
data class Place(val name:String,val id:String="",val index:Int=0,val filters:Filters=Filters(),
    val album:Boolean=true,val year:String="",val note:Int=0,val trash:Boolean=false,val route:String=uuid())
data class Shelf(
    val records:List<Record> = emptyList(), val drafts:List<Draft> = emptyList(),
    val sessions:List<LoginSession> = emptyList(),val events:List<String> = emptyList(),
    val exports:List<String> = emptyList(),val backup:String="未读取",val latest:String="",
    val anniversaries:List<String> = emptyList(), val photoBytes:Long?=null,
    val previews:Map<String,String> = emptyMap()
) {
    val entries by lazy { rows("entry").sortedByDescending{it.canonical} }
    val years by lazy { entries.map{it.year}.filter{it.isNotBlank()}.distinct().sortedDescending() }
    val stages by lazy { rows("stage") }
    fun rows(kind:String, trash:Boolean=false) = records.filter{it.kind==kind && it.deleted==trash}
    fun find(id:String) = records.firstOrNull {it.id==id}
    fun store(value:Record) = copy(records=if(find(value.id)==null) listOf(value)+records else records.map{if(it.id==value.id)value else it})
}
