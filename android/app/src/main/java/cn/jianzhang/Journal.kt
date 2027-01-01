package cn.jianzhang

import androidx.compose.runtime.*
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import java.io.OutputStream
import java.time.Year

data class Confirmation(val text:String,val proceed:()->Unit)
data class SaveFile(val mime:String,val name:String,val data:ByteArray?=null)

class Journal:ViewModel() {
    var screen by mutableStateOf(Place("cover")); private set
    var stack by mutableStateOf(emptyList<Place>()); private set
    var db by mutableStateOf(Shelf()); private set
    var owner by mutableStateOf(""); private set
    var accountKey by mutableStateOf(uuid()); private set
    private var client:JournalApi?=null
    private val demos=mutableMapOf<String,Shelf>()
    var online by mutableStateOf(false); private set
    val signedIn get()=owner.isNotEmpty()
    val sample get()=!online
    val item get()=db.find(screen.id) ?: Record("missing")
    val rows get()=(if(screen.trash)db.rows("entry",true).sortedByDescending{it.canonical} else db.entries).filter(screen.filters::accepts)
    var form by mutableStateOf(Draft(Record("entry"))); private set
    private var original=form.record
    var pending by mutableStateOf(emptyList<String>()); private set
    var uploads by mutableStateOf(emptyMap<String,Upload>()); private set
    var query by mutableStateOf("")
    var filter by mutableStateOf(Filters())
    var report by mutableStateOf(""); private set
    var checked by mutableStateOf(false); private set
    var needsCheck by mutableStateOf(false); private set
    var picking by mutableStateOf(false); private set
    var writeLocked by mutableStateOf(false); private set
    var storingDraft by mutableStateOf(false); private set
    var busy by mutableStateOf(false); private set
    var feedback by mutableStateOf(""); private set
    var confirm by mutableStateOf<Confirmation?>(null); private set
    var file by mutableStateOf<SaveFile?>(null); private set
    var fileLaunched=false
    private var delayJob:Job?=null
    private val draftKinds=setOf("entry","fragment","topic")

