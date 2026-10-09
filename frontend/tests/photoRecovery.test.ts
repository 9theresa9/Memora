import {test} from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import ts from 'typescript';
import * as vue from 'vue';
import * as stateFns from '../src/production/state.ts';
import * as recoveryFns from '../src/production/serverDrafts.ts';
import * as safetyFns from '../src/production/safetyCenter.ts';
import {ApiClient,ApiError} from '../src/services/api.ts';
import {PreviewApi} from '../src/services/previewApi.ts';
import {withRecoveryApi} from './helpers/recoveryApi.ts';
const json=(value:unknown)=>new Response(JSON.stringify(value),{headers:{'Content-Type':'application/json'}});
test('photo association endpoints encode IDs, send exact versions, and retain both account and CSRF guards',async()=>{
 const requests:{url:string;options:RequestInit}[]=[];
 const api=new ApiClient((async(url:any,options:RequestInit)=>{requests.push({url:String(url),options});if(url==='/api/session')return json({username:'alice'});if(url==='/api/csrf')return json({token:'csrf',headerName:'X-CSRF-TOKEN'});return new Response(null,{status:204});}) as typeof fetch);
 for(const method of ['removePhoto','restorePhoto','removeFragmentPhoto','restoreFragmentPhoto']){assert.equal(typeof (api as any)[method],'function',`${method} exists`);await (api as any)[method]('record/id','photo/id',7);}
 assert.deepEqual(requests.filter(r=>r.options.method==='POST').map(r=>r.url),['/api/entries/record%2Fid/photos/photo%2Fid/remove','/api/entries/record%2Fid/photos/photo%2Fid/restore','/api/fragments/record%2Fid/photos/photo%2Fid/remove','/api/fragments/record%2Fid/photos/photo%2Fid/restore']);
 for(const {options} of requests.filter(r=>r.options.method==='POST')){assert.deepEqual(JSON.parse(String(options.body)),{version:7});assert.equal(new Headers(options.headers).get('X-Archive-Account'),'alice');assert.equal(new Headers(options.headers).get('X-CSRF-TOKEN'),'csrf');assert.equal(options.credentials,'same-origin');}
});
test('preview photo removal retains the association and restoration enforces version and six active photos',async()=>{
 const api=new PreviewApi(),initial=await api.entry('entry-1'),id=initial.photos[0].id;
 await api.removePhoto(initial.entry.id,id,initial.entry.version);
 const removed=await api.entry(initial.entry.id);assert.deepEqual(removed.photos,[]);assert.deepEqual(removed.removedPhotos,[{id}]);
 await assert.rejects(()=>api.restorePhoto(initial.entry.id,id,initial.entry.version),e=>e instanceof Error&&'status'in e&&e.status===409);
 await api.restorePhoto(initial.entry.id,id,removed.entry.version);const restored=await api.entry(initial.entry.id);assert.deepEqual(restored.photos,[{id}]);assert.deepEqual(restored.removedPhotos,[]);
 await api.removePhoto(initial.entry.id,id,restored.entry.version);await api.attachPreviewPhotos(initial.entry.id,Array.from({length:6},(_,i)=>({id:'active-'+i})));
 const full=await api.entry(initial.entry.id);await assert.rejects(()=>api.restorePhoto(full.entry.id,id,full.entry.version),/6/);assert.deepEqual((await api.entry(full.entry.id)).removedPhotos,[{id}]);
});
const source=readFileSync(new URL('../src/ProductionApp.vue',import.meta.url),'utf8').match(/<script setup lang="ts">([\s\S]*?)<\/script>/)![1].replace(/^import .*\n/gm,'').replace('import.meta.env.BASE_URL',JSON.stringify('/app/'));
const names=['watch','computed','nextTick','onMounted','onUnmounted','reactive','ref','api','ApiError','location','history','window','document',...Object.keys(stateFns),...Object.keys(recoveryFns),...Object.keys(safetyFns)];
const factory=new Function('deps',`const {${names.join(',')}}=deps;${ts.transpile(source,{target:ts.ScriptTarget.ES2022,module:ts.ModuleKind.ESNext})};return {state,privacy,blurred,busy,error,notice,removePhoto,restorePhoto:typeof restorePhoto==='function'?restorePhoto:undefined,changeFragmentPhoto:typeof changeFragmentPhoto==='function'?changeFragmentPhoto:undefined,reconcilePhotoChange:typeof reconcilePhotoChange==='function'?reconcilePhotoChange:undefined};`);
function appWith(api:Record<string,unknown>,confirm=true){const prompts:string[]=[];const app=factory({...vue,...stateFns,...recoveryFns,...safetyFns,ApiError,api:withRecoveryApi(api),onMounted(){},onUnmounted(){},location:{hash:'#/entries/e1',pathname:'/app/',search:''},history:{state:null,replaceState(){},pushState(){}},document:{visibilityState:'visible',title:'',getElementById:()=>null},window:{scrollTo(){},confirm:(m:string)=>{prompts.push(m);return confirm;}}});app.state.username='alice';return {...app,prompts};}
const detail=(kind:'entry'|'fragment',removed=false,version=7)=>({[kind]:{id:kind==='entry'?'e1':'f1',version,deleted:false,convertedEntryId:null,body:'private'},photos:removed?[]:[{id:'p1'}],removedPhotos:removed?[{id:'p1'}]:[],reflections:[]});
for(const kind of ['entry','fragment'] as const)for(const restoring of [false,true])test(`${kind} ${restoring?'restore':'remove'} uses captured version and reconciles a lost successful response without another write`,async()=>{
 let writes=0,reads=0;const sent:any[]=[];const method=kind==='entry'?(restoring?'restorePhoto':'removePhoto'):(restoring?'restoreFragmentPhoto':'removeFragmentPhoto');
 const fresh=detail(kind,!restoring,8),api={[method]:async(...args:any[])=>{writes++;sent.push(args);throw new ApiError(0,'Response lost');},[kind]:async()=>{reads++;return fresh;}};
 const app=appWith(api);if(kind==='entry')app.state.entry=detail(kind,restoring);else app.state.fragments=[detail(kind,restoring)];
 const action=kind==='entry'?(restoring?app.restorePhoto:app.removePhoto):app.changeFragmentPhoto;assert.equal(typeof action,'function','photo action is available');
 if(kind==='entry')await action('p1');else await action('f1','p1',restoring);
 assert.equal(writes,1);assert.equal(reads,1);assert.deepEqual(sent[0],[kind==='entry'?'e1':'f1','p1',7]);assert.equal((kind==='entry'?app.state.entry:app.state.fragments[0])[kind].version,8);assert.match(app.notice.value,/确认|恢复|移除/);
 if(!restoring){assert.match(app.prompts[0],/保留|恢复/);assert.doesNotMatch(app.prompts[0],/永久|无法.*恢复/);}
});
test('unreadable photo write outcome blocks fresh writes until an explicit read confirms server state',async()=>{
 let writes=0,reads=0;const app=appWith({removePhoto:async()=>{writes++;throw new ApiError(0,'Lost');},entry:async()=>{if(++reads<3)throw new ApiError(0,'Offline');return detail('entry',true,8);}});app.state.entry=detail('entry');
 await app.removePhoto('p1');await app.removePhoto('p1');assert.equal(writes,1);assert.equal(reads,2);assert.match(app.error.value,/尚未确认|核对/);
 assert.equal(typeof app.reconcilePhotoChange,'function');await app.reconcilePhotoChange();assert.equal(writes,1);assert.equal(app.state.entry.removedPhotos[0].id,'p1');
});
test('a failed photo restore read never implies success or retries using a newer version',async()=>{
 let writes=0;const app=appWith({restorePhoto:async()=>{writes++;throw new ApiError(503,'Unknown');},entry:async()=>detail('entry',true,9)});app.state.entry=detail('entry',true);
 assert.equal(typeof app.restorePhoto,'function');await app.restorePhoto('p1');assert.equal(writes,1);assert.equal(app.state.entry.entry.version,9);assert.match(app.notice.value,/未确认|仍|再次/);assert.doesNotMatch(app.notice.value,/已恢复/);
});
test('photo actions honor cancel, privacy lock, six-photo limit, deleted records and converted fragments',async()=>{
 let writes=0;const api={removePhoto:async()=>{writes++;},restorePhoto:async()=>{writes++;},removeFragmentPhoto:async()=>{writes++;},restoreFragmentPhoto:async()=>{writes++;}};
 const cancelled=appWith(api,false);cancelled.state.entry=detail('entry');await cancelled.removePhoto('p1');
 const app=appWith(api);app.state.entry=detail('entry',true);assert.equal(typeof app.restorePhoto,'function');app.state.entry.photos=Array.from({length:6},(_,i)=>({id:String(i)}));await app.restorePhoto('p1');
 app.state.entry=detail('entry');app.state.entry.entry.deleted=true;await app.removePhoto('p1');
 app.state.fragments=[detail('fragment')];app.state.fragments[0].fragment.convertedEntryId='linked';await app.changeFragmentPhoto('f1','p1',false);
 app.state.entry=detail('entry');app.blurred();await app.removePhoto('p1');await app.restorePhoto('p1');await app.changeFragmentPhoto('f1','p1',false);assert.equal(writes,0);
});
test('late photo responses cannot populate another account',async()=>{
 let resolve!:(value:any)=>void;const app=appWith({removePhoto:async()=>{},entry:async()=>new Promise(r=>resolve=r)});app.state.entry=detail('entry');const request=app.removePhoto('p1');await Promise.resolve();app.state.username='bob';app.state.entry=null;resolve(detail('entry',true,8));await request;assert.equal(app.state.entry,null);
});

