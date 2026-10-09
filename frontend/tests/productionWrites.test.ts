import {withRecoveryApi} from './helpers/recoveryApi.ts';
import * as recoveryFns from '../src/production/serverDrafts.ts';
import * as safetyFns from '../src/production/safetyCenter.ts';
import {test} from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import ts from 'typescript';
import * as vue from 'vue';
import * as stateFns from '../src/production/state.ts';
import {ApiError} from '../src/services/api.ts';

// Execute the production script setup itself, not a duplicate save controller.
// Only browser side effects and the network boundary are substituted.
const source=readFileSync(new URL('../src/ProductionApp.vue',import.meta.url),'utf8').match(/<script setup lang="ts">([\s\S]*?)<\/script>/)![1]
 .replace(/^import .*\n/gm,'').replace('import.meta.env.BASE_URL',JSON.stringify('/app/'));
const javascript=ts.transpile(source,{target:ts.ScriptTarget.ES2022,module:ts.ModuleKind.ESNext});
const names=['watch','computed','nextTick','onMounted','onUnmounted','reactive','ref','api','ApiError','location','history','window','document',...Object.keys(stateFns),...Object.keys(recoveryFns),...Object.keys(safetyFns)];
const factory=new Function('deps',`const {${names.join(',')}}=deps;\n${javascript}\nreturn {state,saveDraft,saveReflection,route,error,notice,busy,username,password,signIn,cancelReflection,permitNavigation,failure};`);
function appWith(api:Record<string,unknown>){
 const confirmations:string[]=[];
 const app=factory({...vue,...stateFns,...recoveryFns,...safetyFns,ApiError,api:withRecoveryApi(api),onMounted(){},onUnmounted(){},location:{hash:'#/write',pathname:'/app/',search:''},history:{state:null,replaceState(){},pushState(){}},document:{visibilityState:'visible',title:'',getElementById:()=>null},window:{scrollTo(){},confirm:(message:string)=>{confirmations.push(message);return false;}}});
 app.state.username='alice';return {...app,confirmations};
}
const entryDetail=(form:Record<string,unknown>,photos:unknown[]=[])=>({entry:{...form,id:'saved-entry',stageTitle:null,dateLabel:'时间不详',categoryLabel:'日常生活',deleted:false},photos,reflections:[]});
const chapterDetail=(form:Record<string,unknown>)=>({stage:{...form,id:'saved-chapter',experienceCount:0,reflectionCount:0},entries:[],reflections:[]});

for(const kind of ['entry','chapter'] as const)for(const status of [0,500,502,503])test(`${kind} create retries the immutable original payload after ambiguous ${status} and retains later state changes`,async()=>{
 let stored:any=null;const requests:any[]=[];let calls=0;
 const photo=new File(['original'],'first.png',{type:'image/png'}),laterPhoto=new File(['later'],'later.png',{type:'image/png'});
 const save=async(form:any,_id?:string,files:File[]=[])=>{requests.push({form:{...form},files:[...files]});if(!stored)stored=kind==='entry'?entryDetail(form,[{id:'photo'}]):chapterDetail(form);if(++calls===1)throw new ApiError(status,'Response lost after commit');return stored;};
 const app=appWith({saveEntry:save,saveStage:save,entry:async()=>stored,stage:async()=>stored});
 app.state.draft=kind==='entry'?stateFns.createEntryDraft():stateFns.createStageDraft();
 if(kind==='entry'){app.state.draft.form.body='original body';app.state.draft.form.precision='UNKNOWN';app.state.draft.files=[photo];}
 else{app.state.draft.form.title='original chapter';app.state.draft.form.summary='original summary';}
 const key=app.state.draft.form.submissionKey;
 await app.saveDraft();assert.equal(app.state.draft.attempt?.uncertain,true,'an ambiguous commit must lock editing');assert.equal(app.busy.value,false);
 // Disabled controls prevent this in normal use; stale events/programmatic changes
 // must still never be silently cleared after a deduplicated original response.
 if(kind==='entry'){app.state.draft.form.body='later unsaved body';app.state.draft.files=[photo,laterPhoto];}
 else app.state.draft.form.summary='later unsaved summary';
 await app.saveDraft();
 assert.equal(requests.length,2);assert.deepEqual(requests[1],requests[0],'the key, payload and original files must be replayed exactly');
 assert.equal(requests[1].form.submissionKey,key);assert.ok(app.state.draft,'divergent later edits must remain after original save is confirmed');
 assert.equal(app.state.draft.id,kind==='entry'?'saved-entry':'saved-chapter');assert.equal(app.state.draft.attempt,undefined);
 if(kind==='entry'){assert.equal(app.state.draft.form.body,'later unsaved body');assert.deepEqual(app.state.draft.files,[laterPhoto]);}
 else assert.equal(app.state.draft.form.summary,'later unsaved summary');
 assert.match(app.notice.value,/修改|变化|保留/);
});