    fun message(text:String){feedback=text}
    fun dismiss(){confirm=null}
    private fun ask(title:String,action:()->Unit){confirm=Confirmation(title,action)}
    private fun resetForm(){
        delayJob?.cancel()
        form=Draft(Record("entry"));original=form.record;query=""
        clearSelection(); picking=false;checked=false;needsCheck=false
    }
    fun go(p:Place){
        if(busy || confirm!=null)return
        feedback=""
        if (p.name=="export")report=""
        if (p.name=="compare")query=""
        if (screen.name=="cover") {
            screen=if(signedIn)Place("home") else Place("login")
        } else {
            stack=stack+screen
            screen=p
        }
    }
    fun update(p:Place){ if(p.route==screen.route)screen=p }
    fun pop(){
        feedback=""
        screen=stack.lastOrNull() ?: Place(if(signedIn)"home" else "login")
        stack=stack.dropLast(1)
    }
    fun back(){
        if(busy || picking || file!=null)return
        if(confirm!=null){dismiss();return}
        when(screen.name){
            "edit" -> {
                if(form.record!=original || needsCheck || pending.isNotEmpty())
                    ask("放弃本页未保存的修改？"){finish()}
                else finish()
            }
            "home","login" -> {stack=emptyList();screen=Place("cover");feedback=""}
            else -> pop()
        }
    }
    fun show(r:Record){go(Place(r.kind,r.id))}
    fun timeline(id:String){go(Place("timeline",id,filters=Filters(stage=id)))}
    fun openPhoto(r:Record,n:Int){if(!r.deleted && n in r.photos.indices)go(Place("photo",r.id,n))}
    fun beginFilter(){filter=screen.filters;go(Place("filters"))}
    fun applyFilter(f:Filters){
        pop();screen=screen.copy(filters=f,index=0,id=if(screen.name=="timeline")f.stage else screen.id,route=uuid())
    }
    fun chooseDate(index:Int){pop();screen=screen.copy(index=index)}
    fun review(){
        go(Place("review",year=db.years.firstOrNull() ?: Year.now().toString()))
        checkYear()
    }
    fun changeYear(year:Int){
        if(year !in 1..9999)return
        screen=screen.copy(year=year.toString().padStart(4,'0'))
        checkYear()
    }
    fun checkFragments()=remote{api->
        val result=withContext(Dispatchers.IO){api.updateIndex()}
        if(api===client && screen.name=="fragments") {
            message(if(result.cursor==null && result.hashes.isEmpty()) "未取得片段索引，仍可浏览和整理。"
                else "当前账号有 "+result.hashes.size+" 种不同的片段正文，含已整理片段。")
        }
    }
    var dedicatedStar by mutableStateOf(false)
    private var yearTicket=0
    suspend fun suggest(f:Filters):List<Record>{
        val api=client
        val fallback=db.entries.filter{f.accepts(it)}.take(5)
        if(api==null) return fallback
        return try {
            delay(250)
            val ids=withContext(Dispatchers.IO){api.suggestions(f)}
            if(api!==client) emptyList() else ids?.mapNotNull(db::find)?.filter{!it.deleted && it.kind=="entry" && f.accepts(it)} ?: fallback
        }catch(e:ApiError){
            if(e.status==401 && api===client) failure(e)
            if(api===client) fallback else emptyList()
        }
    }
    private fun checkYear(){
        val ticket=++yearTicket
        val snapshot=db
        val api=client ?: return
        val year=screen.year
        viewModelScope.launch {
            try{
                val folio=withContext(Dispatchers.IO){api.folio(year.toInt())}
                if(api!==client || screen.year!=year || ticket!=yearTicket || db!==snapshot) return@launch
                val rows=db.entries.filter{it.year==year}
                if(rows.size!=folio.total || folio.details.any{r->rows.none{it.id==r.id && it.version==r.version}}) reload()
                else {
                    val byId=folio.details.associateBy{it.id}
                    db=db.copy(records=db.records.map{byId[it.id] ?: it})
                }
            }catch(e:ApiError){if(api===client && screen.year==year)failure(e)}
        }
    }
    fun demo(name:String="海风"){
        if(busy || signedIn)return
        val stored=demos[name] ?: sampleShelf(name)
        db=stored.copy(events=listOf("登录成功 · 本次体验")+stored.events)
        owner=name;screen=Place("home");stack=emptyList();feedback="";accountKey=uuid()
    }
    fun login(origin:String,user:String,password:String){
        if(busy || signedIn)return
        if(user.isBlank() || password.isEmpty()){message("请输入账号和密码。");return}
        busy=true
        viewModelScope.launch {
            var candidate:JournalApi?=null
            try{
                val api=JournalApi(origin.trim());candidate=api
                val (name,snapshot)=withContext(Dispatchers.IO){api.login(user.trim(),password) to api.load()}
                client=api;owner=name;online=true;db=snapshot;screen=Place("home")
                stack=emptyList();feedback="";accountKey=uuid()
            }catch(e:Exception){
                candidate?.close()
                if(e !is CancellationException)message((e as? ApiError)?.message ?: "请核对 HTTPS 服务地址和登录信息。")
            }finally{busy=false}
        }
    }
    private fun logout(){
        if(sample && signedIn)demos[owner]=db.copy(events=listOf("退出登录")+db.events)
        client?.close();client=null;owner="";online=false;accountKey=uuid()
        dedicatedStar=false;screen=Place("login");stack=emptyList();db=Shelf();report="";filter=Filters()
        feedback="";confirm=null;file=null;fileLaunched=false;writeLocked=false
        storingDraft=false;resetForm()
    }
    override fun onCleared(){client?.close()}
    private fun failure(e:ApiError){
        if(e.status==401){logout();message("会话已失效，请重新登录。");return}
        if(e.uncertain || e.status==409) {
            if(screen.name=="edit"){
                form=e.frozen ?: form.copy(uncertain=e.uncertain,hadFiles=form.hadFiles || pending.isNotEmpty())
                needsCheck=true;checked=false
            } else writeLocked=true
        }
        message(e.message)
    }
    private fun remote(action:suspend (JournalApi)->Unit){
        val api=client ?: return
        if(busy || storingDraft){message("正在同步，请稍后再试。");return}
        busy=true
        viewModelScope.launch {
            try {action(api)}
            catch(e:ApiError){if(client===api)failure(e)}
            catch(e:CancellationException){throw e}
            catch(e:Exception){if(client===api)message("请求失败，请检查网络和存储空间。")}
            finally{busy=false}
        }
    }
    private suspend fun refresh(api:JournalApi,accepted:Boolean=false){
        try{
            val snapshot=withContext(Dispatchers.IO){api.load()}
            if(api===client){db=snapshot;writeLocked=false}
        }catch(e:ApiError){
            if(accepted && e.status!=401)throw ApiError(e.status,"操作已送达，读取失败，请核对后再继续。",true)
            throw e
        }
    }
    fun reload()=remote{refresh(it);message("已重新读取服务器。")}
    suspend fun photo(kind:String,id:String,full:Boolean):Upload {
        val api=client ?: throw ApiError(401,"会话已结束。")
        return withContext(Dispatchers.IO){api.photo(kind,id,full)}
    }