test('demo entry controls remove and explicitly restore the same retained local photo',async()=>{
 const source=readFileSync(new URL('../src/PreviewApp.vue',import.meta.url),'utf8').match(/<script setup lang="ts">([\s\S]*?)<\/script>/)![1].replace(/^import .*\n/gm,'').replace('import.meta.env.BASE_URL',JSON.stringify('/demo/'));
 const factory=new Function('deps',`const {${names.join(',')}}=deps;${ts.transpile(source,{target:ts.ScriptTarget.ES2022,module:ts.ModuleKind.ESNext})};return {state,removePhoto,restorePhoto:typeof restorePhoto==='function'?restorePhoto:undefined};`);
 const api=new PreviewApi(),prompts:string[]=[];
 const app=factory({...vue,...stateFns,...recoveryFns,...safetyFns,ApiError,api,onMounted(){},onUnmounted(){},location:{hash:'#/entries/entry-1',pathname:'/demo/',search:''},history:{state:null,replaceState(){},pushState(){}},document:{title:'',getElementById:()=>null},window:{scrollTo(){},confirm:(m:string)=>{prompts.push(m);return true;}}});
 app.state.username='demo';app.state.entry=await api.entry('entry-1');await app.removePhoto('demo-sky');assert.equal(app.state.entry.removedPhotos.length,1);assert.match(prompts[0],/恢复/);assert.equal(typeof app.restorePhoto,'function');await app.restorePhoto('demo-sky');assert.deepEqual(app.state.entry.photos,[{id:'demo-sky'}]);assert.deepEqual(app.state.entry.removedPhotos,[]);
});

