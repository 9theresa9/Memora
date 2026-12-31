import type {Category, DatePrecision, Entry, EntryForm, Stage, StageForm, Home, EntryDetail, StageDetail, EntryPage, Review, FragmentDetail, FragmentForm, FragmentConversionForm, Topic, TopicDetail, TopicForm, Reflection} from '../services/api';

export const categories: readonly {value: Category; label: string}[] = [
  {value:'WORK',label:'工作与事业'},{value:'GROWTH',label:'学习与成长'},
  {value:'TRAVEL',label:'旅行与远方'},{value:'RELATIONSHIPS',label:'人与关系'},
  {value:'DAILY',label:'日常生活'},{value:'MILESTONE',label:'重要转折'},
];
export const precisions: readonly {value: DatePrecision; label: string}[] = [
  {value:'DAY',label:'记得这一天'},{value:'MONTH',label:'只记得月份'},
  {value:'YEAR',label:'只记得年份'},{value:'UNKNOWN',label:'时间记不清了'},
];
export interface Filters {q?:string;year?:number;category?:Category;stageId?:string;highlight?:boolean;trash?:boolean;page?:number}
export type ListKind='entries'|'timeline'|'trash';
export type Route = {kind:'home'|'recall'|'settings'|'notFound'} | {kind:'review';year?:number} |
  {kind:ListKind;filters:Filters} | {kind:'chapter';id:string} | {kind:'entry';id:string;trash:boolean} |
  {kind:'chapterEditor';id?:string} | {kind:'entryEditor';id?:string;stageId?:string} |
  {kind:'fragments';trash:boolean} | {kind:'topics';id?:string} | {kind:'compare';entryId?:string;reflectionId?:string};