for(const kind of ['entry','chapter'] as const)for(const status of [0,500,502])test(`${kind} reflection retries original content after ambiguous ${status} and preserves later text`,async()=>{
 let original:any=null;const calls:any[]=[];
 const reflect=async(id:string,body:string,key:string)=>{calls.push({id,body,key});if(!original){original={id:'r1',body};throw new ApiError(status,'Lost response');}return kind==='entry'?{...entryDetail({body:'entry'}),reflections:[original]}:{...chapterDetail({title:'chapter'}),reflections:[original]};};
 const app=appWith({reflectEntry:reflect,reflectStage:reflect});app.state.reflection={kind,id:'target',title:'target',body:'first reflection',submissionKey:'fixed-key'};
 await app.saveReflection();assert.equal(app.state.reflection.attempt?.uncertain,true);
 app.state.reflection.body='later unsaved reflection';await app.saveReflection();
 assert.deepEqual(calls[1],calls[0]);assert.equal(app.state.reflection.body,'later unsaved reflection');assert.equal(app.state.reflection.attempt,undefined);assert.notEqual(app.state.reflection.submissionKey,'fixed-key');
});

test('exact unchanged retry clears draft only after its original create is confirmed',async()=>{
 let attempts=0;let first:any;const app=appWith({saveEntry:async(form:any)=>{first??={...form};if(++attempts===1)throw new ApiError(0,'unknown');return entryDetail(first);},entry:async()=>entryDetail(first)});
 app.state.draft=stateFns.createEntryDraft();app.state.draft.form.precision='UNKNOWN';app.state.draft.form.body='original';await app.saveDraft();await app.saveDraft();assert.equal(app.state.draft,null);assert.equal(attempts,2);
});

test('first definitive validation or conflict failure unlocks the form for correction',async()=>{
 for(const status of [400,409]){const app=appWith({saveStage:async()=>{throw new ApiError(status,'Rejected');}});app.state.draft=stateFns.createStageDraft();app.state.draft.form.title='draft';await app.saveDraft();assert.equal(app.state.draft.attempt,undefined);app.state.draft.form.title='corrected';assert.equal(app.state.draft.form.title,'corrected');}
});

test('unknown original stays locked through reauthentication and later definitive retry errors',async()=>{
 let calls=0;const requests:any[]=[];const app=appWith({saveStage:async(form:any)=>{requests.push({...form});throw new ApiError(++calls===1?0:401,'Lost or expired');},login:async()=>({username:'alice'})});
 app.state.draft=stateFns.createStageDraft();app.state.draft.form.title='first';await app.saveDraft();const attempt=app.state.draft.attempt;await app.saveDraft();assert.equal(app.state.username,null);assert.equal(app.state.draft.attempt,attempt);assert.equal(app.state.draft.attempt.uncertain,true);
 stateFns.resumeForUser(app.state,'alice');assert.equal(app.state.draft.attempt,attempt);assert.deepEqual(requests[0],requests[1]);
 assert.equal(app.permitNavigation(),false);assert.match(app.confirmations.at(-1),/可能已经|可能已|尚未确认/);
});

test('pending create captures payload before await and duplicate clicks cannot start another request',async()=>{
 let release!:(value:any)=>void;const requests:any[]=[];const app=appWith({saveStage:async(form:any)=>{requests.push(form);return await new Promise(resolve=>{release=resolve;});}});
 app.state.draft=stateFns.createStageDraft();app.state.draft.form.title='original';const first=app.saveDraft();app.state.draft.form.title='later';await app.saveDraft();assert.equal(requests.length,1);assert.equal(requests[0].title,'original');release(chapterDetail(requests[0]));await first;assert.equal(app.state.draft.form.title,'later');assert.equal(app.state.draft.id,'saved-chapter');
});

