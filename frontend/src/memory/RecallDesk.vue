<script setup lang="ts">
import {computed,nextTick,onBeforeUnmount,onMounted,ref,toRef,watch} from 'vue';
import {api,ApiError,type Shortcut,type Stage} from '../services/api';
import {candidate,collect,collectBatch,nextBatch,combine,hints,splitCandidate,suggested,editBody,ageHint,problem,summarize,type Candidate,type RecallWork} from './recall';
import {inspectShot,photoGroups,readNotes} from './recallFiles';
import {createEntryDraft} from '../production/state';
import RecallCheckpoint from './RecallCheckpoint.vue';
import {parseLocal} from './recallParser';
import {refreshIndex,duplicateChecker} from './recallIndex';
import {horizontalSwipe} from '../album/swipe';
import RecallPhoto from './RecallPhoto.vue';

const props=defineProps<{work:RecallWork;period:string;stages:Stage[];active:boolean}>();
const emit=defineEmits<{busy:[value:boolean];auth:[]}>();
const birth=ref('');
const offline=ref(false);
function connection(){
 offline.value=!navigator.onLine;
 if(!offline.value&&indexError.value&&props.active&&!busy.value)void loadIndex();
}
function reviewNext(){
 const start=(page.value+1)*limit;
 const pending=(r:Candidate)=>!r.done&&r.selected&&(!r.date||!!problem(r));
 const found=rows.findIndex((row,i)=>i>=start&&pending(row));
 const index=found>=0?found:rows.findIndex(pending);
 if(index<0)return;
 show(index);
 nextTick(()=>paper.value?.querySelectorAll<HTMLInputElement>('input[aria-label="经历日期"]')[index%limit]?.focus());
}
const work=props.work,rows=work.rows;
const tabs=['通话与旧文','旧照片','每日一问'];
const questions=[
 '小时候回家的那条路上，有什么一直没变？','第一次独自出远门，你在路上看到了什么？',
 '谁曾在你最需要的时候，替你做了一件小事？','翻开旧相册，你最想回到哪一顿饭？',
 '有没有一个当时很小、后来却改变了你的决定？','第一次靠自己赚到钱，你拿它做了什么？',
 '如果能再听一次某个人的声音，你想听哪句话？','哪一间住过的屋子，你还记得它的气味？',
];
const tab=toRef(work,'tab'),page=toRef(work,'page'),message=ref(''),warnings=ref<string[]>([]),busy=ref(false),paused=ref(false);
const question=computed(()=>questions[work.question%questions.length]);
const preview=ref<HTMLElement>(),paper=ref<HTMLElement>();
const limit=6;
const visible=computed(()=>rows.slice(page.value*limit,(page.value+1)*limit));
const stats=computed(()=>summarize(rows));
const selected=computed(()=>rows.filter(r=>r.selected&&!r.done));
const speakers=computed(()=>Array.from(new Set(rows.map(r=>r.speaker).filter(Boolean))));
const mergeable=computed(()=>selected.value.length>1&&selected.value.every(r=>!r.frozen)&&
 selected.value.reduce((n,r)=>n+r.files.length,0)<=6&&selected.value.reduce((n,r)=>n+r.body.length+2,0)<=10002);
