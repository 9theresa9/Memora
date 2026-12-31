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
const source=readFileSync(new URL('../src/ProductionApp.vue',import.meta.url),'utf8').match(/<script setup lang="ts">([\s\S]*?)<\/script>/)![1].replace(/^import .*\n/gm,'').replace('import.meta.env.BASE_URL',JSON.stringify('/app/'));
const javascript=ts.transpile(source,{target:ts.ScriptTarget.ES2022,module:ts.ModuleKind.ESNext});
const names=['watch','computed','nextTick','onMounted','onUnmounted','reactive','ref','api','ApiError','location','history','window','document',...Object.keys(stateFns),...Object.keys(recoveryFns),...Object.keys(safetyFns)];
const factory=new Function('deps',`const {${names.join(',')}}=deps;\n${javascript}\nreturn {state,route,privacy,blurred,saveMemoryDraft,saveConversion,cancelMemoryDraft,permitNavigation,failure,signIn,username,password,busy,error,notice,loadRoute,changeFragmentTrash,readMemoryVersion,rebaseMemoryDraft,resolvedConversion,acknowledgeConversion};`);
function appWith(api:Record<string,unknown>){
 const prompts:string[]=[];const app=factory({...vue,...stateFns,...recoveryFns,...safetyFns,ApiError,api:withRecoveryApi(api),onMounted(){},onUnmounted(){},location:{hash:'#/fragments',pathname:'/app/',search:''},history:{state:null,replaceState(){},pushState(){}},document:{visibilityState:'visible',title:'',getElementById:()=>null},window:{scrollTo(){},confirm:(m:string)=>{prompts.push(m);return false;}}});
 app.state.username='alice';return {...app,prompts};
}
const fragment=(form:any={})=>({fragment:{id:'saved-f',version:0,body:'source',precision:'UNKNOWN',occurredOn:null,deleted:false,convertedEntryId:null,convertedEntryUnavailable:false,createdAt:'2026-01-01',updatedAt:'2026-01-01',...form},photos:[]});
const topic=(form:any)=>({topic:{...form,id:'saved-t',version:0},entries:form.entryIds.map((entryId:string)=>({entryId,unavailable:false}))});
for(const kind of ['fragment','topic'] as const)test(`${kind} uncertain creation freezes original request and retains later draft changes`,async()=>{
 let count=0,stored:any;const requests:any[]=[];const save=async(form:any,id?:string,files:readonly File[]=[])=>{requests.push({form:structuredClone(form),id,files:[...files]});stored??=kind==='fragment'?fragment(form):topic(form);if(++count===1)throw new ApiError(0,'Unknown');return stored;};
 const app=appWith({saveFragment:save,saveTopic:save});app.state.memoryDraft=kind==='fragment'?stateFns.createFragmentDraft():stateFns.createTopicDraft();
 app.state.memoryDraft.form[kind==='fragment'?'body':'title']='first';await app.saveMemoryDraft();assert.equal(app.state.memoryDraft.attempt.uncertain,true);
 app.state.memoryDraft.form[kind==='fragment'?'body':'title']='later';await app.saveMemoryDraft();assert.deepEqual(requests[0],requests[1]);assert.equal(app.state.memoryDraft.form[kind==='fragment'?'body':'title'],'later');assert.equal(app.state.memoryDraft.id,kind==='fragment'?'saved-f':'saved-t');assert.equal(app.state.memoryDraft.attempt,undefined);
});
test('exact fragment retry clears only the confirmed draft and refreshes its saved list',async()=>{
 let calls=0,stored:any;const app=appWith({saveFragment:async(form:any)=>{stored??=fragment(form);if(++calls===1)throw new ApiError(503,'Unknown');return stored;},fragmentPage:async()=>({items:[stored],page:0,hasNext:false}),stages:async()=>[]});
 app.state.memoryDraft=stateFns.createFragmentDraft();app.state.memoryDraft.form.body='first';await app.saveMemoryDraft();await app.saveMemoryDraft();assert.equal(app.state.memoryDraft,null);assert.equal(app.state.fragments[0].fragment.body,'first');
});
test('conversion uses frozen source/version/stage/key and duplicate clicks cannot start a second write',async()=>{
 let resolve!:(value:any)=>void;const requests:any[]=[];const app=appWith({convertFragment:async(id:string,form:any)=>{requests.push({id,form});return new Promise(r=>resolve=r);},fragmentPage:async()=>({items:[],page:0,hasNext:false}),stages:async()=>[]});
 app.state.conversion=stateFns.createConversionDraft(fragment());app.state.conversion.form.stageId='stage1';const task=app.saveConversion();await app.saveConversion();assert.equal(requests.length,1);app.state.conversion.form.stageId='later-stage';assert.equal(requests[0].form.stageId,'stage1');resolve(fragment({convertedEntryId:'entry1'}));await task;assert.equal(app.state.conversion.form.stageId,'later-stage','later conversion edits remain available after original save');assert.match(app.notice.value,/原片段|原始/);
});
test('new drafts participate in cancellation and unknown-result navigation guards',async()=>{
 const app=appWith({saveFragment:async()=>{throw new ApiError(0,'Unknown');}});app.state.memoryDraft=stateFns.createFragmentDraft();app.state.memoryDraft.form.body='unsaved';await app.saveMemoryDraft();app.cancelMemoryDraft();assert.ok(app.state.memoryDraft);assert.equal(app.permitNavigation(),false);assert.match(app.prompts.at(-1),/可能已经|尚未确认/);
});
test('all memory mutation functions block while privacy validation is pending',async()=>{
 const calls:string[]=[];const app=appWith({saveFragment:async()=>calls.push('save'),convertFragment:async()=>calls.push('convert'),trashFragment:async()=>calls.push('trash')});app.state.memoryDraft=stateFns.createFragmentDraft();app.state.memoryDraft.form.body='secret';app.state.conversion=stateFns.createConversionDraft(fragment());app.blurred();await app.saveMemoryDraft();await app.saveConversion();await app.changeFragmentTrash(fragment(),true);assert.deepEqual(calls,[]);
});
test('cross-account rejection clears fragment/topic records and all new drafts',async()=>{
 const app=appWith({saveFragment:async()=>{throw new ApiError(401,'Changed',{},'SESSION_CHANGED');}});app.state.fragments=[fragment()];app.state.memoryDraft=stateFns.createFragmentDraft();app.state.memoryDraft.form.body='alice';app.state.conversion=stateFns.createConversionDraft(fragment());await app.saveMemoryDraft();assert.equal(app.state.username,null);assert.deepEqual(app.state.fragments,[]);assert.equal(app.state.memoryDraft,null);assert.equal(app.state.conversion,null);
});
test('same-account reauthentication preserves an uncertain memory draft and its exact retry payload',async()=>{
 const app=appWith({saveFragment:async()=>{throw new ApiError(0,'Unknown');},login:async()=>({username:'alice'}),fragmentPage:async()=>({items:[],page:0,hasNext:false}),stages:async()=>[]});app.state.memoryDraft=stateFns.createFragmentDraft();app.state.memoryDraft.form.body='private';await app.saveMemoryDraft();const draft=app.state.memoryDraft;app.failure(new ApiError(401,'Expired'));app.username.value='alice';await app.signIn();assert.equal(app.state.memoryDraft,draft);assert.equal(app.state.memoryDraft.attempt.uncertain,true);
});
for(const kind of ['fragment','topic'] as const)for(const committed of [true,false])test(`${kind} ambiguous edit recovery reads the server and explicitly rebases without duplicate photos (${committed?'committed':'not committed'})`,async()=>{
 const file=new File(['private'],'p.png',{type:'image/png'});const original=kind==='fragment'?fragment():topic({title:'Before',description:'',entryIds:['e1']});
 const latest=kind==='fragment'?fragment({version:committed?1:0,body:committed?'Attempted':'source'}):topic({title:committed?'Attempted':'Before',description:'',entryIds:['e1']});
 if(kind==='topic')latest.topic.version=committed?1:0;else latest.photos=committed?[{id:'confirmed-photo'}]:[];
 let writes=0,reads=0;const save=async()=>{writes++;throw new ApiError(writes===1?0:409,'Unknown or conflict');};
 const app=appWith({saveFragment:save,saveTopic:save,fragment:async()=>{reads++;return latest;},topic:async()=>{reads++;return latest;}});
 app.state.memoryDraft=kind==='fragment'?stateFns.createFragmentDraft(original):stateFns.createTopicDraft(original);
 app.state.memoryDraft.form[kind==='fragment'?'body':'title']='Attempted';if(kind==='fragment')app.state.memoryDraft.files=[file];
 await app.saveMemoryDraft();await app.saveMemoryDraft();assert.equal(app.state.memoryDraft.attempt.uncertain,true);
 await app.readMemoryVersion();assert.equal(reads,1);assert.equal(writes,2,'inspection cannot write');assert.ok(app.state.memoryConflict);
 app.rebaseMemoryDraft();assert.equal(writes,2);assert.equal(app.state.memoryDraft.form.version,committed?1:0);assert.equal(app.state.memoryDraft.form[kind==='fragment'?'body':'title'],'Attempted');assert.equal(app.state.memoryDraft.attempt,undefined);
 if(kind==='fragment'){assert.deepEqual(app.state.memoryDraft.files,committed?[]:[file]);assert.deepEqual(app.state.memoryDraft.heldFiles,committed?[file]:[]);}
});
test('unresolved previously attempted photos stay in memory and block accidental form completion',async()=>{
 let calls=0;const app=appWith({saveFragment:async()=>{calls++;return fragment();}});app.state.memoryDraft=stateFns.createFragmentDraft();const photo=new File(['private'],'p.png',{type:'image/png'});app.state.memoryDraft.heldFiles=[photo];app.state.memoryDraft.form.body='kept';await app.saveMemoryDraft();assert.equal(calls,0);assert.equal(app.state.memoryDraft.form.body,'kept');assert.deepEqual(app.state.memoryDraft.heldFiles,[photo]);assert.match(app.error.value,/逐张核对/);
});
test('lost conversion response remains explicitly recoverable after same-account login discovers the linked entry',async()=>{
 const linked=fragment({convertedEntryId:'already-created',version:1});const app=appWith({convertFragment:async()=>{throw new ApiError(0,'Lost response');},login:async()=>({username:'alice'}),fragmentPage:async()=>({items:[linked],page:0,hasNext:false}),stages:async()=>[]});
 app.state.conversion=stateFns.createConversionDraft(fragment());app.state.conversion.form.stageId='s1';await app.saveConversion();const attempt=app.state.conversion.attempt;
 app.failure(new ApiError(401,'Expired'));app.username.value='alice';await app.signIn();assert.equal(app.state.conversion.attempt,attempt);assert.equal(app.resolvedConversion.value.fragment.convertedEntryId,'already-created');
 app.acknowledgeConversion();assert.ok(app.state.conversion,'declining explicit resolution preserves the draft');
});
