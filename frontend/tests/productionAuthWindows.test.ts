import {horizontalSwipe} from '../src/album/swipe.ts';
import {withRecoveryApi} from './helpers/recoveryApi.ts';
import * as recoveryFns from '../src/production/serverDrafts.ts';
import * as safetyFns from '../src/production/safetyCenter.ts';
import {test} from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import ts from 'typescript';
import * as vue from 'vue';
import {compile} from '@vue/compiler-dom';
import * as stateFns from '../src/production/state.ts';
import * as navFns from '../src/album/primaryNavigation.ts';
import {ApiError} from '../src/services/api.ts';

const source=readFileSync(new URL('../src/ProductionApp.vue',import.meta.url),'utf8').match(/<script setup lang="ts">([\s\S]*?)<\/script>/)![1].replace(/^import .*\n/gm,'').replace('import.meta.env.BASE_URL',JSON.stringify('/app/'));
const javascript=ts.transpile(source,{target:ts.ScriptTarget.ES2022,module:ts.ModuleKind.ESNext});
const names=['watch','computed','nextTick','onMounted','onUnmounted','reactive','ref','api','ApiError','location','history','window','document',...Object.keys(stateFns),...Object.keys(recoveryFns),...Object.keys(safetyFns),...Object.keys(navFns)];
const bindings=ts.createSourceFile('ProductionApp.ts',source,ts.ScriptTarget.ES2022,true).statements.flatMap(statement=>ts.isFunctionDeclaration(statement)&&statement.name?[statement.name.text]:ts.isVariableStatement(statement)?statement.declarationList.declarations.flatMap(declaration=>ts.isIdentifier(declaration.name)?[declaration.name.text]:[]):[]);
const factory=new Function('deps',`const {${names.join(',')}}=deps;\n${javascript}\nreturn {${bindings.join(',')}};`);
function events(){const listeners=new Map<string,Set<Function>>();return {listeners,addEventListener(name:string,fn:Function){if(!listeners.has(name))listeners.set(name,new Set());listeners.get(name)!.add(fn);},removeEventListener(name:string,fn:Function){listeners.get(name)?.delete(fn);},dispatch(name:string,event:any={}){for(const fn of [...listeners.get(name)||[]])fn(event);}};}
function channelHub(){
 const instances:any[]=[];const messages:any[]=[];
 class Channel {
  name:string;closed=false;events=events();constructor(name:string){this.name=name;instances.push(this);}
  addEventListener(name:string,fn:Function){this.events.addEventListener(name,fn);}
  removeEventListener(name:string,fn:Function){this.events.removeEventListener(name,fn);}
  postMessage(data:unknown){messages.push(structuredClone(data));for(const other of instances)if(other!==this&&!other.closed&&other.name===this.name)other.events.dispatch('message',{data});}
  close(){this.closed=true;}
 }
 return {Channel,instances,messages};
}
function makeApp(api:any,Channel?:any,windowOverrides:Record<string,unknown>={},navigation?:{location:any;history:any}){
 const mounted:Function[]=[],unmounted:Function[]=[];
 const window={...events(),scrollTo(){},confirm:()=>true,...(Channel?{BroadcastChannel:Channel}:{}),...windowOverrides};
 const document={...events(),visibilityState:'visible',title:'',getElementById:()=>null};
 const app=factory({...vue,...stateFns,...recoveryFns,...safetyFns,...navFns,ApiError,api:withRecoveryApi(api),window,document,onMounted:(fn:Function)=>mounted.push(fn),onUnmounted:(fn:Function)=>unmounted.push(fn),location:navigation?.location||{hash:'#/settings',pathname:'/app/',search:''},history:navigation?.history||{state:null,replaceState(){},pushState(){}}});
 return {...app,window,document,async mount(){for(const fn of mounted)await fn();},unmount(){for(const fn of unmounted)fn();}};
}
const emptyHome=()=>({stages:[],recentEntries:[],latestReflection:null});
const flush=async()=>{await Promise.resolve();await Promise.resolve();await Promise.resolve();};

// Both documents deliberately remain visible: visibilitychange alone cannot
// invalidate private UI in two side-by-side browser windows.
test('logout in one visible window locks another immediately then clears only displayed data after expiry',async()=>{
 const hub=channelHub();let session:string|null='alice';let release!:(value:unknown)=>void,reject!:(reason:unknown)=>void;
 const first=makeApp({session:async()=>({username:session}),logout:async()=>{session=null;}},hub.Channel);
 let delayed=false;const second=makeApp({session:async()=>{if(delayed)return await new Promise((resolve,no)=>{release=resolve;reject=no;});return {username:session};}},hub.Channel);
 await first.mount();await second.mount();second.state.draft=stateFns.createEntryDraft();second.state.draft.form.body='private unsaved text';second.state.home={...emptyHome(),latestReflection:{body:'private saved text'}};delayed=true;
 await first.signOut();assert.equal(second.document.visibilityState,'visible');assert.equal(second.privacyLocked.value,true,'the receiving window must hide before its session read resolves');
 assert.deepEqual(hub.messages,['recheck'],'only a fixed non-sensitive signal may be broadcast');assert.equal(second.state.username,'alice');
 reject(new ApiError(401,'Expired'));await flush();assert.equal(second.state.username,null);assert.equal(second.state.home,null);assert.equal(second.state.draft.form.body,'private unsaved text');assert.equal(hub.messages.length,1,'received checks must not broadcast again');first.unmount();second.unmount();
});

test('confirmed account switch in another window discards previous-account drafts after gated validation',async()=>{
 const hub=channelHub();let session='alice';let release!:(value:unknown)=>void;
 const first=makeApp({session:async()=>({username:session}),login:async()=>{session='bob';return {username:'bob'};},home:async()=>emptyHome()},hub.Channel);
 let delayed=false;const second=makeApp({session:async()=>delayed?await new Promise(resolve=>{release=resolve;}):{username:session}},hub.Channel);
 await first.mount();await second.mount();second.state.draft=stateFns.createStageDraft();second.state.draft.form.title='alice private';delayed=true;
 first.username.value='bob';first.password.value='synthetic';await first.signIn();assert.equal(second.privacyLocked.value,true);assert.deepEqual(hub.messages,['recheck']);
 release({username:'bob'});await flush();assert.equal(second.state.username,null);assert.equal(second.state.draft,null);assert.equal(hub.messages.length,1);first.unmount();second.unmount();
});

test('a visible pane stays readable on blur, mutations remain locked, and focus verifies the account',async()=>{
 let delayed=false,release!:(value:unknown)=>void;const app=makeApp({session:async()=>delayed?await new Promise(resolve=>{release=resolve;}):{username:'alice'}});
 await app.mount();app.window.dispatch('blur');assert.equal(app.privacyLocked.value,true);assert.equal(app.privateViewLocked.value,false);delayed=true;app.window.dispatch('focus');assert.equal(app.privacy.status,'checking');assert.equal(app.privateViewLocked.value,true);
 release({username:'alice'});await flush();assert.equal(app.privacyLocked.value,false);app.unmount();
 assert.equal(app.window.listeners.get('focus')?.size,0);assert.equal(app.window.listeners.get('blur')?.size,0);
});

