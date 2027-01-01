package cn.jianzhang

import org.json.*
import java.io.File
import java.util.UUID

// No socket, cookie jar, device or account data. Accept only the checked-in synthetic fixtures.
fun main(args:Array<String>){
    fun fixture(file:String)=JSONObject(File(args[0],file+".json").readText())
    val samples=fixture("mobile-sync").getJSONObject("cases")
    val recall=fixture("recall-sync")
    val legacy=fixture("recall")
    val captured=JSONObject()
    val sync=JSONObject()
    var name=""
    val client=Mobile { request ->
        val extra=name=="index" || name=="draft"
        val field=if(name=="draft") "responseFields" else "response"
        val bytes=(if(extra) recall else samples).getJSONObject(name).get(field).toString().toByteArray()
        val value=decodeMobile(bytes,request.list)
        val item=if(extra) JSONObject().put("request",request.method+" "+request.path)
            else JSONObject().put("method",request.method).put("path",request.path).put("status",200)
        request.body?.let{item.put("body",JSONObject(it.toString()))}
        (if(extra) sync else captured).put(name,item.put(field,value))
        value
    }
    val id="00000000-0000-4000-8000-000000000042"
    name="home"
    val home=client.home()
    check(home.getJSONArray("anniversaries").getJSONObject(0).getString("id")==id)
    name="search"
    val f=Filters(q=" 海边 ",day="2024-03-01")
    check(client.suggestions(f)==listOf(id))
    name="folio"
    val r=client.review(2024).details.single()
    check(f.accepts(r) && !f.accepts(r.copy(precision="MONTH")) && !f.copy(q="山").accepts(r))
    check(!Filters(day="2025-02-29").validDay)
    name="capacity";check(client.capacity().second==0L)
    name="cards";check(client.cards()[id]?.second=="春天去看海。" && r.feelings=="安静")
    name="highlight";client.highlight(r.copy(star=true))
    name="index"
    val baseline=client.sync(DigestIndex(hashes=setOf("a".repeat(64))))
    check(baseline.hashes.isEmpty() && baseline.cursor!=null)
    name="draft"
    val draft=UUID.fromString("caec1183-fd4f-4527-a5a0-390c15cd6274")
    val key=UUID.fromString("ce31857e-d952-4823-b391-cf86ae8ae21d")
    client.saveRecall(draft,key,0,listOf(RecallRow("2018年去了海边","2018年去了海边","2018","海边")),true)
    val calls=mutableListOf<String>()
    val page=legacy.getJSONObject("page").getJSONObject("response")
    val old=Mobile{req->
        calls+=req.path
        when{
            req.path=="/api/home" || req.path=="/api/backups/status" -> JSONObject()
            req.path=="/api/fragments/changes" -> JSONObject()
            req.path=="/api/fragments/index" -> legacy.getJSONObject("index").getJSONObject("response")
            req.path=="/api/fragments?trash=false" -> page.getJSONArray("items")
            req.path.startsWith("/api/review?") -> JSONObject().put("year",2024).put("total",1)
            req.path=="/api/entries?year=2024&page=0" -> JSONObject().put("page",0).put("hasNext",false)
                .put("items",samples.getJSONObject("folio").getJSONObject("response").getJSONArray("details"))
            else -> throw ApiError(404,"")
        }
    }
    check(old.capacity().second==null && !old.home().has("anniversaries") && old.suggestions(f)==null)
    check(old.review(2024).details.single()==r && old.fragments(false).single().body.contains("看海"))
    check(old.sync(DigestIndex()).hashes.size==1 && old.sync(baseline).hashes.size==1)
    val h="a".repeat(64)
    val delta=Mobile{req->
        check(req.path=="/api/fragments/changes?since="+baseline.cursor)
        JSONObject().put("cursor",baseline.cursor).put("reset",false).put("removed",JSONArray(listOf(h)))
            .put("added",JSONArray(listOf(h)))
    }
    check(delta.sync(baseline.copy(hashes=setOf(h))).hashes==setOf(h))
    check(DigestIndex().hashes.isEmpty() && DigestIndex().cursor==null)
    val paged=Mobile{req->
        val n=req.path.substringAfterLast("=").toInt()
        check(req.path=="/api/fragments/page?trash=false&page="+n && n<=1)
        JSONObject(page.toString()).put("page",n).put("hasNext",n==0)
    }
    check(paged.fragments(false).size==1)
    for(code in listOf(409,0,401)){
        var count=0
        val fail=Mobile{count++;throw ApiError(code,"",code==0)}
        try{fail.highlight(r);error("accepted failed write")}catch(e:ApiError){check(e.status==code && count==1)}
        check(runCatching{fail.saveRecall(draft,key,0,emptyList(),false)}.isFailure && count==1)
        check(fail.suggestions(Filters(q="🌊".repeat(101)))==null && count==1)
    }
    val variants=Mobile{req->
        if(req.path=="/api/backups/status") JSONObject().put("photoBytes",5_000_000_000L)
        else {
            val row=samples.getJSONObject("folio").getJSONObject("response").getJSONArray("details").getJSONObject(0)
            JSONObject().put("year",2024).put("total",1).put("details",JSONArray(listOf(row,row)))
        }
    }
    check(variants.capacity().second==5_000_000_000L && variants.review(2024).details.single()==r)
    val full="甲".repeat(350)+"末尾"
    val shelf=Shelf(records=listOf(r.copy(body=full)),previews=mapOf(id to full.take(320)))
    check(shelf.entries.single().body==full && shelf.previews[id]?.length==320)
    File(args[1],"android.json").writeText(JSONObject().put("serverDay","2026-03-01").put("cases",captured).toString())
    File(args[1],"android-recall.json").writeText(sync.toString())
    println("Android synthetic exchange and fallback assertions passed")
}
