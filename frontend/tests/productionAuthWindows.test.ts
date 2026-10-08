import {test} from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import ts from 'typescript';
import * as vue from 'vue';
import {compile} from '@vue/compiler-dom';
import * as stateFns from '../src/production/state.ts';
import {ApiError} from '../src/services/api.ts';

const source=readFileSync(new URL('../src/ProductionApp.vue',import.meta.url),'utf8').match(/<script setup lang="ts">([\s\S]*?)<\/script>/)![1].replace(/^import .*\n/gm,'').replace('import.meta.env.BASE_URL',JSON.stringify('/app/'));
const javascript=ts.transpile(source,{target:ts.ScriptTarget.ES2022,module:ts.ModuleKind.ESNext});
const names=['computed','nextTick','onMounted','onUnmounted','reactive','ref','api','ApiError','location','history','window','document',...Object.keys(stateFns)];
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
function makeApp(api:any,Channel?:any){
 const mounted:Function[]=[],unmounted:Function[]=[];
 const window={...events(),scrollTo(){},confirm:()=>true,...(Channel?{BroadcastChannel:Channel}:{})};
 const document={...events(),visibilityState:'visible',title:'',getElementById:()=>null};
 const app=factory({...vue,...stateFns,ApiError,api,window,document,onMounted:(fn:Function)=>mounted.push(fn),onUnmounted:(fn:Function)=>unmounted.push(fn),location:{hash:'#/settings',pathname:'/app/',search:''},history:{state:null,replaceState(){},pushState(){}}});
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

test('blur locks private UI and focus verifies before revealing when BroadcastChannel is unavailable',async()=>{
 let delayed=false,release!:(value:unknown)=>void;const app=makeApp({session:async()=>delayed?await new Promise(resolve=>{release=resolve;}):{username:'alice'}});
 await app.mount();app.window.dispatch('blur');assert.equal(app.privacyLocked.value,true);delayed=true;app.window.dispatch('focus');assert.equal(app.privacy.status,'checking');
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
 const app=makeApp({session:async()=>delayed?await new Promise(resolve=>{release=resolve;}):{username:'alice'},saveEntry:deny('entry'),saveStage:deny('stage'),reflectEntry:deny('reflection'),trash:deny('trash'),restore:deny('restore'),removePhoto:deny('photo'),export:deny('export')});await app.mount();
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
 let release!:(value:any)=>void;const photo=new File(['private photo'],'memory.png',{type:'image/png'});
 const app=makeApp({session:async()=>({username:'alice'}),saveEntry:async()=>await new Promise(resolve=>{release=resolve;}),entry:async()=>({entry:{id:'saved',version:0},photos:[],reflections:[]})});await app.mount();
 app.state.draft=stateFns.createEntryDraft();app.state.draft.form.body='memory';app.state.draft.form.precision='UNKNOWN';app.state.draft.files=[photo];const original=app.state.draft;
 app.window.dispatch('blur');app.window.dispatch('focus');await flush();assert.equal(app.state.draft,original);assert.equal(app.state.draft.files[0],photo);
 const saving=app.saveDraft();app.window.dispatch('blur');assert.equal(app.state.draft,original);release({entry:{...original.form,id:'saved',version:0},photos:[{id:'photo'}],reflections:[]});await saving;
 assert.equal(app.state.username,'alice');assert.equal(app.state.draft,null);assert.equal(app.privacyLocked.value,true);app.window.dispatch('focus');await flush();assert.equal(app.privacyLocked.value,false);app.unmount();
});

test('actual compiled template retains the mounted editor and file input during temporary privacy checks',async()=>{
 const app=makeApp({session:async()=>({username:'alice'})});await app.mount();app.route.value={kind:'entryEditor'};app.state.draft=stateFns.createEntryDraft();
 const template=readFileSync(new URL('../src/ProductionApp.vue',import.meta.url),'utf8').match(/<template>([\s\S]*)<\/template>/)![1];
 const render=new Function('Vue',compile(template,{mode:'function',prefixIdentifiers:true}).code)(vue);
 type Node={tag:string;props:Record<string,any>;children:Node[];parent:Node|null;tagName:string;addEventListener:Function;removeEventListener:Function};
 const node=(tag:string):Node=>({tag,props:{},children:[],parent:null,tagName:tag.toUpperCase(),addEventListener(){},removeEventListener(){}});
 function insert(child:Node,parent:Node,anchor?:Node|null){if(child.parent)child.parent.children.splice(child.parent.children.indexOf(child),1);child.parent=parent;const index=anchor?parent.children.indexOf(anchor):-1;if(index<0)parent.children.push(child);else parent.children.splice(index,0,child);}
 const renderer=vue.createRenderer<Node,Node>({createElement:tag=>node(tag),createText:()=>node('text'),createComment:()=>node('comment'),setText(){},setElementText(){},parentNode:child=>child.parent,nextSibling:child=>child.parent?.children[child.parent.children.indexOf(child)+1]||null,insert,remove(child){if(child.parent)child.parent.children.splice(child.parent.children.indexOf(child),1);child.parent=null;},patchProp(element,key,_old,value){element.props[key]=value;},insertStaticContent(_content,parent,anchor){const child=node('static');insert(child,parent,anchor);return [child,child];}});
 let mounts=0,unmounts=0;const Editor=vue.defineComponent({setup(){vue.onMounted(()=>mounts++);vue.onUnmounted(()=>unmounts++);return ()=>vue.h('input',{type:'file','data-test-picker':true});}});
 const view=renderer.createApp({setup:()=>app,render});view.component('EditorForm',Editor);for(const name of ['ReflectionSection','EntryCollection','PhotoGallery','FragmentInbox','TopicEditor','ReflectionComparison'])view.component(name,{render:()=>null});
 const root=node('root');view.mount(root);await vue.nextTick();
 const find=(target:Node,predicate:(node:Node)=>boolean):Node|undefined=>predicate(target)?target:target.children.map(child=>find(child,predicate)).find(Boolean);
 const picker=find(root,item=>item.props['data-test-picker']);assert.ok(picker);assert.equal(mounts,1);
 app.window.dispatch('blur');await vue.nextTick();assert.equal(unmounts,0,'temporary privacy gating must not destroy a file chooser target');assert.equal(find(root,item=>item.props['data-test-picker']),picker);
 const region=find(root,item=>item.props.class==='j-private-region');assert.ok(region);assert.equal(region.props.hidden,true);assert.equal(region.props.inert,true);
 app.window.dispatch('focus');await flush();await vue.nextTick();assert.equal(find(root,item=>item.props['data-test-picker']),picker);assert.equal(mounts,1);
 app.state.username=null;await vue.nextTick();assert.equal(unmounts,1,'actual logout still destroys the private editor');view.unmount();app.unmount();
});