let alive=true;
function running(){return alive&&props.active&&!paused.value;}
function setBusy(value:boolean){busy.value=value;if(alive)emit('busy',value);}
watch(()=>props.active,active=>{if(!active&&busy.value)paused.value=true;});
onBeforeUnmount(()=>{alive=false;controller.abort();emit('busy',false);});
const direction=ref(1);
const turns=horizontalSwipe(delta=>{
 const start=(page.value+delta)*limit;
 if(!busy.value&&start>=0&&start<rows.length)show(start);
});
function show(index:number,top=false){
 direction.value=index>=page.value*limit?1:-1;
 page.value=Math.floor(index/limit);
 nextTick(()=>(top?preview:paper).value?.focus());
}
const controller=new AbortController();
const checking=ref(true),indexError=ref(false);
const compare=duplicateChecker(rows);
const suggestions=computed(()=>visible.value.map(row=>hints(row.body,row.date,props.stages)));
let history:Awaited<ReturnType<typeof refreshIndex>>|undefined,check=0,indexRequest=0;
async function checkDuplicates(){
 if(!history)return;
 const current=++check;
 checking.value=true;
 try{await compare(history.hashes);}
 catch{indexError.value=true;}
 finally{if(current===check)checking.value=false;}
}
async function loadIndex(){
 const request=++indexRequest;check++;history=undefined;checking.value=true;indexError.value=false;
 try{
  const data=await refreshIndex(api,controller.signal,work.snapshot);
  if(!alive||request!==indexRequest)return;
  work.snapshot=data.cursor?{cursor:data.cursor,hashes:data.hashes}:undefined;
  history=data;await checkDuplicates();
 }catch(e){
  if(!alive||request!==indexRequest)return;
  checking.value=false;indexError.value=true;
  if(e instanceof ApiError&&[401,403].includes(e.status))emit('auth');
 }
}
// The visual viewport shrinks above the iOS keyboard. Only adjust a
// focused field when it is obscured, leaving native reading scroll alone.
let frame=0;
function fitField(){
 cancelAnimationFrame(frame);
 frame=requestAnimationFrame(()=>{
  const field=document.activeElement,viewport=window.visualViewport;
  if(!viewport||!field?.matches('.recall textarea,.recall input:not([type=checkbox])'))return;
  const rect=field.getBoundingClientRect(),top=viewport.offsetTop+16,bottom=top+viewport.height-32;
  if(rect.height>bottom-top)return;
  const dy=rect.bottom>bottom?rect.bottom-bottom:Math.min(0,rect.top-top);
  if(dy)window.scrollBy({top:dy,behavior:'instant'});
 });
}
onMounted(()=>{
 window.addEventListener('online',connection);
 window.addEventListener('offline',connection);
 connection();
 void loadIndex();
 window.visualViewport?.addEventListener('resize',fitField);
});
onBeforeUnmount(()=>{
 window.removeEventListener('online',connection);
 window.removeEventListener('offline',connection);
 window.visualViewport?.removeEventListener('resize',fitField);
 cancelAnimationFrame(frame);
});
function clear(){
 if(!window.confirm('清空本页的拾忆预览和重试信息？已经收录的内容不受影响。'))return;
 rows.splice(0);work.text=work.answer='';work.hashes.clear();work.page=0;work.checkpoint=undefined;birth.value='';
 message.value='';warnings.value=[];target.value=null;void loadIndex();
}
function assignSuggested(){
 for(const row of selected.value)if(!row.stage&&!row.frozen)row.stage=hints(row.body,row.date,props.stages).stage?.id||'';
}
const target=ref<Candidate|null>(null),query=ref(''),choices=ref<Shortcut[]>([]);
function pickEntry(row:Candidate){
 target.value=row;choices.value=[];query.value='';
}
async function search(){
 const text=query.value.trim();
 if(!text||busy.value)return;
 setBusy(true);paused.value=false;choices.value=[];
 try{
  if((await api.session()).username!==work.owner){emit('auth');return;}
  if(!running())return;
  const hits=await api.suggestions(text,'',controller.signal);
  if(running()){choices.value=hits;message.value=hits.length?'请选择要加入照片的经历。':'没有找到匹配的经历。';}
 }catch(e){report(e);}
 finally{setBusy(false);}
}
function report(reason:unknown){
 message.value=reason instanceof Error?reason.message:'暂时无法读取经历。';
 if(reason instanceof ApiError&&[401,403].includes(reason.status))emit('auth');
}
async function attach(row:Candidate,id:string){
 if(busy.value||!props.active||row.frozen||!row.files.length||!rows.includes(row))return;
 paused.value=false;setBusy(true);
 let sent=false;
 try{
  if((await api.session()).username!==work.owner){emit('auth');return;}
  if(!running())return;
  const {entry,photos}=await api.entry(id,false,controller.signal);
  if(!running()||entry.deleted||entry.id!==id)return;
  if(photos.length+row.files.length>6){message.value='这段经历的照片将超过 6 张，请先单独分出。';return;}
  if(!window.confirm('将 '+row.files.length+' 张原图添加到「'+entry.title+'」'+entry.dateLabel+'？仅追加照片，不新建片段。'))return;
  if(!running())return;
  row.attachVersion=entry.version;sent=true;
  const result=await api.saveEntry(createEntryDraft(entry).form,id,row.files);
  if(result.entry.id!==id||result.entry.version<=entry.version)throw Error('未能确认添加结果。');
  row.attached=id;row.frozen=row.done=true;row.selected=false;target.value=null;
  message.value='照片已加入「'+entry.title+'」。';
 }catch(e){
  report(e);
  if(sent&&(!(e instanceof ApiError)||!e.status||e.status>=500)){
   row.frozen=true;row.selected=false;row.attached=id;
   row.error='添加结果未确认，请先打开经历核对已有原图。';
  }
 }finally{setBusy(false);}
}
async function reconcile(row:Candidate){
 if(!row.attached||busy.value||!props.active)return;
 setBusy(true);paused.value=false;
 try{
  const {entry}=await api.entry(row.attached,false,controller.signal);
  if(!running()||entry.id!==row.attached||entry.deleted)return;
  if(entry.version!==row.attachVersion){
   row.error='经历已更新。请打开经历核对照片，再选择处理方式。';
   return;
  }
  unlock(row);
  message.value='经历版本未变，可重新添加照片。';
 }catch(e){report(e);}
 finally{setBusy(false);}
}
function unlock(row:Candidate){
 row.error='';row.attached=undefined;row.attachVersion=undefined;row.frozen=false;row.selected=false;
}
function resolvePhoto(row:Candidate,added:boolean){
 if(!confirm(added?'已打开经历并确认照片全部存在？':'已打开经历并确认没有添加照片？重复添加会产生副本。'))return;
 if(added){row.done=true;row.error='';}
 else unlock(row);
}
function append(items:Candidate[]){
 if(!items.length){message.value='没有找到可整理的正文。';return false;}
 if(rows.length+items.length>2000){message.value='一次预览最多 2000 段，请将原文分批整理。';return false;}
 const start=rows.length;
 rows.push(...items);checkDuplicates();show(start,true);
 message.value='加入预览 '+items.length+' 段。请核对日期和勾选范围。';return true;
}
async function addText(){
 if(work.text.length>1000000){message.value='请将原文分为每次 100 万字以内。';return;}
 setBusy(true);paused.value=false;
 try{
  const parts=await parseLocal(work.text,'粘贴原文',2000-rows.length,controller.signal);
  if(running()&&append(parts))work.text='';
 }catch{message.value='每批最多 2000 段，请将原文分批整理。';}
 finally{setBusy(false);}
}
function addAnswer(){
 if(append([candidate({body:question.value+'\n'+work.answer,speaker:''},'每日一问')])){
  work.answer='';work.question++;
 }
}
async function filesChosen(event:Event,photos:boolean){
 const input=event.target as HTMLInputElement,files=Array.from(input.files||[]);
 input.value='';
 if(!files.length||busy.value)return;
 if(files.length>(photos?120:20)){message.value=photos?'每批最多选 120 张照片。':'每批最多选 20 份文档。';return;}
 setBusy(true);paused.value=false;warnings.value=[];
 const shots:Awaited<ReturnType<typeof inspectShot>>[]=[],items:Candidate[]=[];
 const hashes=new Set<string>();
 try{
  for(const [i,file] of files.entries()){
   if(!alive||paused.value)break;
   message.value='本机读取中 · '+(i+1)+' / '+files.length;
   try{
    if(photos){
     const shot=await inspectShot(file);
     if(work.hashes.has(shot.hash)||hashes.has(shot.hash)){warnings.value.push(file.name+' · 本次已选过相同原图');continue;}
     shots.push(shot);hashes.add(shot.hash);
    }else{
     const text=await readNotes(file);
     if(text.length>1000000)throw new Error('超过 100 万字，请分批整理。');
     const parts=await parseLocal(text,file.name,2000-rows.length-items.length,controller.signal);
     if(!parts.length||items.length+rows.length+parts.length>2000)throw new Error('正文为空或超过 2000 段，请分批整理。');
     items.push(...parts);
    }
   }catch(reason){warnings.value.push(file.name+' · '+(reason instanceof Error?reason.message:'读取失败'));}
  }
  if(!alive)return;
  for(const group of photoGroups(shots)){
   const {area,date}=group[0];
   items.push(candidate({body:'照片记录（'+group.length+' 张）',speaker:''},area?'拍摄地附近 · '+area:'旧照片',group.map(s=>s.file),date));
  }
  if(items.length&&append(items))hashes.forEach(h=>work.hashes.add(h));
  if(!items.length)message.value='没有加入新内容。';
  if(paused.value)message.value='已停止读取。已读取的内容保留在预览中。';
 }finally{setBusy(false);}
}
function choose(speaker:string|null){
 for(const row of rows)if(!row.done)row.selected=!row.attached&&speaker!==null&&!row.duplicate&&(speaker?speaker===row.speaker:suggested(row.speaker));
}
function merge(){
 if(!mergeable.value)return;
 const parts=selected.value,index=rows.indexOf(parts[0]);
 const merged=combine(parts);
 if(!merged)return;
 if(!window.confirm('合并勾选的 '+parts.length+' 段，按预览顺序保留文字和照片。日期不同时会留空，去向不同时只存片段箱。继续吗？'))return;
 for(const part of parts.slice(1))rows.splice(rows.indexOf(part),1);
 target.value=null;rows.splice(index,1,merged);checkDuplicates();show(index);
}
function separatePhoto(row:Candidate,position:number){
 if(row.frozen||row.files.length<2||rows.length>=2000)return;
 const [file]=row.files.splice(position,1);
 const index=rows.indexOf(row)+1;
 const single=candidate({body:'照片记录（1 张）',speaker:''},row.source,[file],row.date);
 single.selected=false;
 rows.splice(index,0,single);
 const label='照片记录（'+(row.files.length+1)+' 张）';
 if(row.body===label)row.body=row.original='照片记录（'+row.files.length+' 张）';
 if(row.title===label)row.title='照片记录（'+row.files.length+' 张）';
 message.value='已单独分出一张照片，默认不勾选。';
}
function split(row:Candidate,event:Event){
 const area=(event.currentTarget as HTMLElement).closest('article')!.querySelector('textarea')!;
 const parts=splitCandidate(row,area.selectionStart);
 if(!parts.length||rows.length>=2000){message.value='请先在正文中间点一下分段位置，每批最多 2000 段。';return;}
 const index=rows.indexOf(row);
 rows.splice(index,1,...parts);
 checkDuplicates();show(index);
}
function setStage(event:Event){
 const field=event.target as HTMLSelectElement;
 for(const row of selected.value)if(!row.frozen)row.stage=field.value;
 field.selectedIndex=0;
}
async function submit(){
 if(busy.value||checking.value||indexError.value||!props.active||!selected.value.length)return;
 const batch=selected.value;
 const invalid=batch.find(r=>problem(r));
 if(invalid){message.value='请先检查标记的正文和日期。';show(rows.indexOf(invalid),true);return;}
 const s=stats.value;
 if(!window.confirm('收录 '+s.count+' 段文字、'+s.photos+' 张原图到当前账号的片段箱，其中 '+s.chapters+' 段还会转成章节经历。确认继续吗？'))return;
 paused.value=false;setBusy(true);preview.value?.focus();
 let group:Candidate[]=[];const frozen=new Set(batch.filter(row=>row.frozen));
 try{
  const session=await api.session();
  if(session.username!==work.owner){emit('auth');return;}
  for(let i=0;i<batch.length&&running();){
   const row=batch[i];
   group=history?.legacy?[]:nextBatch(batch,i);
   const useBatch=group.length>1||row.batched;
   if(row.batched&&!group.length)throw Error('请在支持批量收录的服务上重试。');
   if(!useBatch)group=[row];
   message.value='收录中 · '+(i+1)+(group.length>1?' – '+(i+group.length):'')+' / '+batch.length;
   if(useBatch)await collectBatch(group,api);
   else{row.error='';await collect(row,api,running);}
   i+=group.length;
  }
  message.value=paused.value?'已暂停。核对后可以继续收录。':'已完成本批收录，可在片段箱查看原文。';
 }catch(reason){
  if(!alive)return;
  const msg=reason instanceof Error?reason.message:'保存失败';
  const status=reason instanceof ApiError?reason.status:0;
  for(const current of group){
   current.error=(current.saved?'原文已存入片段箱，转换尚未确认。':'')+msg;
   if(!frozen.has(current)&&!current.saved&&[400,404,413,415,422].includes(status))current.frozen=false;
  }
  if(group.length)show(rows.indexOf(group[0]),true);
  message.value='收录已暂停。'+msg+' 核对后可重试，或取消勾选出错项。';
  if(status===401||status===403)emit('auth');
 }finally{setBusy(false);}
}
</script>
<template>
<section class="recall" @focusin="fitField" aria-label="拾忆">
 <p v-if="offline" role="status">目前离线，可以继续整理。联网后请手动暂存或收录，刷新会清除预览。</p>
 <header><h1>拾忆</h1><a class="j-text-link" href="#/fragments">片段箱 ↗</a></header>
 <fieldset :disabled="busy" class="capture">
  <div class="tools tabs"><button v-for="(name,i) in tabs" :key="name" :aria-pressed="tab===i" @click="tab=i">{{name}}</button></div>
  <div :key="tab" class="leaf">
   <template v-if="tab===0">
    <p v-if="period" class="question">{{period}} 年，有哪些人和事想记下来？</p>
    <p>把和 Dot 的整段对话贴在这里。按说话人、空行分段，默认跳过标明 Dot 的提问。</p>
    <textarea v-model="work.text" aria-label="通话或旧文全文" rows="5" placeholder="Dot：你还记得第一次出远门吗？&#10;我：2018 年夏天，我坐上了去海边的火车。"></textarea>
    <div class="tools"><button class="primary" :disabled="!work.text.trim()" @click="addText">整理全文</button>
     <label class="pick">选择文档<input type="file" multiple accept=".txt,.md,.markdown,.srt,.vtt,.docx" @change="filesChosen($event,false)"></label>
     <small>TXT · Markdown · SRT · VTT · Word (.docx)</small></div>
   </template>
   <template v-else-if="tab===1">
    <p>按原图里的拍摄日和大致坐标分组，每段最多 6 张。没有拍摄日的照片逐张放在末尾，等你来补。</p>
    <div class="tools"><label class="pick primary">选择旧照片<input type="file" multiple accept="image/jpeg,image/png,image/heic,image/heif,.heic,.heif" @change="filesChosen($event,true)"></label>
     <small>每批最多 120 张 · 单张 8 MiB · JPEG、PNG、HEIC、HEIF</small></div>
    <small>仅在本页对原图去重，不查询地图。收录会保存原图，包括其中可能带有的位置。</small>
   </template>
   <template v-else>
    <p class="question">{{question}}</p>
    <textarea v-model="work.answer" rows="4" maxlength="9900" aria-label="我的回答" placeholder="记得多少，就从那里写起。"></textarea>
    <div class="tools"><button class="primary" :disabled="!work.answer.trim()" @click="addAnswer">加入预览</button>
     <button :disabled="!!work.answer.trim()" @click="work.question++">换一问</button></div>
   </template>
  </div>
  <small>站内切换可继续整理。刷新、关闭标签页或退出账号会清除预览。确认后才上传。</small>
 </fieldset>
 <RecallCheckpoint :work="work" :active="active&&!offline" :busy="busy" @busy="setBusy" @auth="emit('auth')" @restored="loadIndex"/>
 <div class="tools">
  <small v-if="indexError" role="alert">暂时无法核对重复记录，原文仍在。</small>
  <button v-if="indexError" :disabled="checking" @click="loadIndex">重试查重</button>
  <small v-else-if="checking" role="status">正在核对重复片段，可以继续写…</small>
  <button v-if="rows.length||work.text||work.answer" class="clear" :disabled="busy" @click="clear">清空预览</button>
 </div>
 <div ref="preview" tabindex="-1" class="feedback">
  <p role="status">{{message}}</p><button v-if="busy" :disabled="paused" @click="paused=true">{{paused?'正在暂停…':'暂停'}}</button>
  <details v-if="warnings.length" open><summary>{{warnings.length}} 个文件未加入</summary><p v-for="(warning,i) in warnings" :key="i">{{warning}}</p></details>
 </div>
 <template v-if="rows.length">
  <div class="summary">
   <strong>已选 {{stats.count}} / {{rows.length}} 段 · {{stats.photos}} 张照片</strong>
   <p>疑似重复 {{stats.repeated}} 段 · 已选中 {{stats.unknown}} 段时间待补</p>
   <button v-if="stats.unknown" :disabled="busy" @click="reviewNext">核对待补日期</button>
   <label>出生年份（选填，仅本页估算年龄） <input v-model="birth" aria-label="出生年份" inputmode="numeric" maxlength="4" placeholder="YYYY" style="max-width:7em"></label>
   <div class="years"><span v-for="[year,count] in stats.years" :key="year">{{year}} 年 · {{count}} 段</span></div>
  </div>
  <p v-if="stats.attached" class="receipt">已将 {{stats.attached}} 张原图加入已有经历。</p>
  <div v-if="stats.done" class="receipt">
   <p>已收录 {{stats.done}} 段、{{stats.savedPhotos}} 张照片，其中 {{stats.savedEntries}} 段已转为经历。</p>
   <button v-if="stats.unknown" :disabled="busy" @click="reviewNext">核对待补日期</button>
   <label>出生年份（选填，仅本页估算年龄） <input v-model="birth" aria-label="出生年份" inputmode="numeric" maxlength="4" placeholder="YYYY" style="max-width:7em"></label>
   <div class="years"><span v-for="[label,count] in stats.savedYears" :key="label">{{label}} · {{count}} 段</span></div>
  </div>
  <fieldset :disabled="busy">
   <div class="tools">
    <button @click="choose('')">选非重复正文</button><button @click="choose(null)">取消全选</button>
    <select v-if="speakers.length" aria-label="按说话人勾选" @change="choose(($event.target as HTMLSelectElement).value);($event.target as HTMLSelectElement).selectedIndex=0">
     <option disabled selected>按说话人勾选</option><option v-for="name in speakers" :key="name" :value="name">只选 {{name}}</option>
    </select>
    <button v-if="stages.length" @click="assignSuggested">按年份匹配章节</button>
    <button :disabled="!mergeable" @click="merge">合并所选片段</button>
    <select v-if="stages.length" aria-label="批量选择去向" @change="setStage">
     <option disabled selected>批量选择去向</option><option value="">只存片段箱</option><option v-for="stage in stages" :key="stage.id" :value="stage.id">{{stage.title}}</option>
    </select>
   </div>
   <small>日期仅供核对，可填年、年月、完整日期或留空。疑似重复按本批及片段箱正文比对。可合并文字和照片，最多 6 张。拆分会保留手填日期。章节只匹配年份明确且唯一的记录，不覆盖已选章节。</small>
   <div ref="paper" tabindex="-1" class="pages" :class="{backward:direction<0}" v-on="turns">
    <article v-for="(row,index) in visible" :key="row.key" class="leaf">
     <label class="source"><input type="checkbox" v-model="row.selected" :disabled="row.done||!!row.attached">
      {{page*limit+index+1}} · {{row.speaker||row.source}}
      <b v-if="row.done">{{row.attached?'已加入经历':row.saved?.fragment.convertedEntryId?'已转为经历':'已收录'}}</b>
      <b v-else-if="row.duplicate">疑似重复</b><b v-else-if="row.frozen">待核对</b>
     </label>
     <div v-if="row.files.length" class="photos"><div v-for="(file,position) in row.files" :key="position">
      <RecallPhoto :file="file"/>
      <button v-if="row.files.length>1&&!row.frozen" :disabled="rows.length>=2000" :aria-label="'单独分出 '+file.name" @click="separatePhoto(row,position)">单独分出</button>
     </div></div>
     <a v-if="row.attached" class="j-text-link" :href="'#/entries/'+row.attached">查看经历</a>
     <div v-if="row.attached&&!row.done" class="tools">
      <button @click="reconcile(row)">检查添加结果</button>
      <button @click="resolvePhoto(row,true)">已核对，照片已存在</button>
      <button @click="resolvePhoto(row,false)">已核对，重新选择</button>
     </div>
     <template v-if="row.files.length&&!row.frozen&&!row.stage&&row.body===row.original&&row.body==='照片记录（'+row.files.length+' 张）'">
      <button v-if="target!==row" @click="pickEntry(row)">加到已有经历</button>
      <div v-else class="tools attach">
       <input v-model="query" aria-label="搜索已有经历" placeholder="经历关键词" maxlength="200" @input="choices=[]" @keydown.enter.prevent="search">
       <button :disabled="!query.trim()" @click="search">搜索</button>
       <button @click="target=null">取消</button>
       <button v-for="hit in choices" :key="hit.id" @click="attach(row,hit.id)">{{hit.title}} · {{hit.date||'日期待补'}}</button>
       <small>只把原图加入选定经历，不修改文字、日期或章节。</small>
      </div>
     </template>
     <fieldset :disabled="row.frozen">
      <textarea :value="row.body" @input="editBody(row,($event.target as HTMLTextAreaElement).value)" aria-label="片段正文" rows="3" maxlength="10000" @change="checkDuplicates"></textarea>
      <div class="tools clues" v-if="!row.frozen">
       <span v-if="!row.date">时间待核对</span><span v-else>{{ageHint(row.date,birth)}}</span>
       <button v-if="row.source.startsWith('拍摄地附近 · ')&&!row.body.includes('坐标：')&&row.body.length<9960" @click="editBody(row,row.body+'\n坐标：'+row.source.split(' · ')[1])">写入近似坐标</button>
       <span v-if="suggestions[index].people">人物 · {{suggestions[index].people}}</span>
       <span v-if="suggestions[index].place">地点 · {{suggestions[index].place}}</span>
       <button v-if="!row.stage&&suggestions[index].stage" @click="row.stage=suggestions[index].stage!.id">归入「{{suggestions[index].stage!.title}}」</button>
      </div>
      <div class="tools">
       <input v-model.trim="row.date" @input="row.manualDate=true" aria-label="经历日期" placeholder="日期待补" maxlength="10">
       <select v-if="stages.length" v-model="row.stage" aria-label="收录去向"><option value="">只存片段箱</option>
        <option v-for="stage in stages" :key="stage.id" :value="stage.id">转入 · {{stage.title}}</option></select>
       <button v-if="!row.files.length&&!row.frozen" @click="split(row,$event)">在光标处拆分</button>
      </div>
      <input v-if="row.stage" v-model="row.title" @input="row.manualTitle=true" class="title" aria-label="经历标题" placeholder="经历标题" maxlength="120">
     </fieldset>
     <details v-if="row.body!==row.original"><summary>核对修改前的内容</summary><p class="original">{{row.original}}</p></details>
     <small v-if="row.error||problem(row)" class="error">{{row.error||problem(row)}}</small>
    </article>
   </div>
   <div v-if="rows.length>limit" class="tools turn">
    <button :disabled="!page" @click="show((page-1)*limit)">上一页</button>{{page+1}} / {{Math.ceil(rows.length/limit)}}
    <button :disabled="(page+1)*limit>=rows.length" @click="show((page+1)*limit)">下一页</button>
   </div>
   <div class="tools finish"><small>其中 {{stats.chapters}} 段将转为章节经历，原片段保留。</small>
    <button class="primary" :disabled="offline||checking||indexError||!stats.count||!active" @click="submit">确认收录 {{stats.count}} 段</button></div>
  </fieldset>
 </template>