test('photo conflict reconciliation reads the new version without replaying a write',async()=>{
 const versions:number[]=[];let reads=0;const app=appWith({removePhoto:async(_id:string,_photo:string,version:number)=>{versions.push(version);throw new ApiError(409,'Stale');},entry:async()=>{reads++;return detail('entry',false,10);}});app.state.entry=detail('entry');
 await app.removePhoto('p1');assert.deepEqual(versions,[7]);assert.equal(reads,1);assert.equal(app.state.entry.entry.version,10);assert.equal(app.state.entry.photos.length,1);assert.doesNotMatch(app.notice.value,/已确认照片移除/);
});
test('photo authentication rejection clears private data without issuing a reconciliation read',async()=>{
 let reads=0;const app=appWith({removePhoto:async()=>{throw new ApiError(401,'Account changed',{},'SESSION_CHANGED');},entry:async()=>{reads++;return detail('entry');}});app.state.entry=detail('entry');await app.removePhoto('p1');assert.equal(reads,0);assert.equal(app.state.username,null);assert.equal(app.state.entry,null);
});
test('an account leaving and returning while photo reconciliation is pending still discards the old response',async()=>{
 let resolve!:(value:any)=>void;const app=appWith({removePhoto:async()=>{},entry:async()=>new Promise(r=>resolve=r)});app.state.entry=detail('entry');const request=app.removePhoto('p1');await Promise.resolve();app.state.username='bob';app.state.username='alice';app.state.entry=detail('entry',false,20);resolve(detail('entry',true,8));await request;assert.equal(app.state.entry.entry.version,20);assert.equal(app.state.entry.photos.length,1);
});
test('malformed reconciliation data cannot replace the saved photo list or allow another write',async()=>{
 let writes=0;const app=appWith({removePhoto:async()=>{writes++;},entry:async()=>({entry:{id:'e1',version:8},photos:[]})});app.state.entry=detail('entry');await app.removePhoto('p1');await app.removePhoto('p1');assert.equal(writes,1);assert.equal(app.state.entry.entry.version,7);assert.equal(app.state.entry.photos.length,1);assert.match(app.error.value,/尚未确认/);
});

test('a pending photo reconciliation prevents a second removal and does not erase another active photo',async()=>{
 let release!:(value:any)=>void,writes=0;const app=appWith({removePhoto:async()=>{writes++;},entry:async()=>new Promise(resolve=>release=resolve)});
 const original=detail('entry');original.photos.push({id:'p2'});app.state.entry=original;const first=app.removePhoto('p1');await Promise.resolve();await app.removePhoto('p2');assert.equal(writes,1);
 const current=detail('entry',true,8);current.photos.push({id:'p2'});release(current);await first;assert.deepEqual(app.state.entry.photos,[{id:'p2'}]);assert.deepEqual(app.state.entry.removedPhotos,[{id:'p1'}]);
});

test('a reconciliation response for the wrong record is rejected without another photo mutation',async()=>{
 let writes=0;const wrong=detail('entry',true,8);wrong.entry.id='other';const app=appWith({removePhoto:async()=>{writes++;},entry:async()=>wrong});app.state.entry=detail('entry');
 await app.removePhoto('p1');await app.removePhoto('p1');assert.equal(writes,1);assert.equal(app.state.entry.entry.id,'e1');assert.deepEqual(app.state.entry.photos,[{id:'p1'}]);assert.match(app.error.value,/尚未确认/);
});
