import {test} from 'node:test';import assert from 'node:assert/strict';
import {createEntryDraft,createFragmentDraft,createTopicDraft,captureDraftAttempt,captureMemoryAttempt} from '../src/production/state.ts';
import * as recovery from '../src/production/serverDrafts.ts';
import {ApiError} from '../src/services/api.ts';
const record=(write:any,id='draft')=>({...write,id,revision:write.revision+1,createdAt:'2026-10-08T00:00:00Z',updatedAt:'2026-10-08T00:00:00Z',expiresAt:'2026-10-15T00:00:00Z',target:{status:write.targetId?'CURRENT':'NEW',currentVersion:write.targetVersion,currentId:write.targetId}});
function harness(overrides:any={}){const writes:any[]=[];const scheduled=new Map<number,Function>();let n=0;const state=recovery.createRecoveryState();const api={serverDrafts:async()=>[],saveServerDraft:async(id:string,write:any)=>{writes.push(structuredClone(write));return record(write,id);},discardServerDraft:async()=>{},...overrides};const manager=recovery.createDraftRecovery(api,state,()=>{},{set(fn:Function){scheduled.set(++n,fn);return n;},clear(id:number){scheduled.delete(id);}});return {state,manager,writes,async tick(){const tasks=[...scheduled.values()];scheduled.clear();for(const fn of tasks)await fn();},scheduled};}
for(const kind of ['entry','fragment','topic'] as const)test(`${kind} serialization allowlists text only and restores stable original uncertain attempt`,()=>{
 const draft:any=kind==='entry'?createEntryDraft():kind==='fragment'?createFragmentDraft():createTopicDraft();draft.form.password='NEVER';draft.form.token='NEVER';if(kind==='topic'){draft.form.title='Original';draft.form.entryIds=['one','two'];}else{draft.form.body='Original';draft.form.precision='UNKNOWN';draft.files=[new File(['secret'],'private-photo.png')];}
 const attempt=kind==='entry'?captureDraftAttempt(draft):captureMemoryAttempt(draft);attempt.uncertain=true;if(kind==='topic')draft.form.title='Later';else draft.form.body='Later';
 const write=recovery.serializeServerDraft(draft,0);assert.equal(JSON.stringify(write).includes('NEVER'),false);assert.equal(JSON.stringify(write).includes('private-photo'),false);assert.equal(write.attempt.submissionKey,draft.form.submissionKey);assert.equal(write.attempt.form[kind==='topic'?'title':'body'],'Original');
 const restored:any=recovery.restoreServerDraft(record(write));const replay=kind==='entry'?captureDraftAttempt(restored):captureMemoryAttempt(restored);assert.equal(replay.form[kind==='topic'?'title':'body'],'Original');assert.equal(replay.form.submissionKey,attempt.form.submissionKey);assert.equal(restored.form[kind==='topic'?'title':'body'],'Later');if(kind!=='topic')assert.deepEqual(restored.files,[]);
});
test('autosave debounces multiple changes, remains bounded to one in-flight save, and shows exact expiry',async()=>{
 const h=harness();h.manager.setAccount('alice');const draft=createEntryDraft();draft.form.body='one';h.manager.observe(draft,true,true);draft.form.body='two';h.manager.observe(draft,true,true);assert.equal(h.scheduled.size,1);await h.tick();assert.equal(h.writes.length,1);assert.equal(h.writes[0].form.body,'two');assert.equal(h.state.status,'saved');assert.equal(h.state.expiresAt,'2026-10-15T00:00:00Z');
 h.manager.observe(draft,true,true);await h.tick();assert.equal(h.writes.length,1);h.manager.dispose();
});
test('ambiguous autosave retries its immutable revision and payload before saving later edits',async()=>{
 const writes:any[]=[];let first=true;const h=harness({saveServerDraft:async(id:string,write:any)=>{writes.push(structuredClone(write));if(first){first=false;throw new ApiError(0,'offline');}return record(write,id);}});h.manager.setAccount('alice');const draft=createFragmentDraft();draft.form.body='one';h.manager.observe(draft,true,true);await h.tick();assert.equal(h.state.status,'error');draft.form.body='two';h.manager.observe(draft,true,true);await h.tick();assert.deepEqual(writes[1],writes[0]);await h.tick();assert.equal(writes[2].form.body,'two');assert.equal(writes[2].revision,1);h.manager.dispose();
});
test('save and list responses cannot cross an account boundary even when the same account returns',async()=>{
 let release!:(v:any)=>void;let listRelease!:(v:any)=>void;const h=harness({serverDrafts:async()=>await new Promise(r=>{listRelease=r;}),saveServerDraft:async(id:string,write:any)=>await new Promise(r=>{release=v=>r(record(write,id));})});h.manager.setAccount('alice');const listing=h.manager.refresh();const draft=createFragmentDraft();draft.form.body='alice';h.manager.observe(draft,true,true);const saving=h.tick();h.manager.setAccount(null);h.manager.setAccount('bob');h.manager.setAccount(null);h.manager.setAccount('alice');release({});listRelease([record({kind:'fragment',revision:0,form:{body:'private'}})]);await saving;await listing;assert.equal(h.state.items.length,0);assert.equal(h.state.status,'idle');assert.equal(h.state.expiresAt,'');h.manager.dispose();
});
test('privacy lock cancels scheduled saves and does not discard in-memory text',async()=>{const h=harness();h.manager.setAccount('alice');const draft=createFragmentDraft();draft.form.body='still here';h.manager.observe(draft,true,true);h.manager.observe(draft,false,true);await h.tick();assert.equal(h.writes.length,0);assert.equal(draft.form.body,'still here');h.manager.dispose();});
test('stale target recovery is preview-only and never rewrites record versions',async()=>{
 const draft=createFragmentDraft();draft.id='original';draft.form.version=3;draft.form.body='saved draft';const stored={...record(recovery.serializeServerDraft(draft,0)),target:{status:'CONVERTED',currentVersion:4,currentId:'entry'}};const h=harness({recoverServerDraft:async()=>stored});h.manager.setAccount('alice');h.manager.observe(null,true,false);const value=await h.manager.recover(stored);assert.equal(value.target.status,'CONVERTED');assert.equal(h.state.preview.targetVersion,3);assert.equal(h.writes.length,0);h.manager.dispose();
});
test('successful final save discards its saved draft and late autosave cannot resurrect it',async()=>{
 let release!:(value:any)=>void;const removed:any[]=[];const h=harness({saveServerDraft:async(id:string,write:any)=>await new Promise(resolve=>{release=()=>resolve(record(write,id));}),discardServerDraft:async(id:string,revision:number)=>removed.push({id,revision})});h.manager.setAccount('alice');const draft=createTopicDraft();draft.form.title='title';h.manager.observe(draft,true,true);const saving=h.tick();const completed=h.manager.complete(draft);release({});await saving;await completed;assert.equal(removed.length,1);assert.equal(removed[0].revision,1);await h.tick();assert.equal(h.scheduled.size,0);h.manager.dispose();
});
test('recovered uncertain photo attempt cannot be replayed without files or lose its hadFiles guard on autosave',async()=>{
 const original=createEntryDraft();original.form.body='original';original.form.precision='UNKNOWN';original.files=[new File(['photo'],'private.png')];captureDraftAttempt(original);original.attempt!.uncertain=true;const stored=record(recovery.serializeServerDraft(original,0));const draft=recovery.restoreServerDraft(stored);const h=harness();h.manager.setAccount('alice');h.manager.adopt(draft,stored);h.manager.observe(draft,true,true);assert.equal(h.manager.canSubmit(draft),false);draft.form.body='later text';h.manager.observe(draft,true,true);await h.tick();assert.equal(h.writes[0].attempt.hadFiles,true);assert.equal(original.attempt!.files.length,1);h.manager.dispose();
});
test('clearing a saved draft to its initial baseline also clears previously autosaved text',async()=>{const h=harness();h.manager.setAccount('alice');const draft=createFragmentDraft();draft.form.body='private text';h.manager.observe(draft,true,true);await h.tick();draft.form.body='';h.manager.observe(draft,true,false);await h.tick();assert.equal(h.writes.length,2);assert.equal(h.writes[1].form.body,'');h.manager.dispose();});
test('an explicit target rebase starts a new bound draft ID rather than mutating the old target version',async()=>{const writes:any[]=[];const h=harness({saveServerDraft:async(id:string,write:any)=>{writes.push({id,write});return record(write,id);}});h.manager.setAccount('alice');const draft=createFragmentDraft();draft.id='fragment';draft.form.version=1;draft.form.body='mine';h.manager.observe(draft,true,true);await h.tick();draft.form.version=2;h.manager.observe(draft,true,true);await h.tick();assert.notEqual(writes[0].id,writes[1].id);assert.equal(writes[1].write.revision,0);h.manager.dispose();});
test('discard waits for an in-flight autosave and removes its latest revision without rescheduling',async()=>{let release!:(v:any)=>void;const deleted:any[]=[];let calls=0;const h=harness({saveServerDraft:async(id:string,write:any)=>{calls++;if(calls===1)return record(write,id);return await new Promise(resolve=>release=()=>resolve(record(write,id)));},discardServerDraft:async(id:string,revision:number)=>deleted.push(revision)});h.manager.setAccount('alice');const draft=createTopicDraft();draft.form.title='one';h.manager.observe(draft,true,true);await h.tick();const summary=h.state.items[0];draft.form.title='two';h.manager.observe(draft,true,true);const saving=h.tick();const discarding=h.manager.discard(summary);assert.equal(deleted.length,0);release({});await saving;await discarding;assert.deepEqual(deleted,[2]);assert.equal(h.state.items.length,0);h.manager.dispose();});
test('pre-submit checkpoint persists photo presence and immutable attempt before final request may begin',async()=>{const h=harness();h.manager.setAccount('alice');const draft=createEntryDraft();draft.form.body='text';draft.form.precision='UNKNOWN';draft.files=[new File(['private'],'photo.png')];h.manager.observe(draft,false,true);const attempt=captureDraftAttempt(draft);await h.manager.checkpoint(draft,attempt);assert.equal(h.writes.length,1);assert.equal(h.writes[0].attempt.hadFiles,true);assert.equal(h.writes[0].attempt.form.body,'text');assert.equal(h.writes[0].attempt.submissionKey,attempt.form.submissionKey);const restored=recovery.restoreServerDraft(record(h.writes[0]));assert.equal(restored.attempt.uncertain,true);h.manager.dispose();});
test('default timer cancels a pending autosave before checkpoint without an illegal browser receiver',async()=>{
 const originalSet=globalThis.setTimeout,originalClear=globalThis.clearTimeout;
 const timers:ReturnType<typeof setTimeout>[]=[];const clears:unknown[]=[];const writes:any[]=[];
 // Chromium's native clearTimeout rejects a foreign method receiver, unlike
 // Node's implementation. Keep actual timers while enforcing that boundary.
 globalThis.setTimeout=((...args:Parameters<typeof setTimeout>)=>{const id=originalSet(...args);timers.push(id);return id;}) as typeof setTimeout;
 globalThis.clearTimeout=(function(this:unknown,id:Parameters<typeof clearTimeout>[0]){
  if(this!==undefined&&this!==globalThis)throw new TypeError('Illegal invocation');
  clears.push(id);originalClear(id);
 }) as typeof clearTimeout;
 try{
  const api={serverDrafts:async()=>[],saveServerDraft:async(id:string,write:any)=>{writes.push(write);return record(write,id);},discardServerDraft:async()=>{}};
  const manager=recovery.createDraftRecovery(api as any,recovery.createRecoveryState());
  manager.setAccount('synthetic-owner');
  const draft=createEntryDraft();draft.form.body='Synthetic pending photo draft';draft.form.precision='UNKNOWN';draft.files=[new File(['synthetic'],'synthetic.png')];
  manager.observe(draft,true,true);
  assert.equal(timers.length,1);
  await assert.doesNotReject(manager.checkpoint(draft,captureDraftAttempt(draft)));
  assert.equal(clears.length,1);
  assert.equal(writes.length,1);
  assert.equal(writes[0].attempt.hadFiles,true);
  assert.equal(writes[0].attempt.form.body,draft.form.body);
  manager.dispose();
 }finally{
  globalThis.setTimeout=originalSet;globalThis.clearTimeout=originalClear;
  for(const id of timers)originalClear(id);
 }
});
test('failed pre-submit checkpoint never claims durable protection or drops in-memory photos',async()=>{const h=harness({saveServerDraft:async()=>{throw new ApiError(0,'offline');}});h.manager.setAccount('alice');const draft=createFragmentDraft();draft.form.body='text';draft.files=[new File(['photo'],'photo.png')];h.manager.observe(draft,false,true);await assert.rejects(h.manager.checkpoint(draft,captureMemoryAttempt(draft)),/offline/);assert.equal(draft.files.length,1);assert.equal(h.state.status,'error');h.manager.dispose();});
test('a corrected definitive rejection clears the checkpointed non-uncertain attempt before replacing it',async()=>{const h=harness();h.manager.setAccount('alice');const draft=createFragmentDraft();draft.form.body='invalid';h.manager.observe(draft,false,true);await h.manager.checkpoint(draft,captureMemoryAttempt(draft));delete draft.attempt;draft.form.body='corrected';await h.manager.checkpoint(draft,captureMemoryAttempt(draft));assert.deepEqual(h.writes.map(write=>write.attempt?.form.body??null),['invalid',null,'corrected']);assert.equal(h.writes[2].revision,2);h.manager.dispose();});
test('expired draft IDs are conflicts rather than automatically renewable retries',async()=>{const h=harness({saveServerDraft:async()=>{throw new ApiError(410,'草稿已过期，请保留本页内容');}});h.manager.setAccount('alice');const draft=createFragmentDraft();draft.form.body='still local';h.manager.observe(draft,true,true);await h.tick();assert.equal(h.state.status,'conflict');assert.equal(draft.form.body,'still local');h.manager.dispose();});
test('a two-tab save conflict cannot upgrade stale discard to unseen newer text',async()=>{
 const initial=createFragmentDraft();initial.form.body='tab one';const stored=record(recovery.serializeServerDraft(initial,0));let deleted=false;const h=harness({saveServerDraft:async()=>{throw new ApiError(409,'another tab changed it');},serverDraft:async()=>({...stored,revision:2,form:{body:'unseen tab two'}}),discardServerDraft:async(_id:string,revision:number)=>{if(revision!==2)throw new ApiError(409,'stale discard');deleted=true;}});h.manager.setAccount('alice');h.manager.adopt(initial,stored);initial.form.body='tab one changed';h.manager.observe(initial,true,true);await h.tick();await h.manager.discard(stored);assert.equal(deleted,false);assert.equal(h.state.status,'conflict');h.manager.dispose();
});
test('ambiguous own autosave is replayed exactly before discard, without fetching and deleting arbitrary newer data',async()=>{
 let first=true,summary:any;const saves:any[]=[];const deletes:number[]=[];const h=harness({saveServerDraft:async(id:string,write:any)=>{summary=record(write,id);saves.push(structuredClone(write));if(first){first=false;throw new ApiError(0,'response lost');}return record(write,id);},serverDraft:async()=>{throw new Error('must not fetch arbitrary latest');},discardServerDraft:async(_id:string,revision:number)=>deletes.push(revision)});h.manager.setAccount('alice');const draft=createFragmentDraft();draft.form.body='own text';h.manager.observe(draft,true,true);await h.tick();await h.manager.discard(summary);assert.deepEqual(saves[1],saves[0]);assert.deepEqual(deletes,[1]);h.manager.dispose();
});
test('cleanup never deletes a draft if the retry response does not match its immutable pending payload',async()=>{
 let first=true,deleted=false;const h=harness({saveServerDraft:async(id:string,write:any)=>{if(first){first=false;throw new ApiError(0,'lost');}return {...record(write,id),form:{body:'newer other-tab text'}};},serverDraft:async()=>({id:'draft',revision:2}),discardServerDraft:async()=>{deleted=true;}});h.manager.setAccount('alice');const draft=createFragmentDraft();draft.form.body='mine';h.manager.observe(draft,true,true);await h.tick();await h.manager.complete(draft);assert.equal(deleted,false);h.manager.dispose();
});
test('privacy interruption of discard reopens its binding without scheduling while locked',async()=>{
 let release!:(value:any)=>void;let delay=false;const h=harness({saveServerDraft:async(id:string,write:any)=>delay?await new Promise(resolve=>{release=()=>resolve(record(write,id));}):record(write,id)});h.manager.setAccount('alice');const draft=createFragmentDraft();draft.form.body='one';h.manager.observe(draft,true,true);await h.tick();const visible=h.state.items[0];delay=true;draft.form.body='two';h.manager.observe(draft,true,true);const saving=h.tick();const discarding=h.manager.discard(visible);h.manager.observe(draft,false,true);release({});await saving;assert.equal(await discarding,false);assert.equal(h.scheduled.size,0);delay=false;draft.form.body='three';h.manager.observe(draft,true,true);assert.equal(h.scheduled.size,1);await h.tick();await assert.doesNotReject(h.manager.checkpoint(draft,captureMemoryAttempt(draft)));h.manager.dispose();
});