test('stale focus check cannot reveal private content after a newer cross-window account change',async()=>{
 const hub=channelHub();const pending:{resolve:(value:any)=>void}[]=[];let delayed=false;
 const app=makeApp({session:async()=>delayed?await new Promise(resolve=>pending.push({resolve})):{username:'alice'}},hub.Channel);await app.mount();delayed=true;
 app.window.dispatch('blur');app.window.dispatch('focus');const other=new hub.Channel('jianzhang-auth');other.postMessage('recheck');
 assert.equal(pending.length,2);pending[1].resolve({username:'bob'});await flush();assert.equal(app.state.username,null);
 pending[0].resolve({username:'alice'});await flush();assert.equal(app.state.username,null);assert.equal(app.state.home,null);app.unmount();other.close();
});

test('unknown logout requests revalidation without claiming another window has logged out',async()=>{
 const hub=channelHub();const first=makeApp({session:async()=>({username:'alice'}),logout:async()=>{throw new ApiError(0,'Unknown logout');}},hub.Channel);
 const second=makeApp({session:async()=>({username:'alice'})},hub.Channel);await first.mount();await second.mount();await first.signOut();await flush();
 assert.equal(first.logoutPending.value,true);assert.equal(second.state.username,'alice');assert.equal(second.privacyLocked.value,false);assert.deepEqual(hub.messages,['recheck']);first.unmount();second.unmount();
});

test('teardown closes ephemeral auth channels and removes message listeners',async()=>{
 const hub=channelHub();const app=makeApp({session:async()=>({username:'alice'})},hub.Channel);await app.mount();assert.equal(hub.instances.length,1);app.unmount();
 assert.equal(hub.instances[0].closed,true);assert.equal(hub.instances[0].events.listeners.get('message')?.size,0);
});

test('queued mutation calls while blurred or revalidation-pending make no protected requests',async()=>{
 const calls:string[]=[];let delayed=false,release!:(value:unknown)=>void;
 const deny=(name:string)=>async()=>{calls.push(name);throw new Error('Protected request must not start');};
 const app=makeApp({session:async()=>delayed?await new Promise(resolve=>{release=resolve;}):{username:'alice'},saveEntry:deny('entry'),setHighlight:deny('highlight'),saveStage:deny('stage'),reflectEntry:deny('reflection'),trash:deny('trash'),restore:deny('restore'),removePhoto:deny('photo'),export:deny('export')});await app.mount();
 app.state.draft=stateFns.createEntryDraft();app.state.draft.form.body='Alice private';app.state.draft.form.precision='UNKNOWN';app.state.reflection={kind:'entry',id:'entry',title:'entry',body:'Alice reflection',submissionKey:'key'};
 const item={entry:{id:'entry',version:0,title:'Alice entry',body:'private'},photos:[{id:'photo'}],reflections:[]};app.state.entry=item;
 app.window.dispatch('blur');
 for(const run of [()=>app.saveDraft(),()=>app.saveReflection(),()=>app.favorite(item),()=>app.moveToTrash(),()=>app.restore(item),()=>app.removePhoto('photo'),()=>app.downloadArchive()])await run();
 assert.deepEqual(calls,[]);delayed=true;app.window.dispatch('focus');await app.saveDraft();assert.deepEqual(calls,[]);release({username:'alice'});await flush();assert.equal(app.state.draft.form.body,'Alice private');app.unmount();
});

test('SESSION_CHANGED rejects Alice draft rather than retaining it for a Bob replay',async()=>{
 const changed=Object.assign(new ApiError(401,'Account changed'),{code:'SESSION_CHANGED'});let writes=0;
 const app=makeApp({session:async()=>({username:'alice'}),saveEntry:async()=>{writes++;throw changed;}});await app.mount();
 app.state.draft=stateFns.createEntryDraft();app.state.draft.form.body='Alice private';app.state.draft.form.precision='UNKNOWN';await app.saveDraft();
 assert.equal(writes,1);assert.equal(app.state.username,null);assert.equal(app.state.draft,null);assert.equal(app.state.draftOwner,null);assert.equal(app.state.entry,null);app.unmount();
});

test('mismatched-account logout clears this window without claiming the current server session ended',async()=>{
 const changed=Object.assign(new ApiError(401,'Account changed'),{code:'SESSION_CHANGED'});
 const app=makeApp({session:async()=>({username:'alice'}),logout:async()=>{throw changed;}});await app.mount();await app.signOut();
 assert.equal(app.state.username,null);assert.equal(app.logoutPending.value,false);assert.match(app.authNote?.value||'',/当前会话未退出/);app.unmount();
});

test('file-picker blur and focus preserve File identity and do not cancel an already-started upload',async()=>{
 let release!:(value:any)=>void,started!:()=>void;const uploading=new Promise<void>(resolve=>{started=resolve;});const photo=new File(['private photo'],'memory.png',{type:'image/png'});
 const app=makeApp({session:async()=>({username:'alice'}),saveEntry:async()=>{started();return await new Promise(resolve=>{release=resolve;});},entry:async()=>({entry:{id:'saved',version:0},photos:[],reflections:[]})});await app.mount();
 app.state.draft=stateFns.createEntryDraft();app.state.draft.form.body='memory';app.state.draft.form.precision='UNKNOWN';app.state.draft.files=[photo];const original=app.state.draft;
 app.window.dispatch('blur');app.window.dispatch('focus');await flush();assert.equal(app.state.draft,original);assert.equal(app.state.draft.files[0],photo);
 const saving=app.saveDraft();await uploading;app.window.dispatch('blur');assert.equal(app.state.draft,original);release({entry:{...original.form,id:'saved',version:0},photos:[{id:'photo'}],reflections:[]});await saving;
 assert.equal(app.state.username,'alice');assert.equal(app.state.draft,null);assert.equal(app.privacyLocked.value,true);app.window.dispatch('focus');await flush();assert.equal(app.privacyLocked.value,false);app.unmount();
});

