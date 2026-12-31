<script setup lang="ts">
import {computed,nextTick,onBeforeUnmount,ref,watch} from 'vue';
import {api,ApiError,type FragmentDetail,type Stage} from '../services/api';
import {candidate,collect,combine,duplicates,passages,problem,summarize,type Candidate,type RecallWork} from './recall';
import {inspectShot,photoGroups,readNotes} from './recallFiles';
import RecallPhoto from './RecallPhoto.vue';

const props=defineProps<{work:RecallWork;existing:FragmentDetail[];stages:Stage[];active:boolean}>();
const emit=defineEmits<{busy:[value:boolean];auth:[]}>();
const work=props.work,rows=work.rows;
const tabs=['通话与旧文','旧照片','每日一问'];
const questions=[
 '小时候回家的那条路上，有什么一直没变？','第一次独自出远门，你在路上看到了什么？',
 '谁曾在你最需要的时候，替你做了一件小事？','翻开旧相册，你最想回到哪一顿饭？',
 '有没有一个当时很小、后来却改变了你的决定？','第一次靠自己赚到钱，你拿它做了什么？',
 '如果能再听一次某个人的声音，你想听哪句话？','哪一间住过的屋子，你还记得它的气味？',
];
const tab=ref(0),page=ref(0),message=ref(''),warnings=ref<string[]>([]),busy=ref(false),paused=ref(false);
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
onBeforeUnmount(()=>{alive=false;emit('busy',false);});
function show(index:number,top=false){
 page.value=Math.floor(index/limit);
 nextTick(()=>(top?preview:paper).value?.focus());
}
function checkDuplicates(){duplicates(rows,props.existing);}
function append(items:Candidate[]){
 if(!items.length){message.value='没有找到可整理的正文。';return false;}
 if(rows.length+items.length>2000){message.value='一次预览最多 2000 段，请将原文分批整理。';return false;}
 const start=rows.length;
 rows.push(...items);checkDuplicates();show(start,true);
 message.value='加入预览 '+items.length+' 段。请核对日期和勾选范围。';return true;
}
function addText(){
 if(work.text.length>1000000){message.value='请将原文分为每次 100 万字以内。';return;}
 try{
  const parts=passages(work.text,2000-rows.length);
  if(append(parts.map(p=>candidate(p,'粘贴原文'))))work.text='';
 }catch{message.value='每批最多 2000 段，请将原文分批整理。';}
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
     const parts=passages(text);
     if(!parts.length||items.length+rows.length+parts.length>2000)throw new Error('正文为空或超过 2000 段，请分批整理。');
     items.push(...parts.map(p=>candidate(p,file.name)));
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
 for(const row of rows)if(!row.done)row.selected=speaker!==null&&!row.duplicate&&(!speaker||speaker===row.speaker);
}
function merge(){
 if(!mergeable.value)return;
 const parts=selected.value,index=rows.indexOf(parts[0]);
 const merged=combine(parts);
 if(!merged)return;
 if(!window.confirm('合并勾选的 '+parts.length+' 段，按预览顺序保留文字和照片。日期不同时会留空，去向不同时只存片段箱。继续吗？'))return;
 for(const part of parts.slice(1))rows.splice(rows.indexOf(part),1);
 rows.splice(index,1,merged);checkDuplicates();show(index);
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
 const at=area.selectionStart,parts=[row.body.slice(0,at),row.body.slice(at)];
 if(parts.some(p=>!p.trim())||rows.length>=2000){message.value='请先在正文中间点一下分段位置，每批最多 2000 段。';return;}
 const index=rows.indexOf(row);
 rows.splice(index,1,...parts.map(body=>({...candidate({body,speaker:row.speaker},row.source),stage:row.stage})));
 checkDuplicates();show(index);
}
function setStage(event:Event){
 const field=event.target as HTMLSelectElement;
 for(const row of selected.value)if(!row.frozen)row.stage=field.value;
 field.selectedIndex=0;
}
async function submit(){
 if(busy.value||!props.active||!selected.value.length)return;
 const batch=selected.value;
 const invalid=batch.find(r=>problem(r));
 if(invalid){message.value='请先检查标记的正文和日期。';show(rows.indexOf(invalid),true);return;}
 const s=stats.value;
 if(!window.confirm('收录 '+s.count+' 段文字、'+s.photos+' 张原图到当前账号的片段箱，其中 '+s.chapters+' 段还会转成章节经历。确认继续吗？'))return;
 paused.value=false;setBusy(true);preview.value?.focus();
 let current:Candidate|undefined,wasFrozen=false;
 try{
  const session=await api.session();
  if(session.username!==work.owner){emit('auth');return;}
  for(const [index,row] of batch.entries()){
   if(!running())break;
   current=row;wasFrozen=row.frozen;row.error='';message.value='收录中 · '+(index+1)+' / '+batch.length;
   await collect(row,api,running);
  }
  message.value=paused.value?'已暂停。核对后可以继续收录。':'已完成本批收录，可在片段箱查看原文。';
 }catch(reason){
  if(!alive)return;
  const msg=reason instanceof Error?reason.message:'保存失败';
  const status=reason instanceof ApiError?reason.status:0;
  if(current){
   current.error=(current.saved?'原文已存入片段箱，转换尚未确认。':'')+msg;
   if(!wasFrozen&&!current.saved&&[400,413,415,422].includes(status))current.frozen=false;
   show(rows.indexOf(current),true);
  }
  message.value='收录已暂停。'+msg+' 核对后可重试，或取消勾选出错项。';
  if(status===401||status===403)emit('auth');
 }finally{setBusy(false);}
}
</script>
<template>
<section class="recall" aria-label="拾忆">
 <header><h1>拾忆</h1><a class="j-text-link" href="#/fragments">片段箱 ↗</a></header>
 <fieldset :disabled="busy" class="capture">
  <div class="tools tabs"><button v-for="(name,i) in tabs" :key="name" :aria-pressed="tab===i" @click="tab=i">{{name}}</button></div>
  <div :key="tab" class="leaf">
   <template v-if="tab===0">
    <p>把和 Dot 的整段对话贴在这里。按说话人、空行分段，默认跳过标明 Dot 的提问。</p>
    <textarea v-model="work.text" aria-label="通话或旧文全文" rows="5" placeholder="Dot：你还记得第一次出远门吗？&#10;我：2018 年夏天，我坐上了去海边的火车。"></textarea>
    <div class="tools"><button class="primary" :disabled="!work.text.trim()" @click="addText">整理全文</button>
     <label class="pick">选择文档<input type="file" multiple accept=".txt,.md,.markdown,.srt,.vtt,.docx" @change="filesChosen($event,false)"></label>
     <small>TXT · Markdown · SRT · VTT · Word (.docx)</small></div>
   </template>
   <template v-else-if="tab===1">
    <p>按原图里的拍摄日和大致坐标分组，每段最多 6 张。没有日期的照片留空，等你来补。</p>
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
  <small>预览只留在本页，刷新后会清除。确认收录时才上传勾选的内容。</small>
 </fieldset>
 <div ref="preview" tabindex="-1" class="feedback">
  <p role="status">{{message}}</p><button v-if="busy" :disabled="paused" @click="paused=true">{{paused?'正在暂停…':'暂停'}}</button>
  <details v-if="warnings.length" open><summary>{{warnings.length}} 个文件未加入</summary><p v-for="(warning,i) in warnings" :key="i">{{warning}}</p></details>
 </div>
 <template v-if="rows.length">
  <div class="summary">
   <strong>已选 {{stats.count}} / {{rows.length}} 段 · {{stats.photos}} 张照片</strong>
   <p>疑似重复 {{stats.repeated}} 段 · 已选中 {{stats.unknown}} 段时间待补</p>
   <div class="years"><span v-for="[year,count] in stats.years" :key="year">{{year}} 年 · {{count}} 段</span></div>
  </div>
  <div v-if="stats.done" class="receipt">
   <p>已收录 {{stats.done}} 段、{{stats.savedPhotos}} 张照片，其中 {{stats.savedEntries}} 段已转为经历。</p>
   <div class="years"><span v-for="[label,count] in stats.savedYears" :key="label">{{label}} · {{count}} 段</span></div>
  </div>
  <fieldset :disabled="busy">
   <div class="tools">
    <button @click="choose('')">选全部非重复</button><button @click="choose(null)">取消全选</button>
    <select v-if="speakers.length" aria-label="按说话人勾选" @change="choose(($event.target as HTMLSelectElement).value);($event.target as HTMLSelectElement).selectedIndex=0">
     <option disabled selected>按说话人勾选</option><option v-for="name in speakers" :key="name" :value="name">只选 {{name}}</option>
    </select>
    <button :disabled="!mergeable" @click="merge">合并所选片段</button>
    <select v-if="stages.length" aria-label="批量选择去向" @change="setStage">
     <option disabled selected>批量选择去向</option><option value="">只存片段箱</option><option v-for="stage in stages" :key="stage.id" :value="stage.id">{{stage.title}}</option>
    </select>
   </div>
   <small>日期仅供核对，可填年、年月、完整日期或留空。疑似重复按本批及片段箱正文比对。可合并文字和照片，最多 6 张。拆分文字会重新建议日期。</small>
   <div ref="paper" tabindex="-1" class="pages">
    <article v-for="(row,index) in visible" :key="row.key" class="leaf">
     <label class="source"><input type="checkbox" v-model="row.selected" :disabled="row.done">
      {{page*limit+index+1}} · {{row.speaker||row.source}}
      <b v-if="row.done">{{row.saved?.fragment.convertedEntryId?'已转为经历':'已收录'}}</b>
      <b v-else-if="row.duplicate">疑似重复</b><b v-else-if="row.frozen">待核对</b>
     </label>
     <div v-if="row.files.length" class="photos"><div v-for="(file,position) in row.files" :key="position">
      <RecallPhoto :file="file"/>
      <button v-if="row.files.length>1&&!row.frozen" :disabled="rows.length>=2000" :aria-label="'单独分出 '+file.name" @click="separatePhoto(row,position)">单独分出</button>
     </div></div>
     <fieldset :disabled="row.frozen">
      <textarea v-model="row.body" aria-label="片段正文" rows="3" maxlength="10000" @change="checkDuplicates"></textarea>
      <div class="tools">
       <input v-model.trim="row.date" aria-label="经历日期" placeholder="日期待补" maxlength="10">
       <select v-if="stages.length" v-model="row.stage" aria-label="收录去向"><option value="">只存片段箱</option>
        <option v-for="stage in stages" :key="stage.id" :value="stage.id">转入 · {{stage.title}}</option></select>
       <button v-if="!row.files.length&&!row.frozen" @click="split(row,$event)">在光标处拆分</button>
      </div>
      <input v-if="row.stage" v-model="row.title" class="title" aria-label="经历标题" placeholder="经历标题" maxlength="120">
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
    <button class="primary" :disabled="!stats.count||!active" @click="submit">确认收录 {{stats.count}} 段</button></div>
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
@media(prefers-reduced-motion:reduce){.leaf{animation:none}}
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
