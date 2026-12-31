/** Private server recovery. No authentication fields, photo data or browser storage. */
import {ApiError} from '../services/api.ts';
import type {ApiClient,ServerDraft,ServerDraftAttempt,ServerDraftWrite,ServerDraftForm,ServerDraftSummary,ServerDraftKind,EntryDetail,FragmentDetail,TopicDetail} from '../services/api.ts';
import {createEntryDraft,createFragmentDraft,createTopicDraft,dateInput} from './state.ts';
import type {EntryDraft,MemoryDraft} from './state.ts';
export type RecoverableDraft=EntryDraft|MemoryDraft;
const fields:Record<ServerDraftKind,readonly string[]>={entry:['stageId','title','body','feelings','occurredOn','precision','category','mood','place','tags','highlight'],fragment:['body','occurredOn','precision'],topic:['title','description','entryIds']};
function safeForm(kind:ServerDraftKind,form:object,date?:string):ServerDraftForm {
 const result:ServerDraftForm={};for(const key of fields[kind]){const value=(form as Record<string,unknown>)[key];if(typeof value==='string'||typeof value==='boolean'||value===null)result[key]=value;else if(key==='entryIds'&&Array.isArray(value))result[key]=value.filter(v=>typeof v==='string');}
 if(kind!=='topic'&&date!==undefined)result.date=date;return result;
}
export function serializeServerDraft(draft:RecoverableDraft,revision:number):ServerDraftWrite {
 const attempt=draft.attempt;let attemptDate:string|undefined;
 if(attempt&&draft.kind!=='topic'){try{attemptDate=JSON.parse(attempt.fingerprint).date;}catch{/* Canonical date is sufficient if an old fingerprint is unavailable. */}attemptDate??=dateInput('occurredOn' in attempt.form?attempt.form.occurredOn:null,'precision' in attempt.form?attempt.form.precision:'UNKNOWN');}
 return {kind:draft.kind,revision,targetId:draft.id??null,targetVersion:draft.id?draft.form.version:null,submissionKey:draft.form.submissionKey,form:safeForm(draft.kind,draft.form,'date' in draft?draft.date:undefined),attempt:attempt?{submissionKey:attempt.form.submissionKey,targetId:attempt.id??null,targetVersion:attempt.id?attempt.form.version:null,form:safeForm(draft.kind,attempt.form,attemptDate),uncertain:attempt.uncertain,hadFiles:'files' in attempt&&(attempt.files.length>0||attempt.filesUnavailable===true)}:null};
}
function snapshot(draft:RecoverableDraft):string{return JSON.stringify(draft.kind==='topic'?draft.form:{form:draft.form,date:draft.date});}
export function restoreServerDraft(stored:ServerDraft,latest?:EntryDetail|FragmentDetail|TopicDetail):RecoverableDraft {
 const draft:RecoverableDraft=stored.kind==='entry'?createEntryDraft(latest&&'entry' in latest?latest.entry:undefined,'',stored.submissionKey,latest&&'entry' in latest?latest.photos.length:0):stored.kind==='fragment'?createFragmentDraft(latest&&'fragment' in latest?latest:undefined,stored.submissionKey):createTopicDraft(latest&&'topic' in latest?latest:undefined,stored.submissionKey);
 const restoreForm=(form:ServerDraftForm,key:string,version:number|null)=>({...safeForm(stored.kind,form),version:version??0,submissionKey:key});
 draft.id=stored.targetId??undefined;Object.assign(draft.form,restoreForm(stored.form,stored.submissionKey,stored.targetVersion));
 // Raw editor dates stay separate from final-save canonical dates.
 delete (draft.form as unknown as Record<string,unknown>).date;
 if('date' in draft)draft.date=typeof stored.form.date==='string'?stored.form.date:dateInput(draft.form.occurredOn,draft.form.precision);
 if(stored.attempt){const a=stored.attempt;const original=restoreServerDraft({...stored,form:a.form,attempt:null,targetId:a.targetId,targetVersion:a.targetVersion,submissionKey:a.submissionKey});
  const form={...original.form};if('entryIds' in form)Object.freeze(form.entryIds);
  draft.attempt={kind:draft.kind,id:a.targetId??undefined,form:Object.freeze(form),fingerprint:snapshot(original),uncertain:true,...(draft.kind==='topic'?{}:{files:Object.freeze([]),filesUnavailable:a.hadFiles})} as RecoverableDraft['attempt'];
 }
 return draft;
}
function canonical(value:unknown):string {
 if(Array.isArray(value))return '['+value.map(canonical).join(',')+']';
 if(value&&typeof value==='object')return '{'+Object.entries(value).sort(([a],[b])=>a.localeCompare(b)).map(([key,item])=>JSON.stringify(key)+':'+canonical(item)).join(',')+'}';
 return JSON.stringify(value);
}
function confirmsWrite(saved:ServerDraft,id:string,write:ServerDraftWrite):boolean {
 const payload=(value:ServerDraft|ServerDraftWrite)=>({kind:value.kind,targetId:value.targetId,targetVersion:value.targetVersion,submissionKey:value.submissionKey,form:value.form,attempt:value.attempt});
 return saved?.id===id&&saved.revision===write.revision+1&&canonical(payload(saved))===canonical(payload(write));
}
export interface RecoveryState {items:ServerDraftSummary[];status:'idle'|'offline'|'waiting'|'saving'|'saved'|'error'|'conflict';error:string;expiresAt:string;preview:ServerDraft|null;loading:boolean}
export function createRecoveryState():RecoveryState{return {items:[],status:'idle',error:'',expiresAt:'',preview:null,loading:false};}
type DraftApi=Pick<ApiClient,'serverDrafts'|'serverDraft'|'saveServerDraft'|'recoverServerDraft'|'discardServerDraft'>;
type Timer={now?:()=>number;set:(fn:()=>Promise<void>,delay:number)=>unknown;clear:(id:any)=>void};
interface Binding {deferred?:boolean;conflicted?:boolean;offline?:boolean;dirty?:()=>boolean;storedAttempt:ServerDraftAttempt|null;identity:string;draft:RecoverableDraft;id:string;revision:number;last:string;expiresAt:string;closed:boolean;pending?:{write:ServerDraftWrite;fingerprint:string};flight?:Promise<void>}
export function createDraftRecovery(api:DraftApi,state:RecoveryState,onAuthError:(reason:unknown)=>void=()=>{},timer:Timer={set:(fn,delay)=>setTimeout(fn,delay),clear:id=>clearTimeout(id)}){
 let owner:string|null=null,epoch=0,enabled=false,active:Binding|undefined,bindings=new WeakMap<RecoverableDraft,Binding>(),scheduled:unknown;
 const now=timer.now??(()=>performance.now());
 let deadline:number|undefined;
 const cancel=()=>{if(scheduled!==undefined)timer.clear(scheduled);scheduled=undefined;deadline=undefined;};
 const current=(stamp:number)=>!!owner&&stamp===epoch;
 const identity=(draft:RecoverableDraft)=>JSON.stringify([draft.kind,draft.id??null,draft.id?draft.form.version:null,draft.form.submissionKey]);
 const fingerprint=(draft:RecoverableDraft)=>JSON.stringify(serializeServerDraft(draft,0));
 function problem(reason:unknown){state.error=reason instanceof Error?reason.message:'草稿暂存未完成。';state.status=reason instanceof ApiError&&[404,409,410].includes(reason.status)?'conflict':'error';if(reason instanceof ApiError&&[401,403].includes(reason.status))onAuthError(reason);}
 function schedule(){
  if(!owner||!enabled||!active||active.closed||active.flight||active.conflicted)return;
  const start=now();
  deadline??=start+10000;
  if(scheduled!==undefined){
   if(start>=deadline)return; // Do not starve a timer already due.
   timer.clear(scheduled);
  }
  if(state.status!=='offline')state.status='waiting';
  scheduled=timer.set(async()=>{scheduled=undefined;await flush();},Math.min(1200,deadline-start));
 }
 async function persist(b:Binding,stamp:number,throwErrors=false,background=false){
  b.offline=false;
  const pending=b.pending!;state.status='saving';state.error='';
  b.flight=(async()=>{try{const saved=await api.saveServerDraft(b.id,pending.write,background);if(!current(stamp))return;if(!confirmsWrite(saved,b.id,pending.write))throw new ApiError(502,'无法确认草稿响应与本次提交一致，请保留本页内容。');b.revision=saved.revision;b.last=pending.fingerprint;b.expiresAt=saved.expiresAt;b.storedAttempt=saved.attempt??null;b.pending=undefined;
    if(active===b&&!b.closed){state.status='saved';state.expiresAt=saved.expiresAt;state.items=[saved,...state.items.filter(item=>item.id!==saved.id)];}
   }catch(reason){b.offline=reason instanceof ApiError&&reason.status===0;if(reason instanceof ApiError&&[400,409,410,413].includes(reason.status))b.pending=undefined;if(current(stamp)&&active===b&&!b.closed){
     problem(reason);b.conflicted=state.status==='conflict';
    }if(throwErrors)throw reason;}finally{b.flight=undefined;}})();await b.flight;
 }
 async function flush(background=false){
  const b=active,stamp=epoch;
  if(!owner||!enabled||!b||b.closed||b.flight||b.conflicted)return;
  cancel();
  // Keep a failed write immutable until acknowledged. Edits made while the
  // browser knows it is offline need only one snapshot on reconnection.
  if(!b.pending&&!b.revision&&b.dirty&&!b.dirty()){b.deferred=false;state.status='idle';return;}
  if(typeof navigator!=='undefined'&&navigator.onLine===false){
   b.deferred=true;state.status='offline';state.error='';return;
  }
  b.deferred=false;
  if(!b.pending){
   const write=serializeServerDraft(b.draft,b.revision);
   const key=JSON.stringify({...write,revision:0});
   if(key===b.last){state.status='saved';return;}
   b.pending={write,fingerprint:key};
  }
  await persist(b,stamp,false,background);
  if(current(stamp)&&active===b&&!b.closed&&!b.pending&&state.status==='saved'&&fingerprint(b.draft)!==b.last)schedule();
 }
 function background(){if(scheduled!==undefined)return flush(true);}
 function reconnect(){if(active?.deferred||active?.offline&&active.pending)return flush();}
 /** Checkpoint before the final request so a crash cannot lose photo-presence or retry identity. */
 async function checkpoint(draft:RecoverableDraft,attempt:RecoverableDraft['attempt']){
  const stamp=epoch;cancel();let b=bindings.get(draft);if(!b){observe(draft,false,true);b=bindings.get(draft)!;}await b.flight;
  const verify=()=>{if(!current(stamp)||b!.closed)throw new ApiError(401,'登录状态已改变，请重新确认。',{},'SESSION_CHANGED');};verify();
  if(b.pending){await persist(b,stamp,true);verify();}
  const next=serializeServerDraft({...draft,attempt} as RecoverableDraft,b.revision);
  // A definitive rejection permits editing, but the previously checkpointed
  // attempt must be explicitly cleared before replacing its original payload.
  if(b.storedAttempt&&!b.storedAttempt.uncertain&&next.attempt&&JSON.stringify({...b.storedAttempt,uncertain:false})!==JSON.stringify({...next.attempt,uncertain:false})){
   b.pending={write:{...next,attempt:null},fingerprint:fingerprint(draft)};await persist(b,stamp,true);verify();next.revision=b.revision;
  }
  b.pending={write:next,fingerprint:fingerprint(draft)};await persist(b,stamp,true);verify();
 }
 async function refresh(){const stamp=epoch;if(!owner)return;state.loading=true;try{const items=await api.serverDrafts();if(current(stamp))state.items=items;}catch(reason){
   if(current(stamp)){
    if(active?.conflicted){
     if(reason instanceof ApiError&&[401,403].includes(reason.status))onAuthError(reason);
    }else problem(reason);
   }
  }finally{if(current(stamp))state.loading=false;}}
 function setAccount(next:string|null){if(next===owner)return;cancel();epoch++;owner=next;enabled=false;active=undefined;bindings=new WeakMap();Object.assign(state,createRecoveryState());}
 function observe(draft:RecoverableDraft|null,allowed:boolean,dirty:boolean|(()=>boolean)){enabled=allowed;if(!enabled||!draft||active?.draft!==draft)cancel();if(!owner)return;if(!draft){active=undefined;state.status='idle';state.expiresAt='';return;}
  let b=bindings.get(draft);if(b&&b.identity!==identity(draft)){b.closed=true;b=undefined;}if(!b){b={storedAttempt:null,identity:identity(draft),draft,id:crypto.randomUUID(),revision:0,last:'',expiresAt:'',closed:false};bindings.set(draft,b);}
  if(active!==b){cancel();active=b;state.error='';state.status=b.conflicted?'conflict':b.deferred?'offline':b.revision?'saved':'idle';state.expiresAt=b.expiresAt;}
  b.dirty=typeof dirty==='function'?dirty:undefined;
  if(enabled&&(dirty||b.revision>0||b.pending)&&!b.closed)schedule();
  else if(!b.revision&&!b.pending&&state.status==='waiting'){cancel();state.status='idle';}
 }
 async function recover(item:ServerDraftSummary){if(!owner||!enabled)return null;const stamp=epoch;try{const stored=await api.recoverServerDraft(item.id,item.revision);if(!current(stamp)||!enabled)return null;state.preview=stored;return stored;}catch(reason){if(current(stamp))problem(reason);return null;}}
 function adopt(draft:RecoverableDraft,stored:ServerDraft){const b:Binding={storedAttempt:stored.attempt,identity:identity(draft),draft,id:stored.id,revision:stored.revision,last:fingerprint(draft),expiresAt:stored.expiresAt,closed:false};bindings.set(draft,b);active=b;state.preview=null;state.status='saved';state.expiresAt=stored.expiresAt;state.error='';}
 async function discard(item:ServerDraftSummary){if(!owner||!enabled)return false;const stamp=epoch,b=active?.id===item.id?active:undefined;let committed=false;if(b){b.closed=true;cancel();}try{await b?.flight;if(!current(stamp)||!enabled)return false;let revision=Math.max(item.revision,b?.revision??0);if(b?.pending){await persist(b,stamp,true);if(!current(stamp)||!enabled)return false;revision=b.revision;}await api.discardServerDraft(item.id,revision);if(!current(stamp))return false;state.items=state.items.filter(row=>row.id!==item.id);if(state.preview?.id===item.id)state.preview=null;if(active?.id===item.id){bindings.delete(active.draft);active=undefined;cancel();state.status='idle';state.expiresAt='';}committed=true;return true;}catch(reason){if(current(stamp))problem(reason);return false;}finally{if(!committed&&current(stamp)&&b)b.closed=false;}}
 async function complete(draft:RecoverableDraft){const b=bindings.get(draft),stamp=epoch;if(!b)return;b.closed=true;if(active===b){cancel();active=undefined;}await b.flight;if(!current(stamp))return;
  try{if(b.pending){await persist(b,stamp,true);if(!current(stamp))return;}if(b.revision){await api.discardServerDraft(b.id,b.revision);if(current(stamp))state.items=state.items.filter(item=>item.id!==b.id);}}catch(reason){if(current(stamp)&&!(reason instanceof ApiError&&reason.status===404))problem(reason);}finally{bindings.delete(draft);}
 }
 return {setAccount,observe,flush:()=>flush(),background,reconnect,checkpoint,refresh,recover,adopt,discard,complete,canSubmit:(draft:RecoverableDraft)=>!(draft.attempt&&'files' in draft.attempt&&draft.attempt.filesUnavailable),isActive:(id:string)=>active?.id===id,dispose(){setAccount(null);cancel();}};
}