test('a long manuscript is checked only after the last change and clean text is never persisted',async()=>{
 const h=harness(),draft=createEntryDraft();
 h.manager.setAccount('alice');
 let comparisons=0;
 const changed=()=>{comparisons++;return draft.form.body.length>0;};
 draft.form.body='章'.repeat(50000);
 for(let i=0;i<30;i++){
  draft.form.body+='节';
  h.manager.observe(draft,true,changed);
 }
 assert.equal(comparisons,0);
 await h.tick();
 assert.equal(comparisons,1);
 assert.equal(h.writes.length,1);
 h.manager.observe(createEntryDraft(),true,()=>false);
 await h.tick();
 assert.equal(h.writes.length,1);
 h.manager.dispose();
});

test('continuous typing keeps a ten second deadline, then returns to short debounce',async()=>{
 let now=0,due=0;let task!:()=>Promise<void>;
 const writes:string[]=[];
 const m=recovery.createDraftRecovery({saveServerDraft:async(id:string,w:any)=>{writes.push(w.form.body);return record(w,id);}} as any,
  recovery.createRecoveryState(),()=>{},{now:()=>now,set(fn,ms){task=fn;due=now+ms;return 1;},clear(){}});
 const draft=createEntryDraft();m.setAccount('alice');
 for(now=0;now<10000;now+=500){
  draft.form.body='持续输入'+now;m.observe(draft,true,true);
  assert.equal(due,Math.min(now+1200,10000));
 }
 await task();assert.deepEqual(writes,['持续输入9500']);
 draft.form.body='另一段';m.observe(draft,true,true);assert.equal(due,11200);
 m.dispose();
});

