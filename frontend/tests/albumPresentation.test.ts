import {test} from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync,existsSync} from 'node:fs';
import * as vue from 'vue';
import {renderToString} from '@vue/server-renderer';
import {compile} from '@vue/compiler-dom';
import ts from 'typescript';
import {localPhotoUrl} from '../src/services/localPhotos.ts';
import {stageYears,reflectionTargetHash,routeHash,categories,precisions,changeDatePrecision,choosePhotoFiles,createEntryDraft} from '../src/production/state.ts';

function component(name:string,props:Record<string,unknown>){
 const path=new URL(`../src/album/${name}.vue`,import.meta.url);
 assert.ok(existsSync(path),`production ${name} component is available`);
 const source=readFileSync(path,'utf8');
 const script=source.match(/<script setup lang="ts">([\s\S]*?)<\/script>/)![1].replace(/^import .*\n/gm,'').replaceAll('import.meta.env.BASE_URL',JSON.stringify('/app/'));
 const names=ts.createSourceFile('component.ts',script,ts.ScriptTarget.ES2022,true).statements.flatMap(s=>ts.isFunctionDeclaration(s)&&s.name?[s.name.text]:ts.isVariableStatement(s)?s.declarationList.declarations.flatMap(d=>ts.isIdentifier(d.name)?[d.name.text]:[]):[]);
 const events:unknown[][]=[];
 const bindings=new Function('deps',`const {computed,ref,watch,nextTick,onBeforeUnmount,localPhotoUrl,stageYears,reflectionTargetHash,routeHash,categories,precisions,changeDatePrecision,choosePhotoFiles,defineProps,defineEmits,withDefaults}=deps;${ts.transpile(script,{target:ts.ScriptTarget.ES2022,module:ts.ModuleKind.ESNext})};return {${names.join(',')}};`)({...vue,onBeforeUnmount:()=>{},localPhotoUrl,stageYears,reflectionTargetHash,routeHash,categories,precisions,changeDatePrecision,choosePhotoFiles,withDefaults:(value:any,defaults:any)=>({...defaults,...value}),defineProps:()=>props,defineEmits:()=>(...args:unknown[])=>events.push(args)});
 const render=new Function('Vue',ts.transpile(compile(source.match(/<template>([\s\S]*)<\/template>/)![1],{mode:'function',prefixIdentifiers:true,expressionPlugins:['typescript']}).code,{target:ts.ScriptTarget.ES2022,module:ts.ModuleKind.None}))(vue);
 const view=vue.defineComponent({props:Object.keys(props),setup:()=>({...bindings,stageYears,reflectionTargetHash,routeHash,categories,precisions}),render});
 return {bindings,events,async html(){const app=vue.createSSRApp(view,props);app.component('AlbumIcon',{render:()=>vue.h('svg',{'aria-hidden':true})});return await renderToString(app);}};
}
const entry=(id='private-id')=>({id,title:'保留标题（示例）',body:'示例记录：这是用户原文 <script>',feelings:'原有感受',dateLabel:'时间不详',categoryLabel:'日常',stageId:null,stageTitle:null,highlight:false,deleted:false});

