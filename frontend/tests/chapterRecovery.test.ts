import {test} from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import ts from 'typescript';
import * as vue from 'vue';
import * as stateFns from '../src/production/state.ts';
import * as recoveryFns from '../src/production/serverDrafts.ts';
import * as safetyFns from '../src/production/safetyCenter.ts';
import {ApiError} from '../src/services/api.ts';
import {withRecoveryApi} from './helpers/recoveryApi.ts';

// Run the production controller; substitute only browser effects and transport.
const source=readFileSync(new URL('../src/ProductionApp.vue',import.meta.url),'utf8').match(/<script setup lang="ts">([\s\S]*?)<\/script>/)![1].replace(/^import .*\n/gm,'').replace('import.meta.env.BASE_URL',JSON.stringify('/app/'));
const names=['watch','computed','nextTick','onMounted','onUnmounted','reactive','ref','api','ApiError','location','history','window','document',...Object.keys(stateFns),...Object.keys(recoveryFns),...Object.keys(safetyFns)];
const bindings=['state','saveDraft','busy','error','notice','privacy','route','failure','chapterConflict','readChapterVersion','rebaseChapterDraft','useServerChapterVersion'];
const factory=new Function('deps',`const {${names.join(',')}}=deps;${ts.transpile(source,{target:ts.ScriptTarget.ES2022,module:ts.ModuleKind.ESNext})};return {${bindings.map(name=>`${name}:typeof ${name}==='undefined'?undefined:${name}`).join(',')}};`);
const detail=(version=4,title='Server chapter')=>({stage:{id:'chapter',title,summary:'Server summary',startYear:2020,endYear:null,ongoing:true,version,experienceCount:2,reflectionCount:1},entries:[],reflections:[]});
function appWith(api:Record<string,unknown>,confirm=()=>true){
 const app=factory({...vue,...stateFns,...recoveryFns,...safetyFns,ApiError,api:withRecoveryApi(api),onMounted(){},onUnmounted(){},location:{hash:'#/chapters/chapter/edit',pathname:'/app/',search:''},history:{state:null,replaceState(){},pushState(){}},document:{visibilityState:'visible',title:'',getElementById:()=>null},window:{scrollTo(){},confirm}});
 app.state.username='alice';app.state.draft=stateFns.createStageDraft(detail().stage);app.state.draft.form.title='Local chapter';return app;
}

test('existing chapter edits retain one immutable attempt through uncertain and conflict failures',()=>{
 const draft=stateFns.createStageDraft(detail().stage);draft.form.title='First edit';
 const first=stateFns.captureDraftAttempt(draft);stateFns.failDraftAttempt(draft,0);
 draft.form.title='Later edit';stateFns.failDraftAttempt(draft,409);
 assert.equal(draft.attempt,first);assert.equal(first.uncertain,true);assert.equal(stateFns.captureDraftAttempt(draft),first);assert.equal(first.form.title,'First edit');assert.equal(first.form.version,4);
});

for(const status of [0,500,502,409])test(`chapter edit ${status} reads the server on the next click instead of replaying a write`,async()=>{
 let writes=0,reads=0;const current=detail(status===409?7:5,'Committed or newer');
 const app=appWith({saveStage:async()=>{writes++;throw new ApiError(status,'Unconfirmed or stale');},stage:async()=>{reads++;return current;}});
 await app.saveDraft();const original=app.state.draft;assert.ok(original.attempt);
 original.form.summary='Later local text';await app.saveDraft();
 assert.equal(writes,1);assert.equal(reads,1);assert.equal(app.state.draft,original);assert.equal(app.state.draft.form.version,4);assert.equal(app.state.draft.form.summary,'Later local text');assert.equal(app.chapterConflict.value.stage.version,current.stage.version);assert.doesNotMatch(app.notice.value,/已确认保存|已保存到/);
});

test('a failed server read keeps the exact chapter attempt and repeated clicks remain read-only',async()=>{
 let writes=0,reads=0;const app=appWith({saveStage:async()=>{writes++;throw new ApiError(0,'lost');},stage:async()=>{reads++;throw new ApiError(503,'offline');}});
 await app.saveDraft();const attempt=app.state.draft.attempt;await app.saveDraft();await app.saveDraft();assert.equal(writes,1);assert.equal(reads,2);assert.equal(app.state.draft.attempt,attempt);assert.equal(app.state.draft.form.version,4);assert.match(app.error.value,/offline/);
});