</section>
</template>
<style scoped>
.recall{max-width:960px;margin:20px auto 0;line-height:1.7;overflow-wrap:anywhere;color:#173e55;--edge:#bdd4df;padding-bottom:calc(56px + env(safe-area-inset-bottom))}
header,.tools,.source,.years,.photos{display:flex;flex-wrap:wrap;align-items:center;gap:8px 12px}
header,.finish{justify-content:space-between}
h1,.question,strong{font:500 22px/1.6 var(--j-serif,serif);letter-spacing:.04em}
h1{margin:0 0 12px}
fieldset{border:0;min-width:0;padding:0;margin:0}
.capture,article{background:#fffefa;padding:clamp(16px,3vw,32px);box-shadow:0 8px 36px #274f6010;border-top:1px solid var(--edge)}
.leaf{animation:unfold .3s ease-out}
@keyframes unfold{from{opacity:.35;transform:translateY(8px) rotate(-.25deg)}}
@media(prefers-reduced-motion:no-preference){
 .pages .leaf{animation:turn .24s ease-out}
 .pages.backward .leaf{--from:-16px}
 @keyframes turn{from{opacity:.4;transform:translateX(var(--from,16px)) rotateY(3deg)}}
}
@media(prefers-reduced-motion:reduce){.leaf{animation:none}}
@media(pointer:coarse){textarea:focus{max-height:38dvh}.pages{overflow-x:clip}}
small,p{display:block;margin:8px 0;color:#456376}
small{font-size:14px}
button,.pick,select,input,textarea{font:inherit;font-size:16px;color:inherit;box-sizing:border-box;max-width:100%;min-width:0}
button,.pick,select,input:not([type=checkbox]){min-height:44px;padding:6px 12px;background:transparent;border:1px solid var(--edge);border-radius:8px}
button,.pick,.source,select,summary{cursor:pointer}
button:hover,.pick:hover{background:#eef7fa}
.tabs{border-bottom:1px solid var(--edge);gap:4px}
.tabs button{border:none;border-radius:0;padding:6px 8px}
.tabs [aria-pressed=true]{box-shadow:inset 0 -3px #256980;color:#105873;font-weight:bold}
.pick{position:relative;display:inline-flex;align-items:center;overflow:hidden}
.pick input{position:absolute;inset:0;opacity:0;width:100%;cursor:pointer}
.pick:focus-within,:focus-visible:not(div){outline:3px solid #34759b;outline-offset:2px}
:focus{scroll-margin-block:112px}
div[tabindex]{outline:none}
.primary,.primary:hover{background:#1c5267;color:#fff;border-color:transparent;padding-inline:22px}
button:disabled{opacity:.54;cursor:default}
textarea{display:block;width:100%;resize:vertical;line-height:32px;background:repeating-linear-gradient(transparent 0 31px,#dce6e9 31px 32px);border:none;padding:0 4px;margin:16px 0;font-family:var(--j-serif,serif)}
.clear{margin-inline-start:auto;color:#80502d;border:0;font-size:14px}
.clues,.attach{margin-bottom:12px;font-size:14px;color:#456376}
.clues:empty{display:none}
.attach button,.clues button{white-space:normal;overflow-wrap:anywhere;text-align:left}
.feedback{margin:16px 0}
.tools select{width:auto}.receipt{border-left:3px solid #39768a;padding:4px 16px 12px;margin-bottom:20px;background:#e9f3f5}.summary{padding:16px 0;border-block:1px solid var(--edge);margin-bottom:16px}
.years{font-size:14px;color:#335b72;max-height:112px;overflow:auto}
.pages{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:16px;margin:20px 0}
.source{min-height:44px;font-weight:500}
.source input{accent-color:#1c5267;width:20px;height:20px}
.source b{color:#814a24;font-size:14px}
article input:not([type=checkbox]){width:140px}
article select{flex:1 1 140px}
article input.title:not([type=checkbox]){margin-top:12px;width:100%}
.original{white-space:pre-wrap}
.error{color:#923721}
.turn{justify-content:center}
.finish{padding-top:16px;border-top:1px solid var(--edge);margin-top:16px}
@media(max-width:760px){.pages{grid-template-columns:minmax(0,1fr)}.finish button{width:100%}.tabs button{font-size:15px;padding-inline:4px}.tools{gap:8px}}
</style>