test('background saves once, reconnection replays only an unconfirmed network write on the same account',async()=>{
 const calls:any[]=[];
 const h=harness({saveServerDraft:async(id:string,w:any,background=false)=>{
  calls.push([w.revision,w.form.body,background]);
  if(calls.length===1)throw new ApiError(0,'offline');
  return record(w,id);
 }});
 const d=createEntryDraft();h.manager.setAccount('alice');
 h.manager.observe(d,true,false);await h.manager.background();assert.equal(calls.length,0);
 d.form.body='离线';h.manager.observe(d,true,true);
 await Promise.all([h.manager.background(),h.manager.background()]);
 assert.equal(h.state.status,'error');assert.equal(h.scheduled.size,0);
 h.manager.observe(d,false,true);await h.manager.reconnect();assert.equal(calls.length,1);
 d.form.body='后来';h.manager.observe(d,true,true);await h.manager.reconnect();await h.tick();
 assert.deepEqual(calls,[[0,'离线',true],[0,'离线',false],[1,'后来',false]]);
 h.manager.setAccount('bob');await h.manager.reconnect();assert.equal(calls.length,3);
});
test('version conflicts are never retried automatically on background or online events',async()=>{
 let writes=0;
 const h=harness({saveServerDraft:async()=>{writes++;throw new ApiError(409,'conflict');}});
 const draft=createEntryDraft();draft.form.body='不覆盖';h.manager.setAccount('alice');
 h.manager.observe(draft,true,true);await h.tick();await h.manager.background();await h.manager.reconnect();
 assert.equal(writes,1);assert.equal(h.state.status,'conflict');
});