test('actual compiled template retains the mounted editor and file input during temporary privacy checks',async()=>{
 const app=makeApp({session:async()=>({username:'alice'})});await app.mount();app.route.value={kind:'entryEditor'};app.state.draft=stateFns.createEntryDraft();
 const template=readFileSync(new URL('../src/ProductionApp.vue',import.meta.url),'utf8').match(/<template>([\s\S]*)<\/template>/)![1];
 const render=new Function('Vue',compile(template,{mode:'function',prefixIdentifiers:true}).code)(vue);
 type Node={tag:string;props:Record<string,any>;children:Node[];options:any[];parent:Node|null;tagName:string;addEventListener:Function;removeEventListener:Function;setAttribute:Function;classList:{add:Function}};
 const node=(tag:string):Node=>{const result:Node={tag,props:{},children:[],options:[],parent:null,tagName:tag.toUpperCase(),addEventListener(){},removeEventListener(){},setAttribute(name:string,value:string){result.props[name]=value;},classList:{add(value:string){result.props.class=(result.props.class||'')+' '+value;}}};return result;};
 function insert(child:Node,parent:Node,anchor?:Node|null){if(child.parent)child.parent.children.splice(child.parent.children.indexOf(child),1);child.parent=parent;const index=anchor?parent.children.indexOf(anchor):-1;if(index<0)parent.children.push(child);else parent.children.splice(index,0,child);}
 const renderer=vue.createRenderer<Node,Node>({createElement:tag=>node(tag),createText:()=>node('text'),createComment:()=>node('comment'),setText(){},setElementText(){},parentNode:child=>child.parent,nextSibling:child=>child.parent?.children[child.parent.children.indexOf(child)+1]||null,insert,remove(child){if(child.parent)child.parent.children.splice(child.parent.children.indexOf(child),1);child.parent=null;},patchProp(element,key,_old,value){element.props[key]=value;},insertStaticContent(_content,parent,anchor){const child=node('static');insert(child,parent,anchor);return [child,child];}});
 let mounts=0,unmounts=0;const Editor=vue.defineComponent({setup(){vue.onMounted(()=>mounts++);vue.onUnmounted(()=>unmounts++);return ()=>vue.h('input',{type:'file','data-test-picker':true});}});
 const view=renderer.createApp({setup:()=>({...app,primaryTabs:navFns.primaryTabs,categories:stateFns.categories}),render});view.component('EditorForm',Editor);view.component('AlbumCollection',{props:['active'],setup:(props:any)=>()=>props.active?vue.h('img',{'data-private-album-photo':true}):null});for(const name of ['BookNavigation','AlbumIcon','AlbumHome','AnnualReview','TimelineBook','ReflectionSection','EntryCollection','PhotoGallery','FragmentInbox','RecallDesk','TopicEditor','ReflectionComparison','SafetySettings','DraftRecovery'])view.component(name,{render:()=>null});
 const root=node('root');view.mount(root);await vue.nextTick();
 const find=(target:Node,predicate:(node:Node)=>boolean):Node|undefined=>predicate(target)?target:target.children.map(child=>find(child,predicate)).find(Boolean);
 const picker=find(root,item=>item.props['data-test-picker']);assert.ok(picker);assert.equal(mounts,1);
 app.window.dispatch('blur');await vue.nextTick();assert.equal(unmounts,0,'temporary privacy gating must not destroy a file chooser target');assert.equal(find(root,item=>item.props['data-test-picker']),picker);
 const region=find(root,item=>item.props.class==='j-private-region');assert.ok(region);assert.equal(region.props.hidden,false);assert.equal(region.props.inert,true);
 app.window.dispatch('focus');await flush();await vue.nextTick();assert.equal(find(root,item=>item.props['data-test-picker']),picker);assert.equal(mounts,1);
 app.route.value={kind:'entries',filters:{}};app.state.draft=null;app.state.page={items:[{entry:{id:'album-private'},photos:[{id:'private-photo'}],reflections:[]}],page:0,hasNext:false};await vue.nextTick();
 assert.ok(find(root,item=>item.props['data-private-album-photo']),'verified album receives an active media binding');
 app.window.dispatch('blur');await vue.nextTick();assert.ok(find(root,item=>item.props['data-private-album-photo']),'visible unfocused pane must not blank its verified pictures');
 app.document.visibilityState='hidden';app.document.dispatch('visibilitychange');await vue.nextTick();assert.equal(find(root,item=>item.props['data-private-album-photo']),undefined,'truly hidden page cannot render private media');
 app.document.visibilityState='visible';app.window.dispatch('focus');await flush();await vue.nextTick();assert.ok(find(root,item=>item.props['data-private-album-photo']));
 app.state.username=null;await vue.nextTick();assert.equal(find(root,item=>item.props['data-private-album-photo']),undefined,'account clearing destroys the album');assert.equal(unmounts,1,'leaving the editor destroys it once');view.unmount();app.unmount();
});

