package cn.jianzhang

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.UUID

internal data class Call(val path:String, val body:JSONObject?=null, val list:Boolean=false) {
    val method get()=if(body==null) "GET" else "POST"
}
internal fun decodeMobile(bytes:ByteArray,array:Boolean):Any {
    val text=bytes.toString(Charsets.UTF_8)
    return if(array) JSONArray(text) else JSONObject(text)
}
internal data class DigestIndex(val cursor:String?=null,val hashes:Set<String> = emptySet())
internal data class Folio(val total:Int,val details:List<Record>)
internal class Mobile(private val send:(Call)->Any) {
    private fun get(path:String)=send(Call(path)) as JSONObject
    fun home()=get("/api/home")
    fun capacity():Pair<JSONObject,Long?> {
        val status=get("/api/backups/status")
        val bytes=status.opt("photoBytes")
        return status to (if(bytes is Int || bytes is Long) status.getLong("photoBytes").takeIf{it>=0} else null)
    }
    fun suggestions(filters:Filters):List<String>? {
        val q=filters.q.trim()
        val day=filters.day
        if(!filters.validDay || q.length>200 || (q.isEmpty() && day.isEmpty())) return null
        val query=listOfNotNull(q.takeIf{it.isNotEmpty()}?.let{"q="+URLEncoder.encode(it,"UTF-8")},
            day.takeIf{it.isNotEmpty()}?.let{"day="+it}).joinToString("&")
        return try {
            (send(Call("/api/suggestions?"+query,list=true)) as JSONArray).objects().take(5).map{it.getString("id")}
        } catch(e:ApiError){ if(e.status==404) null else throw e }
    }
    // Cards never become editable Records. Use only the first page, and only matching versions.
    fun cards():Map<String,Pair<Int,String>> = try {
        get("/api/entries?view=cards").getJSONArray("items").objects().associate {
            val row=it.getJSONObject("entry")
            row.getString("id") to (row.getInt("version") to row.getString("body"))
        }
    } catch(e:ApiError){ if(e.status in listOf(400,404)) emptyMap() else throw e }
    fun pages(path:String):List<JSONObject>{
        val rows=mutableListOf<JSONObject>()
        val separator=if('?' in path) "&" else "?"
        var n=0
        while(true){
            val page=get(path+separator+"page="+n)
            val items=page.getJSONArray("items").objects()
            if(page.getInt("page")!=n) throw ApiError(0,"翻页结果不一致。")
            rows+=items
            if(!page.getBoolean("hasNext")) return rows
            if(items.isEmpty()) throw ApiError(0,"分页内容不完整。")
            n++
        }
    }
    fun fragments(trash:Boolean):List<Record>{
        val result=try { pages("/api/fragments/page?trash="+trash) }
        catch(e:ApiError){
            if(e.status!=404) throw e
            (send(Call("/api/fragments?trash="+trash,list=true)) as JSONArray).objects()
        }
        return result.map{it.record("fragment")}.distinctBy{it.id}
    }
    fun review(year:Int):Folio{
        require(year in 1..9999)
        val path="/api/review?year="+year
        val data=try {get(path+"&include=folio")} catch(e:ApiError){if(e.status==400) get(path) else throw e}
        if(data.getInt("year")!=year) throw ApiError(0,"回望年份不一致。")
        val details=data.optJSONArray("details")?.objects() ?: pages("/api/entries?year="+year)
        return Folio(data.getInt("total"),details.map{it.record("entry")}.distinctBy{it.id})
    }
    fun highlight(r:Record){
        val id=UUID.fromString(r.id)
        val reply=send(Call("/api/entries/"+id+"/highlight",JSONObject().put("version",r.version).put("highlight",r.star))) as JSONObject
        if(reply.opt("id")!=r.id || reply.opt("version")!=r.version+1 || reply.opt("highlight")!=r.star)
            throw ApiError(0,"珍藏结果待核对。",true)
    }
    // The owner is the login-scoped JournalApi. Commit the new cursor only after a complete read.
    fun sync(old:DigestIndex):DigestIndex {
        val changes=try {get("/api/fragments/changes"+(old.cursor?.let{"?since="+UUID.fromString(it)} ?: ""))}
            catch(e:ApiError){if(e.status==404) null else throw e}
        fun JSONArray.hashes()=List(length()){getString(it).also{h->require(hash.matches(h))}}
        if(changes!=null && changes.length()!=0){
            val cursor=UUID.fromString(changes.getString("cursor")).toString()
            val base=if(changes.getBoolean("reset")) emptySet() else old.hashes
            val remaining=base-changes.getJSONArray("removed").hashes().toSet()
            return DigestIndex(cursor,remaining+changes.getJSONArray("added").hashes())
        }
        val hashes=mutableSetOf<String>()
        val seen=mutableSetOf<String>()
        var after=""
        do {
            val page=try {get("/api/fragments/index"+after)} catch(e:ApiError){
                if(e.status==404 && after.isEmpty()) return DigestIndex()
                throw e
            }
            hashes+=page.getJSONArray("hashes").hashes()
            after=if(page.isNull("next")) "" else "?after="+UUID.fromString(page.getString("next"))
            require(seen.add(after))
        } while(after.isNotEmpty())
        return DigestIndex(hashes=hashes)
    }
    // Explicit opt-in only. No autosave, photo, location or birth year fields.
    fun saveRecall(id:UUID,key:UUID,revision:Int,rows:List<RecallRow>,confirmed:Boolean):JSONObject {
        require(confirmed && revision>=0 && rows.size<=2000)
        val form=JSONObject().put("text","").put("answer","").put("question",0)
            .put("rows",JSONArray(rows.map{it.json()}))
        val reply=send(Call("/api/drafts/"+id,JSONObject().put("kind","recall").put("revision",revision)
            .put("submissionKey",key.toString()).put("form",form))) as JSONObject
        require(reply.getString("kind")=="recall" && reply.getInt("revision")==revision+1 &&
            reply.isNull("attempt") && reply.getJSONObject("target").getString("status")=="NEW")
        return reply
    }
    companion object { private val hash=Regex("[0-9a-f]{64}") }
}
internal data class RecallRow(val body:String,val original:String,val date:String,val title:String,
    val speaker:String="",val stage:UUID?=null,val selected:Boolean=true){
    fun json():JSONObject{
        require(body.length<=10000 && original.length<=20000 && speaker.length<=48 && date.length<=10 && title.length<=120)
        return JSONObject().put("body",body).put("original",original).put("speaker",speaker)
            .put("date",date).put("title",title).put("stageId",stage?.toString() ?: JSONObject.NULL).put("selected",selected)
    }
}