function integer(value:string|null,min:number,max:number):number|undefined {
  if(!value||!/^\d+$/.test(value))return undefined;
  const parsed=Number(value);return Number.isSafeInteger(parsed)&&parsed>=min&&parsed<=max?parsed:undefined;
}
export function parseRoute(hash:string):Route {
  const [path,query='']=hash.replace(/^#/,'').split('?');
  const parts=(path||'/').split('/').filter(Boolean);const p=new URLSearchParams(query);
  if(!parts.length)return {kind:'home'};
  if(parts[0]==='recall'&&parts.length===1)return {kind:'recall'};
  if(parts[0]==='fragments'&&parts.length===1)return {kind:'fragments',trash:p.get('trash')==='true'};
  if(parts[0]==='topics'&&parts.length<=2)return {kind:'topics',id:parts[1]};
  if(parts[0]==='compare'&&parts.length===1)return {kind:'compare',entryId:p.get('entry')||undefined,reflectionId:p.get('reflection')||undefined};
  if(parts[0]==='write'&&parts.length===1)return {kind:'entryEditor',id:p.get('id')||undefined,stageId:p.get('chapter')||undefined};
  if(parts[0]==='chapters'){
    if(parts[1]==='new'&&parts.length===2)return {kind:'chapterEditor'};
    if(parts[1]&&parts.length===3&&parts[2]==='edit')return {kind:'chapterEditor',id:parts[1]};
    if(parts[1]&&parts.length===2)return {kind:'chapter',id:parts[1]};
  }
  if(parts[0]==='entries'&&parts[1]&&parts.length===2)return {kind:'entry',id:parts[1],trash:p.get('trash')==='true'};
  if(['entries','timeline','trash'].includes(parts[0])&&parts.length===1){
    const kind=parts[0] as ListKind;const category=p.get('category');
    return {kind,filters:{q:(p.get('q')||'').slice(0,200),year:integer(p.get('year'),1,9999),category:categories.some(c=>c.value===category)?category as Category:undefined,stageId:p.get('stageId')||'',highlight:p.get('highlight')==='true',trash:kind==='trash',page:integer(p.get('page'),0,100000)??0}};
  }
  if(parts[0]==='review'&&parts.length===1)return {kind:'review',year:integer(p.get('year'),1,9999)};
  if(parts[0]==='settings'&&parts.length===1)return {kind:'settings'};
  return {kind:'notFound'};
}
export function routeHash(kind:ListKind,filters:Filters):string {
  const p=new URLSearchParams();
  if(filters.q)p.set('q',filters.q);if(filters.year)p.set('year',String(filters.year));
  if(filters.category)p.set('category',filters.category);if(filters.stageId)p.set('stageId',filters.stageId);
  if(filters.highlight)p.set('highlight','true');if(filters.page)p.set('page',String(filters.page));
  return `#/${kind}${p.size?'?'+p.toString():''}`;
}
export function canLeave(dirty:boolean,busy:boolean,confirm:()=>boolean):boolean {return !busy&&(!dirty||confirm());}
// One short-lived in-memory directory. An invalidated request cannot repopulate it.
export function createStageDirectory(read:()=>Promise<Stage[]>,now=()=>performance.now()){
 let cached:Stage[]|undefined,pending:Promise<Stage[]>|undefined,expires=0;
 function clear(){cached=undefined;pending=undefined;expires=0;}
 function remember(rows:Stage[]){pending=undefined;cached=rows;expires=now()+15000;}
 function load(){
  if(cached&&now()<expires)return Promise.resolve(cached);
  if(pending)return pending;
  const request=read();
  pending=request;
  request.then(rows=>{if(pending===request)remember(rows);},()=>{if(pending===request)clear();});
  return request;
 }
 return {load,remember,clear};
}
// Only navigation reads share this controller. Saves and the shared chapter
// directory have separate lifetimes. The generation also protects slow adapters
// that ignore cancellation or have already decoded a response.
export function createReadFence(){
 let generation=0;
 let controller:AbortController|undefined;
 function invalidate(){
  generation++;
  controller?.abort();
  controller=undefined;
 }
 return {
  next(){invalidate();controller=new AbortController();return generation;},
  get signal(){return controller?.signal;},
  current:(value:number)=>value===generation,
  invalidate
 };
}
export function dateInput(date:string|null,precision:DatePrecision|string):string {return precision==='UNKNOWN'||!date?'':date.slice(0,precision==='YEAR'?4:precision==='MONTH'?7:10);}
export function changeDatePrecision(input:string,precision:DatePrecision):string {const n=precision==='DAY'?10:precision==='MONTH'?7:precision==='YEAR'?4:0;return input.length>=n?input.slice(0,n):'';}
export function canonicalDate(input:string,precision:DatePrecision):string|null {
  if(precision==='UNKNOWN')return null;
  if(precision==='YEAR'){if(!/^\d{4}$/.test(input)||Number(input)<1)throw new Error('请填写 0001 到 9999 之间的年份。');return `${input}-01-01`;}
  if(precision==='MONTH'){if(!/^\d{4}-(0[1-9]|1[0-2])$/.test(input)||Number(input.slice(0,4))<1)throw new Error('请填写有效的年份与月份。');return `${input}-01`;}
  if(!/^\d{4}-\d{2}-\d{2}$/.test(input)||Number(input.slice(0,4))<1)throw new Error('请填写有效日期，或选择「时间记不清了」。');
  const d=new Date(input+'T12:00:00Z');if(!Number.isFinite(d.valueOf())||d.toISOString().slice(0,10)!==input)throw new Error('请填写有效日期。');return input;
}
export interface EntryAttempt {kind:'entry';id?:string;form:Readonly<EntryForm>;files:readonly File[];filesUnavailable?:boolean;fingerprint:string;uncertain:boolean}
export interface StageAttempt {kind:'chapter';id?:string;form:Readonly<StageForm>;fingerprint:string;uncertain:boolean}
export type DraftAttempt=EntryAttempt|StageAttempt;
export interface EntryDraft {kind:'entry';id?:string;form:EntryForm;date:string;files:File[];existingPhotos:number;initial:string;attempt?:EntryAttempt}
export interface StageDraft {kind:'chapter';id?:string;form:StageForm;startYear:string;endYear:string;initial:string;attempt?:StageAttempt}
export type Draft=EntryDraft|StageDraft;
function draftSnapshot(draft:Draft):string {return JSON.stringify(draft.kind==='entry'?{form:draft.form,date:draft.date}: {form:draft.form,startYear:draft.startYear,endYear:draft.endYear});}
export function createEntryDraft(entry?:Entry,stageId='',submissionKey:string=crypto.randomUUID(),photoCount=0):EntryDraft {
  const form:EntryForm={stageId:entry?.stageId||stageId,title:entry?.title||'',body:entry?.body||'',feelings:entry?.feelings||'',occurredOn:entry?.occurredOn||null,precision:(entry?.precision||'DAY') as DatePrecision,category:(entry?.category||'DAILY') as Category,mood:entry?.mood||'',place:entry?.place||'',tags:entry?.tags||'',highlight:entry?.highlight||false,version:entry?.version||0,submissionKey};
  const draft:EntryDraft={kind:'entry',id:entry?.id,form,date:dateInput(form.occurredOn,form.precision),files:[],existingPhotos:photoCount,initial:''};
  draft.initial=draftSnapshot(draft);return draft;
}
export function createStageDraft(stage?:Stage,submissionKey:string=crypto.randomUUID()):StageDraft {
  const form:StageForm={title:stage?.title||'',summary:stage?.summary||'',startYear:stage?.startYear??null,endYear:stage?.endYear??null,ongoing:stage?.ongoing??true,version:stage?.version||0,submissionKey};
  const draft:StageDraft={kind:'chapter',id:stage?.id,form,startYear:stage?.startYear?.toString()||'',endYear:stage?.endYear?.toString()||'',initial:''};draft.initial=draftSnapshot(draft);return draft;
}
export function isDraftDirty(draft:Draft|null):boolean {return !!draft&&(!!draft.attempt?.uncertain||draftSnapshot(draft)!==draft.initial||(draft.kind==='entry'&&draft.files.length>0));}
export function entryPayload(draft:EntryDraft):EntryForm {return {...draft.form,occurredOn:canonicalDate(draft.date,draft.form.precision)};}
export function stagePayload(draft:StageDraft):StageForm {
  const year=(value:string):number|null=>{if(!value)return null;const n=integer(value,1,9999);if(n===undefined)throw new Error('年份需要在 1 到 9999 之间。');return n;};
  const startYear=year(draft.startYear),endYear=draft.form.ongoing?null:year(draft.endYear);
  if(startYear!==null&&endYear!==null&&endYear<startYear)throw new Error('结束年份不能早于开始年份。');
  return {...draft.form,startYear,endYear};
}
export interface ReflectionAttempt {payload:Readonly<{kind:'entry'|'chapter';id:string;body:string;submissionKey:string}>;uncertain:boolean}
export interface ReflectionDraft {kind:'entry'|'chapter';id:string;title:string;body:string;submissionKey:string;attempt?:ReflectionAttempt}
export interface PrivateState {username:string|null;home:Home|null;stages:Stage[];entry:EntryDetail|null;chapter:StageDetail|null;page:EntryPage|null;review:Review|null;draft:Draft|null;reflection:ReflectionDraft|null;draftOwner:string|null;fragments:FragmentDetail[];topics:Topic[];topic:TopicDetail|null;memoryDraft:MemoryDraft|null;conversion:ConversionDraft|null;candidates:EntryPage|null;memoryConflict:FragmentDetail|TopicDetail|null}
export function createPrivateState():PrivateState {return {username:null,home:null,stages:[],entry:null,chapter:null,page:null,review:null,draft:null,reflection:null,draftOwner:null,fragments:[],topics:[],topic:null,memoryDraft:null,conversion:null,candidates:null,memoryConflict:null};}
export function clearPrivateState(state:PrivateState,retainDraft:boolean):void {
  state.draftOwner=retainDraft?(state.username||state.draftOwner):null;
  state.username=null;state.home=null;state.stages=[];state.entry=null;state.chapter=null;state.page=null;state.review=null;state.fragments=[];state.topics=[];state.topic=null;state.candidates=null;state.memoryConflict=null;
  if(!retainDraft||!isDraftDirty(state.draft))state.draft=null;
  if(!retainDraft||!hasReflectionDraft(state.reflection))state.reflection=null;
  if(!retainDraft||!isMemoryDirty(state.memoryDraft))state.memoryDraft=null;
  if(!retainDraft||!isMemoryDirty(state.conversion))state.conversion=null;
  if(!state.draft&&!state.reflection&&!state.memoryDraft&&!state.conversion)state.draftOwner=null;
}
export function resumeForUser(state:PrivateState,username:string):void {
  if(state.draftOwner&&state.draftOwner!==username){state.draft=null;state.reflection=null;state.memoryDraft=null;state.conversion=null;}
  state.username=username;state.draftOwner=username;
}
export function reflectionTargetHash(path:string):string {const match=/^\/(stages|entries)\/([^/#?]+)(?:#reflections-heading)?$/.exec(path);return match?`#/${match[1]==='stages'?'chapters':'entries'}/${match[2]}`:'#/';}
export function stageYears(stage:Stage):string {return `${stage.startYear??'起始年份未记'} — ${stage.ongoing?'至今':stage.endYear??'结束年份未记'}`;}
export function chooseCover<T extends {ongoing:boolean}>(stages:readonly T[]):T|undefined {return [...stages].reverse().find(stage=>stage.ongoing)||stages.at(-1);}
export function choosePhotoFiles(current:readonly File[],candidate:readonly File[],existing:number):{files:File[];error:string} {
 let error='';
 if(candidate.length+existing>6)error=`每段经历最多放 6 张照片，目前已有 ${existing} 张。`;
 else if(candidate.some(file=>file.size>8*1024*1024))error='单张照片不能超过 8 MiB。';
 else if(candidate.some(file=>!['image/jpeg','image/png','image/heic','image/heif'].includes(file.type.toLowerCase())&&!((!file.type||file.type==='application/octet-stream')&&/\.hei[cf]$/i.test(file.name))))error='请选择 JPEG、PNG 或 HEIC/HEIF 照片。';
 return {files:[...(error?current:candidate)],error:error?`${error} 这次选择未加入，之前选好的照片仍会保留。`:''};
}
export interface PrivacyGate {status:'verified'|'locked'|'checking'|'blocked';generation:number}
export function createPrivacyGate():PrivacyGate {return {status:'verified',generation:0};}
export function lockPrivateScreen(gate:PrivacyGate):void {gate.generation++;gate.status='locked';}
export function beginSessionCheck(gate:PrivacyGate):number {gate.status='checking';return ++gate.generation;}
export function finishSessionCheck(gate:PrivacyGate,generation:number,verified:boolean):boolean {if(gate.generation!==generation)return false;gate.status=verified?'verified':'blocked';return true;}
export function isSessionExpired(status:number,context:'archive'|'login'):boolean {return status===401&&context==='archive';}
export function favoriteNeedsRefresh(route:Route,highlight:boolean):boolean {return route.kind==='review'||((route.kind==='entries'||route.kind==='timeline')&&!!route.filters.highlight&&!highlight);}

/** A stable idempotency key belongs to exactly one immutable attempted payload. */
export function captureDraftAttempt(draft:Draft):DraftAttempt {
 if(draft.attempt)return draft.attempt;
 if(draft.kind==='entry'){
  const attempt:EntryAttempt={kind:'entry',id:draft.id,form:Object.freeze(entryPayload(draft)),files:Object.freeze([...draft.files]),fingerprint:draftSnapshot(draft),uncertain:false};
  draft.attempt=attempt;return attempt;
 }
 const attempt:StageAttempt={kind:'chapter',id:draft.id,form:Object.freeze(stagePayload(draft)),fingerprint:draftSnapshot(draft),uncertain:false};
 draft.attempt=attempt;return attempt;
}
export function ambiguousOutcome(status?:number):boolean {return status===undefined||status===0||status>=500;}
export function failDraftAttempt(draft:Draft,status?:number):void {
 if(!draft.attempt)return;
 if(ambiguousOutcome(status))draft.attempt.uncertain=true;
 else if(!draft.attempt.uncertain&&!(draft.kind==='chapter'&&draft.id&&status===409))delete draft.attempt;
}
export function draftChangedSinceAttempt(draft:Draft,attempt:DraftAttempt):boolean {
 return draft.kind!==attempt.kind||draft.id!==attempt.id||draftSnapshot(draft)!==attempt.fingerprint||
  (draft.kind==='entry'&&attempt.kind==='entry'&&(draft.files.length!==attempt.files.length||draft.files.some((file,index)=>file!==attempt.files[index])));
}
/** Once creation is confirmed, retain later changes as an edit of that exact record. */
export function retainLaterDraftChanges(draft:Draft,attempt:DraftAttempt,result:EntryDetail|StageDetail):void {
 if(draft.kind==='entry'&&attempt.kind==='entry'&&'entry' in result){
  const baseline=createEntryDraft(result.entry,'',undefined,result.photos.length);
  draft.id=result.entry.id;draft.form.version=result.entry.version;draft.form.submissionKey=baseline.form.submissionKey;
  draft.existingPhotos=result.photos.length;draft.files=draft.files.filter(file=>!attempt.files.includes(file));draft.initial=baseline.initial;delete draft.attempt;
 }else if(draft.kind==='chapter'&&attempt.kind==='chapter'&&'stage' in result){
  const baseline=createStageDraft(result.stage);
  draft.id=result.stage.id;draft.form.version=result.stage.version;draft.form.submissionKey=baseline.form.submissionKey;draft.initial=baseline.initial;delete draft.attempt;
 }
}
export function hasReflectionDraft(draft:ReflectionDraft|null):boolean {return !!draft&&(!!draft.attempt?.uncertain||!!draft.body.trim());}
export function captureReflectionAttempt(draft:ReflectionDraft):ReflectionAttempt {
 if(!draft.attempt)draft.attempt={payload:Object.freeze({kind:draft.kind,id:draft.id,body:draft.body,submissionKey:draft.submissionKey}),uncertain:false};
 return draft.attempt;
}
export function failReflectionAttempt(draft:ReflectionDraft,status?:number):void {
 if(!draft.attempt)return;
 if(ambiguousOutcome(status))draft.attempt.uncertain=true;
 else if(!draft.attempt.uncertain)delete draft.attempt;
}
export function reflectionChangedSinceAttempt(draft:ReflectionDraft,attempt:ReflectionAttempt):boolean {
 const sent=attempt.payload;return draft.kind!==sent.kind||draft.id!==sent.id||draft.body!==sent.body||draft.submissionKey!==sent.submissionKey;
}
export function confirmReflectionChanges(draft:ReflectionDraft):void {delete draft.attempt;draft.submissionKey=crypto.randomUUID();}

export interface FragmentAttempt {kind:'fragment';id?:string;form:Readonly<FragmentForm>;files:readonly File[];filesUnavailable?:boolean;fingerprint:string;uncertain:boolean}
export interface TopicAttempt {kind:'topic';id?:string;form:Readonly<TopicForm>;fingerprint:string;uncertain:boolean}
export interface ConversionAttempt {kind:'conversion';id:string;form:Readonly<FragmentConversionForm>;fingerprint:string;uncertain:boolean}
export type MemoryAttempt=FragmentAttempt|TopicAttempt;
export interface FragmentDraft {kind:'fragment';id?:string;form:FragmentForm;date:string;files:File[];existingPhotos:number;heldFiles:File[];initial:string;attempt?:FragmentAttempt}
export interface TopicDraft {kind:'topic';id?:string;form:TopicForm;initial:string;attempt?:TopicAttempt}
export interface ConversionDraft {kind:'conversion';id:string;form:FragmentConversionForm;initial:string;attempt?:ConversionAttempt}
export type MemoryDraft=FragmentDraft|TopicDraft;
function memorySnapshot(draft:MemoryDraft|ConversionDraft):string {return JSON.stringify(draft.kind==='fragment'?{form:draft.form,date:draft.date}:draft.form);}
export function createFragmentDraft(detail?:FragmentDetail,submissionKey:string=crypto.randomUUID()):FragmentDraft {
 const f=detail?.fragment,form:FragmentForm={body:f?.body||'',occurredOn:f?.occurredOn??null,precision:f?.precision||'UNKNOWN',version:f?.version??0,submissionKey};
 const draft:FragmentDraft={kind:'fragment',id:f?.id,form,date:dateInput(form.occurredOn,form.precision),files:[],existingPhotos:detail?.photos.length||0,heldFiles:[],initial:''};
 draft.initial=memorySnapshot(draft);return draft;
}
export function createTopicDraft(detail?:TopicDetail,submissionKey:string=crypto.randomUUID()):TopicDraft {
 const t=detail?.topic,draft:TopicDraft={kind:'topic',id:t?.id,form:{title:t?.title||'',description:t?.description||'',entryIds:detail?.entries.map(e=>e.entryId)||[],version:t?.version??0,submissionKey},initial:''};
 draft.initial=memorySnapshot(draft);return draft;
}
export function createConversionDraft(detail:FragmentDetail,submissionKey:string=crypto.randomUUID()):ConversionDraft {
 const draft:ConversionDraft={kind:'conversion',id:detail.fragment.id,form:{version:detail.fragment.version,submissionKey,stageId:'',title:'',feelings:''},initial:''};draft.initial=memorySnapshot(draft);return draft;
}
export function isMemoryDirty(draft:MemoryDraft|ConversionDraft|null):boolean {return !!draft&&(!!draft.attempt?.uncertain||memorySnapshot(draft)!==draft.initial||(draft.kind==='fragment'&&(draft.files.length>0||draft.heldFiles.length>0)));}
export function captureMemoryAttempt(draft:MemoryDraft):MemoryAttempt {
 if(draft.attempt)return draft.attempt;
 if(draft.kind==='fragment')return draft.attempt={kind:'fragment',id:draft.id,form:Object.freeze({...draft.form,occurredOn:canonicalDate(draft.date,draft.form.precision)}),files:Object.freeze([...draft.files]),fingerprint:memorySnapshot(draft),uncertain:false};
 const form={...draft.form,entryIds:[...draft.form.entryIds]};Object.freeze(form.entryIds);
 return draft.attempt={kind:'topic',id:draft.id,form:Object.freeze(form),fingerprint:memorySnapshot(draft),uncertain:false};
}
export function captureConversionAttempt(draft:ConversionDraft):ConversionAttempt {
 return draft.attempt??(draft.attempt={kind:'conversion',id:draft.id,form:Object.freeze({...draft.form}),fingerprint:memorySnapshot(draft),uncertain:false});
}
export function failMemoryAttempt(draft:MemoryDraft|ConversionDraft,status?:number):void {
 if(!draft.attempt)return;if(ambiguousOutcome(status))draft.attempt.uncertain=true;else if(!draft.attempt.uncertain)delete draft.attempt;
}
export function memoryChangedSinceAttempt(draft:MemoryDraft|ConversionDraft,attempt:MemoryAttempt|ConversionAttempt):boolean {
 return draft.kind!==attempt.kind||draft.id!==attempt.id||memorySnapshot(draft)!==attempt.fingerprint||
  (draft.kind==='fragment'&&attempt.kind==='fragment'&&(draft.files.length!==attempt.files.length||draft.files.some((f,i)=>f!==attempt.files[i])));
}
export function retainMemoryChanges(draft:MemoryDraft,attempt:MemoryAttempt,result:FragmentDetail|TopicDetail):void {
 if(draft.kind==='fragment'&&attempt.kind==='fragment'&&'fragment' in result){const fresh=createFragmentDraft(result);draft.id=result.fragment.id;draft.form.version=result.fragment.version;draft.form.submissionKey=fresh.form.submissionKey;draft.existingPhotos=result.photos.length;draft.files=draft.files.filter(f=>!attempt.files.includes(f));draft.initial=fresh.initial;delete draft.attempt;}
 if(draft.kind==='topic'&&attempt.kind==='topic'&&'topic' in result){const fresh=createTopicDraft(result);draft.id=result.topic.id;draft.form.version=result.topic.version;draft.form.submissionKey=fresh.form.submissionKey;draft.initial=fresh.initial;delete draft.attempt;}
}
export function selectComparisonReflection(reflections:readonly Reflection[],id?:string):Reflection|null {
 return id?reflections.find(r=>r.id===id)||null:reflections.at(-1)||null;
}

export function asEntryCards(entries?: readonly Entry[]): EntryDetail[] {
  return entries?.map(entry=>({entry,photos:[],removedPhotos:[],reflections:[]}))??[];
}

export function applyArchiveDetail(state: PrivateState, data: EntryDetail|StageDetail): void {
  if('stage' in data){
    if(state.chapter?.stage.id===data.stage.id)state.chapter=data;
    return;
  }
  const entry=data.entry;
  const replace=(items:Entry[])=>items.map(item=>item.id===entry.id?entry:item);
  if(state.entry?.entry.id===entry.id)state.entry=data;
  if(state.page)state.page={...state.page,items:state.page.items.map(item=>item.entry.id===entry.id?data:item)};
  if(state.chapter)state.chapter={...state.chapter,entries:replace(state.chapter.entries)};
  if(state.home)state.home={...state.home,recentEntries:replace(state.home.recentEntries)};
  if(state.review)state.review={...state.review,entries:replace(state.review.entries)};
}