test('server draft recovery is explicit, uses target version, and blocks photo-less uncertain retry',async()=>{
 const stored={id:'server-draft',kind:'entry',revision:1,targetId:null,targetVersion:null,submissionKey:'key',form:{body:'private recovered',precision:'UNKNOWN',date:''},attempt:{submissionKey:'key',targetId:null,targetVersion:null,form:{body:'original',precision:'UNKNOWN',date:''},uncertain:true,hadFiles:true},createdAt:'2026-10-08T00:00:00Z',updatedAt:'2026-10-08T00:00:00Z',expiresAt:'2026-10-15T00:00:00Z',target:{status:'NEW',currentVersion:null,currentId:null}};let writes=0;
 const app=makeApp({session:async()=>({username:'alice'}),serverDrafts:async()=>[stored],recoverServerDraft:async()=>stored,saveEntry:async()=>{writes++;},stages:async()=>[]});await app.mount();app.route.value={kind:'entryEditor'};await app.recoveryManager.refresh();assert.equal(app.state.draft,null);await app.recoverPrivateDraft(stored);assert.equal(app.state.draft.form.body,'private recovered');await app.saveDraft();assert.equal(writes,0);assert.match(app.error.value,/照片/);app.unmount();
});
test('recovery cannot reveal a prior owner after delayed final-record hydration',async()=>{
 let release!:(v:any)=>void;const stored={id:'server-draft',kind:'entry',revision:1,targetId:'entry',targetVersion:4,submissionKey:'key',form:{body:'alice secret',precision:'UNKNOWN',date:''},attempt:null,expiresAt:'2026-10-15T00:00:00Z',target:{status:'CURRENT',currentVersion:4,currentId:'entry'}};
 const app=makeApp({session:async()=>({username:'alice'}),recoverServerDraft:async()=>stored,entry:async()=>await new Promise(resolve=>release=resolve)});await app.mount();const recovering=app.recoverPrivateDraft(stored);await flush();app.failure(new ApiError(401,'changed',{},'SESSION_CHANGED'));app.state.username='bob';release({entry:{id:'entry',version:4},photos:[],reflections:[]});await recovering;assert.equal(app.state.draft,null);assert.equal(app.recoveryState.preview,null);app.unmount();
});
test('final photo submission starts only after the immutable server draft checkpoint succeeds',async()=>{
 const order:string[]=[];let checkpoint:any;const app=makeApp({session:async()=>({username:'alice'}),saveServerDraft:async(id:string,write:any)=>{checkpoint=write;order.push('checkpoint');return {...write,id,revision:1,expiresAt:'2026-10-15T00:00:00Z'};},discardServerDraft:async()=>{},saveEntry:async(form:any)=>{order.push('final');return {entry:{...form,id:'saved',version:0},photos:[],reflections:[]};},entry:async()=>({entry:{id:'saved',version:0},photos:[],reflections:[]})});await app.mount();app.state.draft=stateFns.createEntryDraft();app.state.draft.form.body='text';app.state.draft.form.precision='UNKNOWN';app.state.draft.files=[new File(['photo'],'private.png')];await app.saveDraft();assert.deepEqual(order,['checkpoint','final']);assert.equal(checkpoint.attempt.hadFiles,true);assert.equal(checkpoint.attempt.form.body,'text');app.unmount();
});
test('privacy locking during the pre-submit checkpoint prevents the final request from starting',async()=>{
 let release!:(v:any)=>void,started!:()=>void;const checkpointStarted=new Promise<void>(resolve=>{started=resolve;});let writes=0;const app=makeApp({session:async()=>({username:'alice'}),saveServerDraft:async(id:string,write:any)=>{started();return await new Promise(resolve=>{release=()=>resolve({...write,id,revision:1,expiresAt:'2026-10-15T00:00:00Z'});});},saveEntry:async()=>{writes++;}});await app.mount();app.state.draft=stateFns.createEntryDraft();app.state.draft.form.body='still here';app.state.draft.form.precision='UNKNOWN';const saving=app.saveDraft();await checkpointStarted;app.window.dispatch('blur');release({});await saving;assert.equal(writes,0);assert.equal(app.state.draft.form.body,'still here');app.unmount();
});
test('ambiguous entry edit preserves its original photo attempt through autosave and refreshed recovery',async()=>{
 const record={id:'entry',version:1,body:'server',precision:'UNKNOWN',deleted:false};let stored:any;let writes=0;const app=makeApp({session:async()=>({username:'alice'}),saveServerDraft:async(id:string,write:any)=>{stored={...write,id,revision:write.revision+1,expiresAt:'2026-10-15T00:00:00Z',target:{status:'CURRENT',currentId:'entry',currentVersion:1}};return stored;},saveEntry:async()=>{writes++;throw new ApiError(0,'lost response');},recoverServerDraft:async()=>stored,entry:async()=>({entry:record,photos:[],reflections:[]})});await app.mount();app.state.draft=stateFns.createEntryDraft(record as any);app.state.draft.form.body='original edit';const photo=new File(['photo'],'private.png');app.state.draft.files=[photo];await app.saveDraft();assert.equal(app.state.draft.attempt?.uncertain,true);app.state.draft.form.body='later edit';await app.recoveryManager.flush();assert.equal(stored.attempt.form.body,'original edit');assert.equal(stored.attempt.hadFiles,true);assert.equal(stored.attempt.uncertain,true);assert.equal(app.state.draft.attempt.files[0],photo);app.state.draft=null;await app.recoverPrivateDraft(stored);assert.equal(app.state.draft.form.body,'later edit');assert.equal(app.state.draft.attempt.form.body,'original edit');assert.equal(app.recoveryManager.canSubmit(app.state.draft),false);await app.saveDraft();assert.equal(writes,1);app.unmount();
});
test('entry edit conflict inspection preserves the draft until explicit server-version replacement',async()=>{
 const latest={entry:{id:'entry',version:2,body:'confirmed server version',precision:'UNKNOWN',deleted:false},photos:[{id:'saved-photo'}],reflections:[]};let writes=0;const app=makeApp({session:async()=>({username:'alice'}),entry:async()=>latest,saveEntry:async()=>{writes++;}});await app.mount();app.state.draft=stateFns.createEntryDraft({...latest.entry,version:1} as any);app.state.draft.form.body='local draft';const original=app.state.draft;await app.readEntryVersion();assert.equal(app.state.draft,original);assert.equal(app.entryConflict.value.entry.version,2);await app.useServerEntryVersion();assert.equal(app.state.draft.form.body,'confirmed server version');assert.equal(app.state.draft.form.version,2);assert.equal(app.state.draft.existingPhotos,1);assert.equal(writes,0);app.unmount();
});
test('an old entry conflict response cannot retarget a different recovered editor',async()=>{const app=makeApp({session:async()=>({username:'alice'})});await app.mount();app.state.draft=stateFns.createEntryDraft({id:'new-target',version:1,body:'keep this',precision:'UNKNOWN'} as any);const draft=app.state.draft;app.entryConflict.value={entry:{id:'previous-target',version:3,body:'different record',deleted:false},photos:[],reflections:[]};await app.useServerEntryVersion();assert.equal(app.state.draft,draft);assert.equal(app.state.draft.id,'new-target');app.unmount();});
test('same-account reauthentication cannot remove recovered missing-photo provenance or permit text-only replay',async()=>{
 const stored={id:'server-draft',kind:'entry',revision:1,targetId:null,targetVersion:null,submissionKey:'key',form:{body:'recovered text',precision:'UNKNOWN',date:''},attempt:{submissionKey:'key',targetId:null,targetVersion:null,form:{body:'original',precision:'UNKNOWN',date:''},uncertain:true,hadFiles:true},expiresAt:'2026-10-15T00:00:00Z',target:{status:'NEW',currentVersion:null,currentId:null}};let writes=0;const app=makeApp({session:async()=>({username:'alice'}),login:async()=>({username:'alice'}),recoverServerDraft:async()=>stored,serverDrafts:async()=>[stored],stages:async()=>[],saveEntry:async()=>{writes++;}});await app.mount();await app.recoverPrivateDraft(stored);assert.equal(app.recoveryManager.canSubmit(app.state.draft),false);app.failure(new ApiError(401,'expired'));assert.ok(app.state.draft);app.username.value='alice';await app.signIn();assert.equal(app.state.username,'alice');assert.equal(app.recoveryManager.canSubmit(app.state.draft),false);assert.equal(recoveryFns.serializeServerDraft(app.state.draft,0).attempt.hadFiles,true);await app.saveDraft();assert.equal(writes,0);app.unmount();
});
test('recovered fragment photo provenance cannot be discarded by the keep-local-text conflict action',async()=>{
 const stored={id:'draft',kind:'fragment',revision:1,targetId:'fragment',targetVersion:1,submissionKey:'key',form:{body:'mine',precision:'UNKNOWN',date:''},attempt:{submissionKey:'key',targetId:'fragment',targetVersion:1,form:{body:'original',precision:'UNKNOWN',date:''},uncertain:true,hadFiles:true},expiresAt:'2026-10-15T00:00:00Z',target:{status:'CURRENT',currentVersion:1,currentId:'fragment'}};const latest={fragment:{id:'fragment',version:1,body:'server',precision:'UNKNOWN',deleted:false,convertedEntryId:null},photos:[]};const app=makeApp({session:async()=>({username:'alice'}),recoverServerDraft:async()=>stored,fragment:async()=>latest});await app.mount();await app.recoverPrivateDraft(stored);await app.readMemoryVersion();app.rebaseMemoryDraft();assert.equal(app.recoveryManager.canSubmit(app.state.memoryDraft),false);assert.equal(app.state.memoryDraft.attempt.filesUnavailable,true);assert.match(app.error.value,/照片/);app.unmount();
});
test('delayed recovery preserves text and photo choices made after replacement confirmation',async()=>{
 let release!:(v:any)=>void;const stored={id:'remote',kind:'entry',revision:1,targetId:null,targetVersion:null,submissionKey:'old-key',form:{body:'saved draft',precision:'UNKNOWN',date:''},attempt:null,expiresAt:'2026-10-15T00:00:00Z',target:{status:'NEW',currentVersion:null,currentId:null}};const app=makeApp({session:async()=>({username:'alice'}),recoverServerDraft:async()=>await new Promise(resolve=>release=resolve)});await app.mount();app.state.draft=stateFns.createEntryDraft();app.state.draft.form.body='confirmed old text';const original=app.state.draft;const restoring=app.recoverPrivateDraft(stored);app.state.draft.form.body='new text while waiting';const photo=new File(['photo'],'later.png');app.state.draft.files.push(photo);release(stored);await restoring;assert.equal(app.state.draft,original);assert.equal(app.state.draft.form.body,'new text while waiting');assert.equal(app.state.draft.files[0],photo);assert.equal(app.recoveryState.preview.id,'remote');assert.match(app.recoveryState.error,/改变|修改/);app.unmount();
});
test('delayed discard preserves local edits made after confirmation instead of clearing the editor',async()=>{
 let release!:()=>void,started!:()=>void;const deleting=new Promise<void>(resolve=>{started=resolve;});const stored={id:'remote',kind:'entry',revision:1,targetId:null,targetVersion:null,submissionKey:'key',form:{body:'saved draft',precision:'UNKNOWN',date:''},attempt:null,expiresAt:'2026-10-15T00:00:00Z',target:{status:'NEW',currentVersion:null,currentId:null}};const app=makeApp({session:async()=>({username:'alice'}),recoverServerDraft:async()=>stored,discardServerDraft:async()=>{started();await new Promise<void>(resolve=>release=resolve);},stages:async()=>[]});await app.mount();await app.recoverPrivateDraft(stored);const original=app.state.draft;const discarding=app.discardPrivateDraft(stored);await deleting;app.state.draft.form.body='later unsaved text';release();await discarding;assert.equal(app.state.draft,original);assert.equal(app.state.draft.form.body,'later unsaved text');app.unmount();
});