    fun edit(r:Record){
        if(busy)return
        resetForm();original=r;form=Draft(r);go(Place("edit",r.id))
    }
    fun setRecord(r:Record){
        if(screen.name!="edit" || needsCheck || busy)return
        form=form.copy(record=r)
        delayJob?.cancel()
        if(!online || r.kind !in draftKinds || writeLocked)return
        delayJob=viewModelScope.launch {
            delay(1800)
            while(storingDraft)delay(120)
            val api=client ?: return@launch
            if(busy || needsCheck || writeLocked || screen.name!="edit")return@launch
            val sent=form
            storingDraft=true
            // Keep an in-flight revision alive if the next keystroke schedules a new debounce.
            viewModelScope.launch {
                try{
                    val saved=withContext(Dispatchers.IO){api.saveDraft(sent)}
                    if(client===api){
                        db=db.copy(drafts=listOf(saved)+db.drafts.filterNot{it.id==sent.id})
                        if(form.id==sent.id)form=form.copy(revision=saved.revision)
                    }
                }catch(e:ApiError){if(client===api && sent.id==form.id)failure(e)}
                finally{if(client===api)storingDraft=false}
            }
        }
    }
    fun picking(value:Boolean){picking=value}
    fun select(key:String){
        if(needsCheck || busy)return
        if(key in pending){pending=pending-key;uploads=uploads-key}
        else if(sample && key !in form.record.photos && pending.size+form.record.photos.size<6) pending=pending+key
    }
    fun clearSelection(){pending=emptyList();uploads=emptyMap()}
    fun addFiles(files:List<Upload>){
        if(sample || screen.name!="edit" || needsCheck)return
        for(value in files.take((6-form.record.photos.size-pending.size).coerceAtLeast(0))){
            val id=uuid();uploads=uploads+(id to value);pending=pending+id
        }
    }
    private fun finish(destination:Place?=null){
        if(destination!=null)screen=destination else pop()
        resetForm()
    }
    fun submit(){
        val r=form.record
        if(busy || needsCheck || storingDraft || picking || writeLocked || form.hadFiles || form.uncertain)return
        if(r.issue.isNotEmpty()){message(r.issue);return}
        if(pending.size+r.photos.size>6){message("最多可保留六张照片。");return}
        delayJob?.cancel()
        fun done(id:String){
            finish(if(r.id.isBlank())Place(r.kind,id) else null)
            if(r.kind=="note")screen=screen.copy(note=0)
            message(if(r.kind=="convert")"已整理，来源和原片仍保留。" else "已保存")
        }
        if(sample){
            val result=runCatching{db.saveLocal(form,pending)}.getOrElse{
                needsCheck=true;message("版本已变化，请先核对。");return
            }
            db=result.first;done(result.second)
        } else {
            val files=pending.mapNotNull(uploads::get)
            if(files.size!=pending.size){message("照片读取不完整，请重新选择。");return}
            val sent=form
            val parent=db.find(r.id)?.kind ?: "entry"
            remote{api->
                val id=withContext(Dispatchers.IO){api.save(sent,files,parent)}
                if(api===client){
                    // Never offer another create if the write succeeded but refreshing failed.
                    if(form.id==sent.id)form=sent.copy(status="SUBMITTED",uncertain=true,hadFiles=files.isNotEmpty())
                    refresh(api,true)
                    if(api===client)done(id)
                }
            }
        }
    }
    fun saveDraft(){
        if(needsCheck || picking || busy || writeLocked || storingDraft || form.record.kind !in draftKinds)return
        delayJob?.cancel()
        val sent=form.copy(record=form.record.copy(photos=emptyList(),removed=emptyList(),notes=emptyList()))
        fun saved(d:Draft){
            db=db.copy(drafts=listOf(d)+db.drafts.filterNot{it.id==d.id})
            finish();message("文字已暂存，不含照片。")
        }
        if(sample)saved(sent.copy(revision=sent.revision+1,status=if(sent.record.id.isEmpty())"NEW" else "CURRENT"))
        else remote{api->val d=withContext(Dispatchers.IO){api.saveDraft(sent)};if(client===api)saved(d)}
    }
    fun recover(d:Draft){
        fun open(value:Draft){
            val r=value.record
            val current=db.find(r.id)
            if(current!=null && (current.deleted || current.converted.isNotEmpty())){message("目标已回收或已整理。");return}
            val draft=if(current==null)value else value.copy(record=r.copy(photos=current.photos,removed=current.removed,notes=current.notes))
            resetForm();original=draft.record;form=draft
            stack=stack+screen;screen=Place("edit",r.id)
            needsCheck=draft.uncertain || draft.hadFiles || draft.status !in setOf("NEW","CURRENT") ||
                (r.id.isNotEmpty() && current?.version!=r.version)
            checked=sample && needsCheck
        }
        if(sample)open(d) else remote{api->val value=withContext(Dispatchers.IO){api.recover(d)};if(api===client)open(value)}
    }
    fun refreshForCheck(){if(sample)checked=true else remote{refresh(it);checked=true}}
    fun acceptServer(){if(checked)finish()}
    fun retryText(){
        if(!checked || form.hadFiles || pending.isNotEmpty() || form.status=="SUBMITTED" || !form.uncertain)return
        if(form.record.id.isNotEmpty() && form.record.kind !in setOf("convert","note"))return
        form=form.copy(uncertain=false,status="CURRENT");needsCheck=false;submit()
    }
    fun adoptVersion(){
        val now=db.find(form.record.id) ?: return
        if(!checked || form.hadFiles || form.uncertain || pending.isNotEmpty() || now.deleted || now.converted.isNotEmpty())return
        form=Draft(form.record.copy(version=now.version,photos=now.photos,removed=now.removed,notes=now.notes))
        needsCheck=false;checked=false;clearSelection()
    }