test('explicit keep-local adopts only the reviewed version without a write, then permits an explicit save',async()=>{
 let writes=0;const sent:any[]=[];const app=appWith({saveStage:async(form:any)=>{sent.push({...form});if(++writes===1)throw new ApiError(0,'lost');return detail(6,form.title);},stage:async()=>detail(5)});
 await app.saveDraft();app.state.draft.form.summary='Later summary';const oldKey=app.state.draft.form.submissionKey;
 await app.readChapterVersion();assert.equal(app.state.draft.form.version,4);
 app.rebaseChapterDraft();assert.equal(writes,1);assert.equal(app.state.draft.form.version,5);assert.equal(app.state.draft.form.title,'Local chapter');assert.equal(app.state.draft.form.summary,'Later summary');assert.equal(app.state.draft.attempt,undefined);assert.notEqual(app.state.draft.form.submissionKey,oldKey);assert.match(app.notice.value,/尚未保存/);
 await app.saveDraft();assert.equal(writes,2);assert.equal(sent[1].version,5);assert.equal(sent[1].summary,'Later summary');
});

test('server replacement requires confirmation and never writes',async()=>{
 let approved=false,writes=0;const app=appWith({stage:async()=>detail(8,'Reviewed server'),saveStage:async()=>{writes++;}},()=>approved);
 await app.readChapterVersion();const original=app.state.draft;app.useServerChapterVersion();assert.equal(app.state.draft,original);
 approved=true;app.useServerChapterVersion();assert.equal(app.state.draft.form.title,'Reviewed server');assert.equal(app.state.draft.form.version,8);assert.equal(writes,0);assert.equal(stateFns.isDraftDirty(app.state.draft),false);
});

test('old chapter reads cannot cross an account generation or replace another editor',async()=>{
 for(const change of ['account','editor'] as const){let release!:(value:any)=>void;const app=appWith({stage:async()=>new Promise(resolve=>release=resolve)});const reading=app.readChapterVersion();
  if(change==='account'){app.state.username='bob';app.state.username='alice';}else app.state.draft=stateFns.createStageDraft(detail(20).stage);
  release(detail(7));await reading;assert.equal(app.chapterConflict.value,null);
 }
});

test('review cannot be applied to a replacement draft even with the same chapter id',async()=>{
 const app=appWith({stage:async()=>detail(7)});await app.readChapterVersion();app.state.draft=stateFns.createStageDraft(detail(20,'Fresh draft').stage);
 app.rebaseChapterDraft();app.useServerChapterVersion();assert.equal(app.state.draft.form.version,20);assert.equal(app.state.draft.form.title,'Fresh draft');
});

test('malformed or mismatched chapter details never enable version adoption',async()=>{
 for(const invalid of [{stage:{...detail().stage,id:'other'}},{stage:{...detail().stage,version:-1}},{stage:{...detail().stage,title:null}},{stage:detail().stage}]){
  const app=appWith({stage:async()=>invalid});await app.readChapterVersion();assert.equal(app.chapterConflict.value,null);assert.equal(app.state.draft.form.version,4);assert.match(app.error.value,/响应|读取/);
 }
});

test('privacy locks and a pending chapter read prevent replacement and duplicate requests',async()=>{
 let reads=0,release!:(value:any)=>void;const app=appWith({stage:async()=>{reads++;return new Promise(resolve=>release=resolve);}});
 const reading=app.readChapterVersion();await app.readChapterVersion();assert.equal(reads,1);release(detail(7));await reading;
 app.privacy.status='locked';app.rebaseChapterDraft();app.useServerChapterVersion();assert.equal(app.state.draft.form.version,4);
});

test('definitive validation rejection permits a corrected chapter edit',async()=>{
 let writes=0;const app=appWith({saveStage:async()=>{writes++;throw new ApiError(400,'invalid');}});await app.saveDraft();assert.equal(app.state.draft.attempt,undefined);app.state.draft.form.title='Corrected';await app.saveDraft();assert.equal(writes,2);
});