test('album view and focus-reading are page-local presentation state that cannot survive route or account clearing',async()=>{
 const app=makeApp({session:async()=>({username:'alice'}),home:async()=>emptyHome()});await app.mount();
 assert.equal(app.collectionMode?.value,'album');assert.equal(app.focusedReading?.value,false);
 app.focusedReading.value=true;app.applyRoute('#/entries');assert.equal(app.focusedReading.value,false);
 app.collectionMode.value='list';app.focusedReading.value=true;app.clearLoaded();assert.equal(app.focusedReading.value,false);assert.equal(app.collectionMode.value,'list');app.state.username=null;assert.equal(app.collectionMode.value,'album');app.unmount();
});

test('successful anonymous sign-in displays the opening book until both data and motion settle',async()=>{
 let finishAuth!:(v:any)=>void,finishHome!:(v:any)=>void,finishMotion!:()=>void;
 const app=makeApp({session:async()=>{throw new ApiError(401,'Anonymous');},login:()=>new Promise(resolve=>{finishAuth=resolve;}),home:()=>new Promise(resolve=>{finishHome=resolve;})},undefined,{matchMedia:()=>({matches:false}),setTimeout:(cb:()=>void)=>{finishMotion=cb;return 1;}});
 await app.mount();app.route.value={kind:'home'};app.username.value='alice';app.password.value='synthetic';
 const pending=app.signIn();await flush();assert.equal(app.openingBook.value,false,'never show success before credentials are verified');
 finishAuth({username:'alice'});await flush();assert.equal(app.openingBook.value,true);assert.equal(app.state.username,'alice');
 finishHome(emptyHome());await flush();assert.equal(app.openingBook.value,true,'fast data should not cut off the opening-book motion');
 finishMotion();await pending;assert.equal(app.openingBook.value,false);assert.ok(app.state.home);assert.equal(app.password.value,'');app.unmount();
});
test('slow archive data keeps the opening screen even after the motion interval',async()=>{
 let finishHome!:(v:any)=>void,finishMotion!:()=>void;
 const app=makeApp({session:async()=>{throw new ApiError(401,'Anonymous');},login:async()=>({username:'alice'}),home:()=>new Promise(resolve=>{finishHome=resolve;})},undefined,{matchMedia:()=>({matches:false}),setTimeout:(cb:()=>void)=>{finishMotion=cb;return 1;}});
 await app.mount();app.route.value={kind:'home'};const pending=app.signIn();await flush();finishMotion();await flush();assert.equal(app.openingBook.value,true);finishHome(emptyHome());await pending;assert.equal(app.openingBook.value,false);app.unmount();
});
test('a rejected login never opens the book, and reduced-motion users have no added delay',async()=>{
 let waits=0;
 const app=makeApp({session:async()=>{throw new ApiError(401,'Anonymous');},login:async()=>{throw new ApiError(401,'Invalid login');}},undefined,{matchMedia:()=>({matches:false}),setTimeout:()=>{waits++;return 1;}});
 await app.mount();await app.signIn();assert.equal(app.openingBook.value,false);assert.equal(app.state.username,null);assert.equal(waits,0);app.unmount();
 const reduced=makeApp({session:async()=>{throw new ApiError(401,'Anonymous');},login:async()=>({username:'alice'}),home:async()=>emptyHome()},undefined,{matchMedia:()=>({matches:true}),setTimeout:()=>{waits++;return 1;}});
 await reduced.mount();reduced.route.value={kind:'home'};await reduced.signIn();assert.equal(reduced.openingBook.value,false);assert.equal(waits,0);assert.ok(reduced.state.home);reduced.unmount();
});
test('an account-change broadcast during the opening motion is revalidated before revealing private data',async()=>{
 let owner:string|null=null,finishMotion!:()=>void;
 const hub=channelHub();
 const app=makeApp({session:async()=>{if(!owner)throw new ApiError(401,'Anonymous');return {username:owner};},login:async()=>{owner='alice';return {username:'alice'};},home:async()=>emptyHome()},hub.Channel,{matchMedia:()=>({matches:false}),setTimeout:(cb:()=>void)=>{finishMotion=cb;return 1;}});
 await app.mount();app.route.value={kind:'home'};const pending=app.signIn();await flush();
 assert.equal(app.openingBook.value,true);owner='bob';const other=new hub.Channel('jianzhang-auth');other.postMessage('recheck');
 assert.equal(app.privacyLocked.value,true);finishMotion();await pending;await flush();
 assert.equal(app.state.username,null);assert.equal(app.state.home,null);assert.equal(app.openingBook.value,false);app.unmount();other.close();
});

test('primary navigation keeps the current page during real target read, then changes destination atomically',async()=>{
 let release!:(value:any)=>void;const page={items:[],page:0,hasNext:false};
 const app=makeApp({session:async()=>({username:'alice'}),home:async()=>emptyHome(),entries:async()=>await new Promise(resolve=>release=resolve),stages:async()=>[]});
 await app.mount();app.applyRoute('#/');await flush();assert.equal(app.route.value.kind,'home');assert.ok(app.state.home);
 app.applyRoute('#/timeline');assert.equal(app.route.value.kind,'home');assert.equal(app.primaryIndex.value,1);assert.ok(app.state.home);assert.equal(app.loading.value,false);
 release(page);await flush();await flush();assert.equal(app.route.value.kind,'timeline');assert.deepEqual(app.state.page,page);assert.equal(app.state.home,null);assert.equal(app.pendingPrimary.value,null);assert.equal(app.sectionMotion.value,'forward');app.unmount();
});
test('a rapid primary hop cannot restore a stale page after account clearing',async()=>{
 let release!:(value:any)=>void;const app=makeApp({session:async()=>({username:'alice'}),home:async()=>emptyHome(),entries:async()=>await new Promise(resolve=>release=resolve),stages:async()=>[],review:async()=>({year:2026,years:[],entries:[]})});
 await app.mount();app.applyRoute('#/');await flush();
 app.applyRoute('#/timeline');app.applyRoute('#/review');await flush();await flush();assert.equal(app.route.value.kind,'review');assert.equal(app.primaryIndex.value,3);
 release({items:[{entry:{id:'stale'}}],page:0,hasNext:false});await flush();assert.equal(app.route.value.kind,'review');assert.equal(app.state.page,null);
 app.applyRoute('#/timeline');stateFns.clearPrivateState(app.state,false);release({items:[{entry:{id:'private'}}],page:0,hasNext:false});await flush();await flush();assert.equal(app.state.page,null);assert.equal(app.pendingPrimary.value,null);app.unmount();
});