for(const kind of ['entry','chapter'] as const)test(`${kind} retained post-confirmation edits survive actual session-expiry and signIn/loadRoute`,async()=>{
 let calls=0;let stored:any;
 const save=async(form:any)=>{stored??=kind==='entry'?entryDetail(form,[{id:'saved-photo'}]):chapterDetail(form);if(++calls===1)throw new ApiError(0,'Unknown outcome');return stored;};
 const app=appWith({saveEntry:save,saveStage:save,entry:async()=>stored,stage:async()=>stored,stages:async()=>[],login:async()=>({username:'alice'})});
 app.route.value=kind==='entry'?{kind:'entryEditor'}:{kind:'chapterEditor'};
 app.state.draft=kind==='entry'?stateFns.createEntryDraft():stateFns.createStageDraft();
 if(kind==='entry'){app.state.draft.form.body='original';app.state.draft.form.precision='UNKNOWN';}else app.state.draft.form.title='original';
 await app.saveDraft();if(kind==='entry')app.state.draft.form.body='later';else app.state.draft.form.title='later';await app.saveDraft();
 const retained=app.state.draft;assert.equal(app.route.value.id,kind==='entry'?'saved-entry':'saved-chapter','route must refer to the now-confirmed record');
 app.failure(new ApiError(401,'Expired'));assert.equal(app.state.username,null);app.username.value='alice';app.password.value='synthetic';await app.signIn();
 assert.equal(app.state.draft,retained,'same-account reauthentication must not replace the retained edit');
 assert.equal(kind==='entry'?app.state.draft.form.body:app.state.draft.form.title,'later');
 if(kind==='entry')assert.equal(app.state.draft.existingPhotos,1);
});

test('a pending reflection accepts one request and retains later text after the original append completes',async()=>{
 let release!:(value:any)=>void,writes=0;const app=appWith({reflectEntry:async()=>{writes++;return new Promise(resolve=>release=resolve);}});
 app.state.reflection={kind:'entry',id:'entry',title:'Entry',body:'Original reflection',submissionKey:'same-key'};
 const pending=app.saveReflection();app.state.reflection.body='Later reflection';await app.saveReflection();assert.equal(writes,1);assert.equal(app.permitNavigation(),false);
 release({...entryDetail({body:'Entry'}),reflections:[{id:'r',body:'Original reflection',createdAt:'2026-01-01T00:00:00Z'}]});await pending;
 assert.equal(app.state.reflection.body,'Later reflection');assert.equal(app.state.reflection.attempt,undefined);assert.notEqual(app.state.reflection.submissionKey,'same-key');
});

test('an ambiguous existing entry edit retains its original version, text and files through a conflict',async()=>{
 const sent:any[]=[];const app=appWith({saveEntry:async(form:any,id:string,files:File[])=>{sent.push({form:{...form},id,files:[...files]});throw new ApiError(sent.length===1?0:409,'Lost response then stale version');}});
 app.state.draft=stateFns.createEntryDraft({...entryDetail({body:'Server',precision:'UNKNOWN',version:4}).entry} as any);app.state.draft.form.body='Original edit';
 const original=new File(['one'],'one.png',{type:'image/png'}),later=new File(['two'],'two.png',{type:'image/png'});app.state.draft.files=[original];
 await app.saveDraft();const attempt=app.state.draft.attempt;app.state.draft.form.body='Later edit';app.state.draft.files.push(later);await app.saveDraft();
 assert.equal(sent.length,2);assert.deepEqual(sent[1],sent[0]);assert.equal(sent[1].form.version,4);assert.equal(sent[1].form.body,'Original edit');assert.deepEqual(sent[1].files,[original]);assert.equal(app.state.draft.attempt,attempt);assert.equal(attempt.uncertain,true);assert.equal(app.state.draft.form.body,'Later edit');assert.deepEqual(app.state.draft.files,[original,later]);
});