    fun star(r:Record)=request("star",r.copy(star=!r.star))
    fun request(op:String,r:Record=item,key:String=""){
        if(busy || !signedIn)return
        if(writeLocked && op!="logout"){message("请先重新读取，核对上次操作。");return}
        val title=when(op){
            "trash" -> "移入回收站？文字和照片可以恢复。"
            "remove" -> "移除这张照片？可从原文恢复。"
            "discard" -> "丢弃这份文字草稿？"
            "logout" -> "退出并清除本次会话？"
            "revoke" -> "结束选中的会话？"
            "others" -> "结束所有其他会话？"
            "original" -> "原图可能包含位置，选择可信的保存位置。"
            "export" -> if(online)"ZIP 含有私人档案和原图，选择可信的保存位置。" else null
            else -> null
        }
        if(title==null)execute(op,r,key) else ask(title){execute(op,r,key)}
    }
    private fun execute(op:String,r:Record,key:String){
        if(op=="restorePhoto" && r.photos.size>=6){message("请先移除一张照片。");return}
        if(sample){
            when(op){
                "logout" -> logout()
                "revoke","others" -> {
                    if(op=="revoke" && db.sessions.any{it.handle==key && it.current}){logout();return}
                    db=db.copy(sessions=db.sessions.filter{it.current || (op=="revoke" && it.handle!=key)},
                        events=listOf("撤销会话 · 成功")+db.events)
                }
                "discard" -> db=db.copy(drafts=db.drafts.filterNot{it.id==key})
                "export" -> {
                    report=db.records.joinToString("\n"){"${it.label} · ${it.photos.size} 张照片"}
                    db=db.copy(exports=listOf("模拟清单 · ${db.records.size} 条")+db.exports,
                        events=listOf("生成模拟清单 · 成功")+db.events)
                }
                else -> {
                    val changed=when(op){
                        "trash","restore" -> r.copy(deleted=op=="trash")
                        "star" -> r
                        "remove" -> r.copy(photos=r.photos-key,removed=r.removed+key)
                        "restorePhoto" -> r.copy(photos=r.photos+key,removed=r.removed-key)
                        else -> return
                    }
                    db=db.store(changed.copy(version=r.version+1))
                }
            }
            afterChange(op)
        } else if(op=="export")file=SaveFile("application/zip","简章-${System.currentTimeMillis()}.zip")
        else remote {api->
            when(op){
                "original" -> {
                    val value=withContext(Dispatchers.IO){api.photo(r.kind,key,true,true)}
                    if(api===client)file=SaveFile(value.mime,"简章-${System.currentTimeMillis()}.${value.ext}",value.data)
                    return@remote
                }
                "logout" -> {
                    try {withContext(Dispatchers.IO){api.logout()}}
                    catch(e:Exception){logout();message("本机已退出，服务器会话未能确认结束。");return@remote}
                    logout();return@remote
                }
                "revoke","others" -> if(withContext(Dispatchers.IO){api.revoke(if(op=="others")"" else key)}){
                    logout();return@remote
                }
                "discard" -> {
                    val d=db.drafts.find{it.id==key} ?: return@remote
                    withContext(Dispatchers.IO){api.discard(d)}
                }
                else -> try {
                    val dedicated=dedicatedStar
                    withContext(Dispatchers.IO){api.change(op,r,key,dedicated)}
                } catch(e:ApiError) {
                    if(api!==client) return@remote
                    if(op!="star" || e.status!=409) throw e
                    writeLocked=true
                    refresh(api)
                    if(api===client) message("珍藏版本有变化，已重读，请核对后再决定。")
                    return@remote
                }
            }
            refresh(api,true)
            if(api===client) afterChange(op)
        }
    }
    private fun afterChange(op:String){
        if(op=="remove" || (op in listOf("trash","restore") && screen.name in listOf("entry","fragment")))pop()
        when(op){
            "restore" -> message("已恢复")
            "trash" -> message("已移入回收站")
            "restorePhoto" -> message("照片已恢复")
        }
    }
    fun saveDocument(open:(()->OutputStream?)?){
        val target=file ?: return
        fileLaunched=false;file=null
        if(open==null){message("已取消保存。");return}
        remote {api->
            try{
                withContext(Dispatchers.IO){
                    (open() ?: error("no destination")).use{out->
                        if(target.data==null)api.export(out) else out.write(target.data)
                    }
                }
                message("已写入所选文件。")
            }catch(e:ApiError){
                if(e.status==401){failure(e);return@remote}
                message("未确认文件完整保存，请检查目标文件和生成记录。")
            }catch(e:Exception){message("保存失败，请检查目标文件和可用空间。")}
            if(target.data==null && api===client)refresh(api)
        }
    }
}