test('annual story reads actual records for the selected year and merges only the available source records',async()=>{
 const calls:any[]=[];const memory={entry:{id:'memory',title:'Real memory',highlight:false,deleted:false},photos:[{id:'actual-photo'}],removedPhotos:[],reflections:[]};
 const app=makeApp({session:async()=>({username:'alice'}),review:async(year:number)=>({year:year||2026,years:[2026,2025],total:1,highlights:0,stageCount:1,categoryCounts:[],entries:[]}),entries:async(filters:any)=>{calls.push(filters);return {items:[memory],page:0,hasNext:false};}});
 await app.mount();app.applyRoute('#/review?year=2025');await flush();await flush();
 assert.equal(app.state.review.year,2025);assert.deepEqual(calls,[{year:2025,page:0}]);assert.equal(app.reviewEntries.value[0].photos[0].id,'actual-photo');
 stateFns.clearPrivateState(app.state,false);assert.equal(app.reviewDetails.value.length,0);assert.equal(app.reviewEntries.value.length,0);app.unmount();
});

test('annual overview becomes visible before optional details and stale hydration cannot replace a newer year',async()=>{
 const pending=new Map<number,(value:any)=>void>();
 const overview=(year:number)=>({year,years:[2026,2025],total:1,highlights:1,stageCount:1,categoryCounts:[],entries:[{id:'entry-'+year,title:'Year '+year,deleted:false}]});
 const app=makeApp({session:async()=>({username:'alice'}),home:async()=>emptyHome(),review:async(year:number)=>overview(year),entries:async({year}:any)=>await new Promise(resolve=>pending.set(year,resolve))});
 await app.mount();app.applyRoute('#/');await flush();app.applyRoute('#/review?year=2025');await flush();await flush();
 assert.equal(app.state.review.year,2025);assert.equal(app.pendingPrimary.value,null);assert.equal(app.reviewEntries.value[0].entry.title,'Year 2025');assert.equal(app.reviewHydrating.value,true);
 app.applyRoute('#/review?year=2026');await flush();await flush();assert.equal(app.state.review.year,2026);
 pending.get(2025)!({items:[{entry:{id:'old',title:'Old private detail',deleted:false}}],page:0,hasNext:false});await flush();await flush();assert.equal(app.reviewDetails.value.length,0);
 stateFns.clearPrivateState(app.state,false);pending.get(2026)!({items:[{entry:{id:'new',title:'Private detail',deleted:false}}],page:0,hasNext:false});await flush();await flush();assert.equal(app.reviewDetails.value.length,0);assert.equal(app.reviewHydrating.value,false);app.unmount();
});
test('timeline detail return preserves exact filtered route and settled leaf only within the account',async()=>{
 const leaf=(id:string)=>({entry:{id,title:id,deleted:false},photos:[],removedPhotos:[],reflections:[]});
 const items=[leaf('one'),leaf('two'),leaf('three')];const hash='#/timeline?stageId=stage&q=keep&page=2';
 const app=makeApp({session:async()=>({username:'alice'}),entries:async()=>({items,page:2,hasNext:false}),stages:async()=>[],entry:async(id:string)=>leaf(id)});
 await app.mount();app.navigate(hash);await flush();app.openTimelineEntry('three',{button:0,preventDefault(){}});await flush();
 assert.equal(app.route.value.kind,'entry');assert.equal(app.entryOrigin.value?.hash,hash);assert.equal(app.entryOrigin.value?.leafId,'three');
 app.returnToReadingOrigin({button:0,preventDefault(){}});await flush();assert.equal(app.acceptedHash.value,hash);assert.equal(app.timelineInitialId.value,'three');assert.equal(app.sectionMotion.value,'');
 app.navigate('#/entries/three');await flush();assert.equal(app.entryOrigin.value,null);
 stateFns.clearPrivateState(app.state,false);assert.equal(app.timelineInitialId.value,'');assert.equal(app.entryOrigin.value,null);app.unmount();
});

test('a filtered collection keeps its view and focus only for an entry still on this account page',async()=>{
 const hash='#/entries?q=keep&year=2025&page=2';
 const detail={entry:{id:'kept',title:'合成记录',body:'全文',deleted:false},photos:[],removedPhotos:[],reflections:[]};
 let present=true,focusCount=0;
 const scroll:number[]=[];
 const app=makeApp({
  session:async()=>({username:'alice'}),stages:async()=>[],entry:async()=>detail,
  entries:async()=>({items:present?[detail]:[],page:2,hasNext:false}),
 },undefined,{scrollTo:({top}:{top:number})=>scroll.push(top)});
 await app.mount();
 app.main.value={focus(){},querySelectorAll:()=>[{
  dataset:{albumEntry:'kept'},focus:()=>focusCount++,getBoundingClientRect:()=>({top:25,bottom:60})
 }]};
 app.navigate(hash);await flush();
 for(const visible of [true,false]){
  app.navigate('#/entries/kept',false,{hash,leafId:'kept',pageTop:712,mode:'list'});
  await flush();present=visible;
  app.collectionMode.value='album';
  app.returnToReadingOrigin({button:0,preventDefault(){}});
  await flush();await vue.nextTick();
  assert.equal(app.acceptedHash.value,hash);
  assert.equal(app.collectionMode.value,'list');
  assert.equal(scroll.at(-1),visible?712:0);
  assert.equal(focusCount,1);
 }
 stateFns.clearPrivateState(app.state,false);
 assert.equal(app.readingPositions.size,0);
 assert.equal(app.readingOrigins.size,0);
 app.unmount();
});

test('a replaced home shortcut never restores focus to a different shortcut or entry',async()=>{
 const focused:string[]=[],scroll:number[]=[];
 const app=makeApp({
  session:async()=>({username:'alice'}),home:async()=>emptyHome(),
  entry:async()=>({entry:{id:'old',title:'旧记录',deleted:false},photos:[],removedPhotos:[],reflections:[]})
 },undefined,{scrollTo:({top}:{top:number})=>scroll.push(top)});
 await app.mount();
 const link=(source:string,id:string)=>({
  dataset:{readingSource:source},getAttribute:()=>`#/entries/${id}`,
  focus:()=>focused.push(source),getBoundingClientRect:()=>({top:25,bottom:60})
 });
 app.main.value={focus(){},querySelectorAll:()=>[link('continue','old'),link('recent','new')]};
 app.navigate('#/');await flush();
 app.navigate('#/entries/old',false,{hash:'#/',leafId:'old',pageTop:490,source:'recent'});
 await flush();
 app.returnToReadingOrigin({button:0,preventDefault(){}});
 await flush();await vue.nextTick();
 assert.equal(app.acceptedHash.value,'#/');
 assert.deepEqual(focused,[]);
 assert.equal(scroll.at(-1),0);
 app.unmount();
});