test('production album renders only current supplied entries and literal user text without synthetic record photos',async()=>{
 const view=component('AlbumCollection',{items:[{entry:entry(),photos:[],reflections:[]}],busy:false,active:true});
 const html=await view.html();assert.match(html,/保留标题（示例）/);assert.match(html,/示例记录：这是用户原文 &lt;script&gt;/);assert.match(html,/时间不详/);assert.doesNotMatch(html,/<img|album-ocean|示例配图/);assert.equal((html.match(/class="album-grid-reading"/g)||[]).length,1);
});
test('album reads only same-origin authorized media and hides unavailable image while requesting session validation',async()=>{
 const view=component('AlbumCollection',{items:[{entry:entry(),photos:[{id:'photo/one'}],reflections:[]}],busy:false,active:true});
 assert.match(await view.html(),/src="\/media\/photo%2Fone\?thumbnail=true"/);view.bindings.onError('photo/one');const html=await view.html();assert.doesNotMatch(html,/<img/);assert.match(html,/暂时无法读取/);assert.deepEqual(view.events,[['unavailable']]);
});
test('album never requests photos belonging to a trashed record',async()=>{
 const view=component('AlbumCollection',{items:[{entry:{...entry(),deleted:true},photos:[{id:'trashed-photo'}],reflections:[]}],busy:false,active:true});const html=await view.html();assert.doesNotMatch(html,/\/media\/|<img/);assert.match(html,/#\/entries\/private-id\?trash=true/);
});
test('home uses clearly decorative cover and summary-only recent entries without inventing photos or archive counts',async()=>{
 const stage={id:'stage',title:'真实章节',summary:'原有简介',startYear:2020,endYear:null,ongoing:true,experienceCount:27,reflectionCount:3};
 const html=await component('AlbumHome',{home:{stages:[stage],recentEntries:[entry()],latestReflection:null},cover:stage}).html();assert.match(html,/AI 生成装饰封面/);assert.match(html,/27 段经历/);assert.match(html,/保留标题（示例）/);assert.match(html,/示例记录：这是用户原文 &lt;script&gt;/);assert.doesNotMatch(html,/\/media\//);assert.match(html,/本页最近/);assert.match(html,/#\/entries"/);assert.match(html,/#\/review"/);assert.match(html,/整理档案/);
});
test('empty home offers chapter and entry creation with no invented life content',async()=>{
 const html=await component('AlbumHome',{home:{stages:[],recentEntries:[],latestReflection:null},cover:null}).html();assert.match(html,/#\/chapters\/new/);assert.match(html,/#\/write/);assert.match(html,/还没有章节/);assert.match(html,/记下第一段经历/);
});


test('the writing spread keeps all real fields and the native file input inside the disabled safety fieldset',async()=>{
 const draft=createEntryDraft();draft.form.body='本页未保存正文';const html=await component('../production/EditorForm',{draft,stages:[],busy:true,fields:{}}).html();
 assert.match(html,/<fieldset disabled>/);assert.match(html,/class="album-editor-writing"/);assert.match(html,/class="album-editor-metadata"/);
 for(const id of ['entry-title','entry-body','entry-feelings','date-precision','entry-date','entry-category','entry-stage','entry-place','entry-mood','entry-tags','entry-photos'])assert.match(html,new RegExp(`id="${id}"`));
 assert.equal((html.match(/type="file"/g)||[]).length,1);assert.match(html,/本页未保存正文/);
});
test('comparison renders the selected reflection verbatim without silently selecting another one',async()=>{
 const selected={entry:entry(),photos:[],reflections:[{id:'first',body:'较早的理解',createdAt:'2021-01-01'},{id:'selected',body:'示例感悟：用户保留的原文',createdAt:'2026-10-08'}]};
 const html=await component('../memory/ReflectionComparison',{entries:[],selected,reflectionId:'selected',busy:false}).html();assert.match(html,/<p class="comparison-prose">示例感悟：用户保留的原文<\/p>/);assert.doesNotMatch(html,/<p class="comparison-prose">较早的理解/);assert.match(html,/原有感受/);assert.match(html,/&lt;script&gt;/);
});


test('the album removes private media while its parent privacy gate is locked and can resume without a cached photo selection',async()=>{
 const props={items:[{entry:entry(),photos:[{id:'private-photo'}],reflections:[]}],busy:false,active:true};const view=component('AlbumCollection',props);assert.match(await view.html(),/\/media\/private-photo/);
 props.active=false;assert.doesNotMatch(await view.html(),/<img|\/media\//);props.items=[];assert.doesNotMatch(await view.html(),/private-photo|保留标题/);
 props.active=true;props.items=[{entry:{...entry('new-owner'),title:'新账号记录'},photos:[],reflections:[]}];const html=await view.html();assert.match(html,/新账号记录/);assert.doesNotMatch(html,/private-photo|保留标题/);
});


test('entry photo grid loads thumbnails and reveals original links only for the selected photo',async()=>{
 const view=component('../production/PhotoGallery',{photos:[{id:'p/1'}],removedPhotos:[{id:'removed'}],busy:false,readonly:false});
 const html=await view.html();
 assert.match(html,/src="\/media\/p%2F1\?thumbnail=true"/);assert.match(html,/aria-haspopup="dialog"/);assert.doesNotMatch(html,/href="\/media\/p%2F1"/);assert.match(html,/恢复照片/);assert.doesNotMatch(html,/\/media\/removed/);
 view.bindings.choosePreview('p/1');const selected=await view.html();assert.match(selected,/href="\/media\/p%2F1"/);assert.doesNotMatch(selected,/\/media\/removed/);
 const full=await component('../production/PhotoGallery',{photos:Array.from({length:6},(_,i)=>({id:String(i)})),removedPhotos:[{id:'removed'}],busy:false,readonly:false}).html();assert.match(full,/<button[^>]*disabled[^>]*>恢复照片/);assert.match(full,/6/);
 const trash=await component('../production/PhotoGallery',{photos:[],removedPhotos:[{id:'removed'}],busy:false,readonly:true}).html();assert.doesNotMatch(trash,/<img|<button/);
});
test('fragment cards keep original links, thumbnail grids and explicit recoverable controls outside converted records',async()=>{
 const base={draft:null,conversion:null,stages:[],busy:false,error:'',preview:false,allowManagement:true,photoUrl:(id:string,thumbnail=false)=>`/api/fragments/photos/${encodeURIComponent(id)}${thumbnail?'?thumbnail=true':''}`};
 const fragment={id:'f1',body:'private',dateLabel:'时间不详',createdAt:'2026-10-09',deleted:false,convertedEntryId:null};
 const html=await component('../memory/FragmentInbox',{...base,items:[{fragment,photos:[{id:'p/1'}],removedPhotos:[{id:'removed'}]}]}).html();assert.match(html,/src="\/api\/fragments\/photos\/p%2F1\?thumbnail=true"/);assert.match(html,/href="\/api\/fragments\/photos\/p%2F1"/);assert.match(html,/移除照片/);assert.match(html,/恢复照片/);assert.doesNotMatch(html,/\/photos\/removed/);
 const converted=await component('../memory/FragmentInbox',{...base,items:[{fragment:{...fragment,convertedEntryId:'e1'},photos:[{id:'p1'}],removedPhotos:[{id:'removed'}]}]}).html();assert.doesNotMatch(converted,/移除照片|恢复照片/);
});
test('upload copy explains privately retained original location metadata and unsupported formats',async()=>{
 const entry=await component('../production/EditorForm',{draft:createEntryDraft(),stages:[],busy:false,fields:{}}).html();
 const fragment=await component('../memory/FragmentInbox',{items:[],draft:{form:{body:'',precision:'UNKNOWN'},files:[],date:''},conversion:null,stages:[],busy:false,error:'',preview:false,allowManagement:true,photoUrl:()=>''}).html();
 for(const html of [entry,fragment]){assert.match(html,/EXIF/);assert.match(html,/位置/);assert.match(html,/HEIC/);assert.match(html,/RAW/);assert.match(html,/2000 万|20.*million/);}
});

test('demo gallery offers explicit recovery without requesting private production media',async()=>{
 const html=await component('../demo/components/PhotoGallery',{photos:[],removedPhotos:[{id:'demo-sky'}],busy:false,readonly:false}).html();assert.match(html,/恢复示例/);assert.match(html,/演示|临时/);assert.doesNotMatch(html,/\/media\/|\/api\//);
});