test('offline typing coalesces, reconnect saves the latest text once and never crosses owners',async()=>{
 const desc=Object.getOwnPropertyDescriptor(globalThis,'navigator');
 let online=false;
 Object.defineProperty(globalThis,'navigator',{configurable:true,value:{get onLine(){return online;}}});
 try{
  const h=harness(),draft=createEntryDraft();h.manager.setAccount('alice');
  for(const text of ['第一行','第一行和第二行']){
   draft.form.body=text;h.manager.observe(draft,true,true);await h.tick();
   assert.equal(h.state.status,'offline');
  }
  assert.equal(h.writes.length,0);
  online=true;await Promise.all([h.manager.reconnect(),h.manager.reconnect()]);
  assert.equal(h.writes.length,1);assert.equal(h.writes[0].form.body,'第一行和第二行');
  assert.equal(h.state.status,'saved');
  online=false;draft.form.body='旧账号';h.manager.observe(draft,true,true);await h.tick();
  h.manager.setAccount('bob');online=true;await h.manager.reconnect();assert.equal(h.writes.length,1);
 }finally{if(desc)Object.defineProperty(globalThis,'navigator',desc);else Reflect.deleteProperty(globalThis,'navigator');}
});
test('a failed list refresh cannot unlock a conflicted draft',async()=>{
 let writes=0;
 const h=harness({serverDrafts:async()=>{throw new ApiError(0,'list offline');},
  saveServerDraft:async()=>{writes++;throw new ApiError(409,'conflict');}});
 const draft=createEntryDraft();draft.form.body='保留文字';h.manager.setAccount('alice');
 h.manager.observe(draft,true,true);await h.tick();await h.manager.refresh();
 assert.equal(h.state.status,'conflict');
 h.manager.observe(draft,true,true);await h.tick();assert.equal(writes,1);
});