test('actual timeline and annual templates route nested-anchor clicks and restore their reading positions',async()=>{
 const leaf=(id:string)=>({entry:{id,title:id,deleted:false,dateLabel:'2025 年 5 月',occurredOn:'2025-05-01',precision:'DAY',highlight:id==='one',categoryLabel:'日常',body:id,feelings:'真实感受'},photos:[],removedPhotos:[],reflections:[]});
 const items=[leaf('one'),leaf('two'),leaf('three')],hash='#/timeline?stageId=stage&q=keep&page=2';
 let hold=false,missing=false,release!:(value:any)=>void;
 const page=()=>({items:missing?items.slice(0,2):items,page:2,hasNext:false});
 const location={hash:'#/settings',pathname:'/app/',search:''};
 const marks:{state:any;hash:string}[]=[];let cursor=0;
 const history={state:null as any,replaceState(state:any,_:string,url:string){location.hash=url.slice(url.indexOf('#'));this.state=state;marks[cursor]={state,hash:location.hash};},pushState(state:any,_:string,url:string){marks.splice(++cursor);this.replaceState(state,'',url);},
  back(){this.go(-1);app.historyNavigation();},
  go(offset:number){cursor+=offset;const mark=marks[cursor];this.state=mark.state;location.hash=mark.hash;}};
 const app=makeApp({session:async()=>({username:'alice'}),entries:async(filters:any)=>hold&&filters?.year?await new Promise(resolve=>release=resolve):page(),review:async(year:number)=>({year:year||2025,years:[2026,2025],total:3,highlights:1,stageCount:1,categoryCounts:[],entries:[items[0].entry]}),stages:async()=>[],entry:async(id:string)=>leaf(id)},undefined,{matchMedia:()=>({matches:true})},{location,history});
 await app.mount();app.navigate(hash);await flush();
 class TestElement{
  tagName:string;props:Record<string,any>={};children:TestElement[]=[];parent:TestElement|null=null;options:any[]=[];
  tag:string;constructor(tag:string){this.tag=tag;this.tagName=tag.toUpperCase();}
  closest(tag:string):TestElement|null{return this.tag===tag?this:this.parent?.closest(tag)||null;}
  get target(){return this.props.target;}
  getAttribute(name:string){return this.props[name]??null;}
  hasAttribute(name:string){return Object.hasOwn(this.props,name);}
  focused=false;scrolled=false;
  addEventListener(){}removeEventListener(){}focus(){this.focused=true;}scrollIntoView(){this.scrolled=true;}
  getClientRects(){return [];}querySelector(){return null;}
  querySelectorAll(selector:string):TestElement[]{const matches=selector==='a[data-reading-card]'?this.tag==='a'&&this.hasAttribute('data-reading-card'):false;return [...(matches?[this]:[]),...this.children.flatMap(child=>child.querySelectorAll(selector))];}
  setAttribute(name:string,value:string){this.props[name]=value;}
  classList={add:(value:string)=>{this.props.class=(this.props.class||'')+' '+value;}};
 }
 const previousElement=globalThis.Element;Object.defineProperty(globalThis,'Element',{configurable:true,value:TestElement});
 const node=(tag:string)=>new TestElement(tag);
 function insert(child:TestElement,parent:TestElement,anchor?:TestElement|null){if(child.parent)child.parent.children.splice(child.parent.children.indexOf(child),1);child.parent=parent;const index=anchor?parent.children.indexOf(anchor):-1;if(index<0)parent.children.push(child);else parent.children.splice(index,0,child);}
 const renderer=vue.createRenderer<TestElement,TestElement>({createElement:tag=>node(tag),createText:()=>node('text'),createComment:()=>node('comment'),setText(){},setElementText(){},parentNode:child=>child.parent,nextSibling:child=>child.parent?.children[child.parent.children.indexOf(child)+1]||null,insert,remove(child){if(child.parent)child.parent.children.splice(child.parent.children.indexOf(child),1);child.parent=null;},patchProp(element,key,_old,value){element.props[key]=value;},insertStaticContent(_content,parent,anchor){const child=node('static');insert(child,parent,anchor);return [child,child];}});
 const renderOf=(s:string)=>new Function('Vue',ts.transpile(compile(s.match(/<template>([\s\S]*)<\/template>/)![1],{mode:'function',prefixIdentifiers:true,expressionPlugins:['typescript']}).code,{target:ts.ScriptTarget.ES2022}))(vue);
 const bookFile=readFileSync(new URL('../src/album/TimelineBook.vue',import.meta.url),'utf8');
 const bookSource=bookFile.match(/<script setup lang="ts">([\s\S]*?)<\/script>/)![1].replace(/^import .*\n/gm,'').replaceAll('import.meta.env.BASE_URL',JSON.stringify('/app/'));
 const bookBindings=ts.createSourceFile('TimelineBook.ts',bookSource,ts.ScriptTarget.ES2022,true).statements.flatMap(statement=>ts.isFunctionDeclaration(statement)&&statement.name?[statement.name.text]:ts.isVariableStatement(statement)?statement.declarationList.declarations.flatMap(declaration=>ts.isIdentifier(declaration.name)?[declaration.name.text]:[]):[]);
 const bookScript=ts.transpile(bookSource,{target:ts.ScriptTarget.ES2022,module:ts.ModuleKind.ESNext});
 const bookSetup=new Function('horizontalSwipe','vue','inputProps','inputEmit','window',`const {computed,ref,watch,nextTick,onBeforeUnmount,onMounted}=vue;const defineProps=()=>inputProps;const defineEmits=()=>inputEmit;\n${bookScript}\nreturn {${bookBindings.join(',')}};`);
 const Book=vue.defineComponent({props:['items','chapter','busy','active','initialId','initialScroll'],emits:['favorite','read'],setup:(props,{emit})=>bookSetup(horizontalSwipe,vue,props,emit,app.window),render:renderOf(bookFile)});
 const view=renderer.createApp({setup:()=>({...app,categories:stateFns.categories}),render:renderOf(readFileSync(new URL('../src/ProductionApp.vue',import.meta.url),'utf8'))});
 const annualFile=readFileSync(new URL('../src/album/AnnualReview.vue',import.meta.url),'utf8');
 const annualSource=annualFile.match(/<script setup lang="ts">([\s\S]*?)<\/script>/)![1].replace(/^import .*\n/gm,'');
 const annualBindings=ts.createSourceFile('AnnualReview.ts',annualSource,ts.ScriptTarget.ES2022,true).statements.flatMap(statement=>ts.isFunctionDeclaration(statement)&&statement.name?[statement.name.text]:ts.isVariableStatement(statement)?statement.declarationList.declarations.flatMap(declaration=>ts.isIdentifier(declaration.name)?[declaration.name.text]:[]):[]);
 const annualScript=ts.transpile(annualSource,{target:ts.ScriptTarget.ES2022,module:ts.ModuleKind.ESNext});
 const annualSetup=new Function('horizontalSwipe','vue','inputProps','inputEmit',`const {computed,ref,watch,nextTick,onMounted,onBeforeUnmount}=vue;const defineProps=()=>inputProps;const defineEmits=()=>inputEmit;\n${annualScript}\nreturn {${annualBindings.join(',')}};`);
 const Annual=vue.defineComponent({props:['review','entries','busy','active','hydrating','restoreId','restorationReady'],emits:['favorite','year','unavailable','restored'],setup:(props,{emit})=>annualSetup(horizontalSwipe,vue,props,emit),render:renderOf(annualFile)});
 view.component('TimelineBook',Book);view.component('AnnualReview',Annual);for(const name of ['BookNavigation','AlbumIcon','AlbumHome','ReflectionSection','EntryCollection','PhotoGallery','FragmentInbox','RecallDesk','TopicEditor','ReflectionComparison','SafetySettings','DraftRecovery','EditorForm','AlbumCollection'])view.component(name,{render:()=>null});
 const root=node('root');
 const find=(target:TestElement,predicate:(element:TestElement)=>boolean):TestElement|undefined=>predicate(target)?target:target.children.map(child=>find(child,predicate)).find(Boolean);
 function dispatchClick(target:TestElement){
  const event={target,button:0,defaultPrevented:false,preventDefault(){this.defaultPrevented=true;}};
  const path:TestElement[]=[];for(let element:TestElement|null=target;element;element=element.parent)path.push(element);
  for(const element of [...path].reverse())element.props.onClickCapture?.(event);
  for(const element of path)element.props.onClick?.(event);
  return event;
 }
 try{
  view.mount(root);await vue.nextTick();
  const third=find(root,x=>x.tag==='button'&&String(x.props['aria-label']).includes('three'));assert.ok(third);dispatchClick(third);await vue.nextTick();
  const full=find(root,x=>x.tag==='a'&&x.props.href==='#/entries/three');assert.ok(full);
  const textChild=full.children.find(x=>x.tag==='span')||full;
  assert.equal(dispatchClick(textChild).defaultPrevented,true);await flush();await vue.nextTick();
  assert.equal(app.route.value.kind,'entry');assert.equal(app.entryOrigin.value?.hash,hash);assert.equal(app.entryOrigin.value?.leafId,'three');
  const back=find(root,x=>x.tag==='a'&&x.props.href===hash&&x.props.class==='j-back-link');assert.ok(back);dispatchClick(back);await flush();await vue.nextTick();
  assert.equal(cursor,1,'return reuses the timeline history entry');
  assert.equal(app.route.value.kind,'timeline');assert.equal(app.timelineInitialId.value,'three');assert.equal(app.sectionMotion.value,'');
  assert.ok(find(root,x=>x.tag==='button'&&String(x.props['aria-label']).includes('three')&&x.props['aria-current']==='true'));
  app.navigate('#/review');await flush();await flush();await vue.nextTick();
  const annualCard=()=>find(root,x=>x.tag==='a'&&x.props.href==='#/entries/three');
  assert.ok(annualCard());dispatchClick(annualCard()!.children[0]||annualCard()!);await flush();await vue.nextTick();
  assert.equal(app.route.value.kind,'entry');assert.equal(app.entryOrigin.value?.reviewYear,2025);assert.equal(app.entryOrigin.value?.hash,'#/review?year=2025');
  const annualReturn=()=>find(root,x=>x.tag==='a'&&x.props.href==='#/review?year=2025'&&x.props.class==='j-back-link');
  assert.ok(annualReturn());hold=true;dispatchClick(annualReturn()!);await flush();await vue.nextTick();
  assert.equal(app.state.review.year,2025);assert.equal(app.reviewRestoreId.value,'three');assert.equal(annualCard(),undefined);
  release(page());await flush();await vue.nextTick();await vue.nextTick();
  assert.ok(annualCard()?.focused&&annualCard()?.scrolled,'return restores the real card after deferred details');
  assert.equal(app.reviewRestoreId.value,'');
  hold=false;dispatchClick(annualCard()!);await flush();await vue.nextTick();
  hold=true;history.go(-1);app.historyNavigation();await flush();await vue.nextTick();
  assert.equal(app.state.review.year,2025);assert.equal(app.reviewRestoreId.value,'three');
  missing=true;release(page());await flush();await vue.nextTick();await vue.nextTick();
  assert.ok(find(root,x=>x.tag==='h1'&&x.props['aria-label']==='2025')?.focused,'deleted or unavailable card falls back to the year heading');
  hold=false;app.navigate('#/entries/three');await flush();assert.equal(app.entryOrigin.value,null,'direct entry has no review origin');
  stateFns.clearPrivateState(app.state,false);assert.equal(app.reviewRestoreId.value,'');assert.equal(app.entryOrigin.value,null);
 }finally{view.unmount();app.unmount();Object.defineProperty(globalThis,'Element',{configurable:true,value:previousElement});}
});

test('a foreground visibility and focus burst shares only the current in-flight account check',async()=>{
 let calls=0;
 const app=makeApp({session:async()=>{calls++;return {username:'alice'};}});
 await app.mount();
 const initial=calls;
 app.document.visibilityState='hidden';
 app.document.dispatch('visibilitychange');
 app.window.dispatch('blur');
 app.document.visibilityState='visible';
 app.document.dispatch('visibilitychange');
 app.window.dispatch('focus');
 assert.equal(calls,initial+1);
 assert.equal(app.privacyLocked.value,true);
 await flush();
 assert.equal(app.privacyLocked.value,false);
 app.window.dispatch('blur');
 app.window.dispatch('focus');
 assert.equal(calls,initial+2);
 await flush();
 app.unmount();
});

test('home metadata supplies nearby routes and expires at the next privacy or write boundary',async()=>{
 let calls=0;
 const app=makeApp({session:async()=>({username:'alice'}),home:async()=>emptyHome(),stages:async()=>{calls++;return [];}});
 await app.mount();app.installHome(emptyHome());
 await app.directory.load();assert.equal(calls,0);
 app.busy.value=true;app.busy.value=false;
 await app.directory.load();assert.equal(calls,1);
 app.hidden();await app.directory.load();assert.equal(calls,2);
 app.unmount();
});
test('concurrent catalog reads share work but never reuse an invalidated response',async()=>{
 let now=0,calls=0;
 const ready:((v:any)=>void)[]=[];
 const dir=stateFns.createStageDirectory(()=>{calls++;return new Promise(resolve=>ready.push(resolve));},()=>now);
 const stale=dir.load();assert.equal(stale,dir.load());
 dir.clear();const latest=dir.load();
 ready[1]([{id:'current'}]);await latest;ready[0]([{id:'stale'}]);await stale;
 assert.equal((await dir.load())[0].id,'current');
 now=15000;const expired=dir.load();assert.equal(calls,3);ready[2]([]);await expired;
});

test('pagehide starts the pending text write before locking and never retries into a new account',async()=>{
 const calls:any[]=[];
 const app=makeApp({session:async()=>({username:'alice'}),saveServerDraft:async(id:string,w:any,bg:boolean)=>{
  calls.push([w.form.body,bg]);throw new ApiError(0,'offline');
 }});
 await app.mount();
 app.state.draft=stateFns.createEntryDraft();
 app.state.draft.form.body='最后一句';
 app.window.dispatch('pagehide');app.window.dispatch('blur');
 assert.equal(app.privateViewLocked.value,true);
 assert.deepEqual(calls,[['最后一句',true]]);
 await flush();app.window.dispatch('online');assert.equal(calls.length,1);
 stateFns.clearPrivateState(app.state,false);stateFns.resumeForUser(app.state,'bob');
 app.privacy.status='verified';app.windowFocused.value=true;
 app.window.dispatch('online');await flush();assert.equal(calls.length,1);
 app.unmount();assert.equal(app.window.listeners.get('online')?.size,0);
});

test('leaving a timeline or signing out stops its outstanding network read',async()=>{
 const signals:AbortSignal[]=[];
 const app=makeApp({
  session:async()=>({username:'alice'}),home:async()=>emptyHome(),stages:async()=>[],
  entries:(_:unknown,_cards:boolean,signal:AbortSignal)=>new Promise((_,reject)=>{
   signals.push(signal);signal.addEventListener('abort',()=>reject(new ApiError(0,'cancelled')));
  })
 });
 await app.mount();app.applyRoute('#/');await flush();
 app.applyRoute('#/timeline');assert.equal(signals[0].aborted,false);
 app.applyRoute('#/');await flush();assert.equal(signals[0].aborted,true);
 app.applyRoute('#/timeline');stateFns.clearPrivateState(app.state,false);await flush();
 assert.equal(signals[1].aborted,true);
 assert.equal(app.state.page,null);app.unmount();
});
