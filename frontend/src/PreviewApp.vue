<script setup lang="ts">
import {computed,nextTick,onMounted,onUnmounted,reactive,ref} from 'vue';
import {previewApi as api,ApiError} from './services/previewApi';
import type {EntryDetail,EntryPage,StageDetail} from './services/api';
import {beginSessionCheck,canLeave,categories,chooseCover,clearPrivateState,createPrivacyGate,finishSessionCheck,lockPrivateScreen,createEntryDraft,createPrivateState,createReadFence,createStageDraft,captureDraftAttempt,captureReflectionAttempt,confirmReflectionChanges,draftChangedSinceAttempt,failDraftAttempt,failReflectionAttempt,hasReflectionDraft,reflectionChangedSinceAttempt,retainLaterDraftChanges,entryPayload,favoriteNeedsRefresh,isDraftDirty,isSessionExpired,parseRoute,reflectionTargetHash,resumeForUser,routeHash,stagePayload,stageYears} from './production/state';
import type {DraftAttempt,Filters,ListKind,Route} from './production/state';
import EditorForm from './demo/components/EditorForm.vue';
import ReflectionSection from './demo/components/ReflectionSection.vue';
import EntryCollection from './demo/components/EntryCollection.vue';
import PhotoGallery from './demo/components/PhotoGallery.vue';
import './production/production.css';
import './glass.css';
import MemoryToolsView from './memory/MemoryToolsView.vue';
import {memoryPreview} from './services/memoryPreview';

const base=import.meta.env.BASE_URL;
const initialHash=location.hash||`#/${location.pathname.startsWith(base)?location.pathname.slice(base.length):''}${location.search}`;
const acceptedHash=ref(initialHash||'#/');
const route=ref<Route>(parseRoute(acceptedHash.value));
const state=reactive(createPrivateState());
const memoryDirty=ref(false);
const memoryView=computed(()=>{const p=acceptedHash.value.split('?')[0];return p==='#/fragments'?'fragments':p==='#/topics'?'topics':p==='#/compare'?'compare':null;});
const memoryParams=computed(()=>new URLSearchParams(acceptedHash.value.split('?')[1]||''));
const fence=createReadFence();
const privacyLocked=computed(()=>false);
const main=ref<HTMLElement|null>(null);
const checking=ref(true),loading=ref(false),busy=ref(false);
const error=ref(''),notice=ref(''),fields=ref<Record<string,string>>({}),conflict=ref(false);
const filter=reactive({q:'',year:'',category:'',stageId:'',highlight:false});
const selectedYear=ref(String(new Date().getFullYear()));
const coverUrl=base+'sky-cover.jpg';
const dirty=computed(()=>memoryDirty.value||isDraftDirty(state.draft)||hasReflectionDraft(state.reflection));
const uncertainSubmission=computed(()=>!!state.draft?.attempt?.uncertain||!!state.reflection?.attempt?.uncertain);
const activeNav=computed(()=>memoryView.value?'memory':route.value.kind==='timeline'?'timeline':route.value.kind==='review'?'review':['settings','trash'].includes(route.value.kind)?'settings':['entries','entry','entryEditor'].includes(route.value.kind)?'entries':'home');
const pageTitle=computed(()=>memoryView.value==='fragments'?'片段箱':memoryView.value==='topics'?'人生专题':memoryView.value==='compare'?'当时与现在':activeNav.value==='home'?'人生章节':activeNav.value==='timeline'?'人生时间轴':activeNav.value==='entries'?'经历与感悟':activeNav.value==='review'?'年度回望':'整理与备份');
const listRoute=computed(()=>['entries','timeline','trash'].includes(route.value.kind)?route.value as {kind:ListKind;filters:Filters}:null);
const chapter= computed(()=>state.chapter?.stage);
const entry=computed(()=>state.entry?.entry);
const cover=computed(()=>chooseCover(state.home?.stages||[]));
const stageEntries=computed<EntryDetail[]>(()=>state.chapter?.entries.map(entry=>({entry,photos:[],removedPhotos:[],reflections:[]}))||[]);
const recentEntries=computed<EntryDetail[]>(()=>state.home?.recentEntries.map(entry=>({entry,photos:[],removedPhotos:[],reflections:[]}))||[]);
const reviewEntries=computed<EntryDetail[]>(()=>state.review?.entries.map(entry=>({entry,photos:[],removedPhotos:[],reflections:[]}))||[]);
const serverVersionLink=computed(()=>state.draft?.id?`/${state.draft.kind==='entry'?'entries':'stages'}/${encodeURIComponent(state.draft.id)}`:'');

function clearLoaded(){state.home=null;state.entry=null;state.chapter=null;state.page=null;state.review=null;state.stages=[];}
function resetFeedback(){error.value='';fields.value={};conflict.value=false;}
function failure(reason:unknown,_mutation=false){error.value=reason instanceof Error?reason.message:'这次演示操作没有完成，请重试。';fields.value=reason instanceof ApiError?reason.fields:{};conflict.value=reason instanceof ApiError&&reason.status===409;}
function setFilters(filters:Filters){filter.q=filters.q||'';filter.year=filters.year?.toString()||'';filter.category=filters.category||'';filter.stageId=filters.stageId||'';filter.highlight=!!filters.highlight;}
async function loadRoute(){
 if(!state.username)return;
 if(memoryView.value){loading.value=false;return;}
 const stamp=fence.next(),r=route.value;loading.value=true;resetFeedback();clearLoaded();
 try{
  if(r.kind==='home'){const data=await api.home();if(fence.current(stamp)){state.home=data;state.stages=data.stages;}}
  else if(r.kind==='chapter'){const data=await api.stage(r.id);if(fence.current(stamp))state.chapter=data;}
  else if(r.kind==='entry'){const data=await api.entry(r.id,r.trash);if(fence.current(stamp))state.entry=data;}
  else if(r.kind==='entries'||r.kind==='timeline'||r.kind==='trash'){
   setFilters(r.filters);const [page,stages]=await Promise.all([api.entries(r.filters),api.stages()]);
   if(fence.current(stamp)){state.page=page;state.stages=stages;}
  }else if(r.kind==='review'){const data=await api.review(r.year);if(fence.current(stamp)){state.review=data;selectedYear.value=String(data.year);}}
  else if(r.kind==='entryEditor'){
   const existing=state.draft?.kind==='entry'&&state.draft.id===r.id?state.draft:null;
   const [stages,data]=await Promise.all([api.stages(),r.id&&!existing?api.entry(r.id):Promise.resolve(null)]);
   if(fence.current(stamp)){state.stages=stages;if(!existing)state.draft=createEntryDraft(data?.entry,r.stageId,undefined,data?.photos.length||0);}
  }else if(r.kind==='chapterEditor'){
   const existing=state.draft?.kind==='chapter'&&state.draft.id===r.id;
   const data=r.id&&!existing?await api.stage(r.id):null;
   if(fence.current(stamp)&&!existing)state.draft=createStageDraft(data?.stage);
  }
 }catch(reason){if(fence.current(stamp))failure(reason);}
 finally{if(fence.current(stamp))loading.value=false;}
}
async function focusPage(){await nextTick();document.title=`${pageTitle.value} · 简章`;window.scrollTo({top:0,behavior:'instant'});main.value?.focus({preventScroll:true});}
function permitNavigation(){
 const allowed=canLeave(dirty.value,busy.value,()=>window.confirm(uncertainSubmission.value?'上次提交的结果尚未确认，它可能已经保存。离开会丢失本页的重试信息和草稿，请先确认保存结果。仍然离开吗？':'这一页还有未保存的内容。离开后会丢失这些草稿，确定离开吗？'));
 if(!allowed&&busy.value)notice.value='正在保存，请等操作完成后再翻页。';return allowed;
}
const savedHistory=history.state?.journal;
const historyKey=typeof savedHistory?.key==='string'?savedHistory.key:crypto.randomUUID();
let historyIndex=Number.isInteger(savedHistory?.index)?savedHistory.index:0;
let restoringHistory=false;
function historyState(index:number){return {...history.state,journal:{key:historyKey,index}};}
function applyRoute(hash:string,discardDraft=true){
 if(discardDraft){state.draft=null;state.reflection=null;}
 acceptedHash.value=hash;route.value=parseRoute(hash);notice.value='';void loadRoute();void focusPage();
}
function navigate(hash:string,confirmed=false){
 if(hash===acceptedHash.value)return;
 if(!confirmed&&!permitNavigation())return;
 historyIndex++;history.pushState(historyState(historyIndex),'',base+hash);applyRoute(hash);
}
function historyNavigation(){
 const targetHash=location.hash||'#/';const mark=history.state?.journal;
 const targetIndex=mark?.key===historyKey&&Number.isInteger(mark.index)?mark.index:undefined;
 if(restoringHistory){if(targetHash===acceptedHash.value){restoringHistory=false;}return;}
 if(targetHash===acceptedHash.value){if(targetIndex!==undefined)historyIndex=targetIndex;return;}
 if(!permitNavigation()){
  if(targetIndex!==undefined&&targetIndex!==historyIndex){restoringHistory=true;history.go(historyIndex-targetIndex);}
  else history.replaceState(historyState(historyIndex),'',base+acceptedHash.value);
  return;
 }
 historyIndex=targetIndex??historyIndex+1;
 if(targetIndex===undefined)history.replaceState(historyState(historyIndex),'',base+targetHash);
 applyRoute(targetHash);
}
function linkClick(event:MouseEvent){
 if(event.defaultPrevented||event.button!==0||event.metaKey||event.ctrlKey||event.shiftKey||event.altKey)return;
 const target=event.target instanceof Element?event.target.closest('a'):null;if(!target||target.target==='_blank'||target.hasAttribute('download'))return;
 const href=target.getAttribute('href')||'';
 if(href.startsWith('#/')){event.preventDefault();navigate(href);}
 else if(href&&!href.startsWith('#')&&!permitNavigation())event.preventDefault();
}
function beforeUnload(event:BeforeUnloadEvent){if(dirty.value||busy.value){event.preventDefault();event.returnValue='';}}
async function saveDraft(){
 if(busy.value||privacyLocked.value||!state.draft||!state.username)return;
 busy.value=true;resetFeedback();const draft=state.draft,owner=state.username;
 let attempt:DraftAttempt|undefined;
 try{
  attempt=captureDraftAttempt(draft);
  const result=attempt.kind==='entry'?await api.saveEntry(attempt.form,attempt.id,attempt.files):await api.saveStage(attempt.form,attempt.id);
  const saved='entry' in result?result.entry:result.stage;
  if(!saved||typeof saved.id!=='string'||!Number.isSafeInteger(saved.version))throw new ApiError(502,'示例状态未能确认结果，请按原内容重试。');
  const changed=state.draft!==draft||draftChangedSinceAttempt(draft,attempt);
  if(changed){
   if(state.draft===draft){
    retainLaterDraftChanges(draft,attempt,result);
    // Reauthentication reloads the current route. Keep it attached to the
    // confirmed record without navigating away from the retained later edits.
    const editorHash=draft.kind==='entry'?`#/write?id=${encodeURIComponent(saved.id)}`:`#/chapters/${encodeURIComponent(saved.id)}/edit`;
    acceptedHash.value=editorHash;route.value=parseRoute(editorHash);history.replaceState(historyState(historyIndex),'',base+editorHash);
   }
   if(state.username===owner)notice.value='原提交已确认保存。后来的修改仍保留在编辑页，请检查后再保存修改。';return;
  }
  state.draft=null;
  if(state.username!==owner)return;
  busy.value=false;navigate(`#/${attempt.kind==='entry'?'entries':'chapters'}/${saved.id}`,true);notice.value='已加入本次演示，刷新后重置。';
 }catch(reason){failDraftAttempt(draft,reason instanceof ApiError?reason.status:undefined);failure(reason,true);await nextTick();main.value?.focus({preventScroll:true});}
 finally{busy.value=false;}
}

function openReflection(kind:'entry'|'chapter',id:string,title:string){
 if(busy.value)return;
 if(state.reflection?.id===id&&state.reflection.kind===kind)return;
 if(hasReflectionDraft(state.reflection)&&!window.confirm(state.reflection?.attempt?.uncertain?'上次感悟提交可能已经保存，结果尚未确认。放弃重试信息，改写另一则吗？':'还有一则未保存的感悟。丢弃它，改写这一则吗？'))return;
 state.reflection={kind,id,title,body:'',submissionKey:crypto.randomUUID()};resetFeedback();
 void nextTick(()=>document.getElementById(`reflection-${id}`)?.focus());
}
function cancelReflection(){if(busy.value)return;if(hasReflectionDraft(state.reflection)&&!window.confirm(state.reflection?.attempt?.uncertain?'上次感悟提交可能已经保存，结果尚未确认。确定放弃本页重试信息吗？':'丢弃这则未保存的感悟吗？'))return;state.reflection=null;resetFeedback();}
function updateDetail(data:EntryDetail|StageDetail){
 if('entry' in data){if(state.entry?.entry.id===data.entry.id)state.entry=data;
  if(state.page)state.page={...state.page,items:state.page.items.map(item=>item.entry.id===data.entry.id?data:item)};
  if(state.chapter)state.chapter={...state.chapter,entries:state.chapter.entries.map(item=>item.id===data.entry.id?data.entry:item)};
  if(state.home)state.home={...state.home,recentEntries:state.home.recentEntries.map(item=>item.id===data.entry.id?data.entry:item)};
  if(state.review)state.review={...state.review,entries:state.review.entries.map(item=>item.id===data.entry.id?data.entry:item)};
 }else if(state.chapter?.stage.id===data.stage.id)state.chapter=data;
}
async function saveReflection(){
 const draft=state.reflection;if(busy.value||privacyLocked.value||!draft||(!draft.attempt&&!draft.body.trim())||!state.username)return;
 busy.value=true;resetFeedback();const owner=state.username;
 try{
  const attempt=captureReflectionAttempt(draft),sent=attempt.payload;
  const data=sent.kind==='entry'?await api.reflectEntry(sent.id,sent.body,sent.submissionKey):await api.reflectStage(sent.id,sent.body,sent.submissionKey);
  if(!data||!Array.isArray(data.reflections))throw new ApiError(502,'示例状态未能确认感悟结果，请按原内容重试。');
  const changed=state.reflection!==draft||reflectionChangedSinceAttempt(draft,attempt);
  if(changed){if(state.reflection===draft)confirmReflectionChanges(draft);}else state.reflection=null;
  if(state.username!==owner)return;updateDetail(data);
  notice.value=changed?'原来的感悟已确认追加。后来输入的文字仍保留，尚未保存。':'这则感悟已追加，原来的记录保持不变。';
 }catch(reason){failReflectionAttempt(draft,reason instanceof ApiError?reason.status:undefined);failure(reason,true);}
 finally{busy.value=false;}
}

async function favorite(item:EntryDetail){
 if(busy.value||privacyLocked.value||!state.username)return;busy.value=true;resetFeedback();const owner=state.username;
 try{const form=createEntryDraft(item.entry).form;form.highlight=!form.highlight;const data=await api.saveEntry(form,item.entry.id);if(state.username!==owner)return;updateDetail(data);notice.value=data.entry.highlight?'已珍藏这个时刻。':'已取消珍藏。';if(favoriteNeedsRefresh(route.value,data.entry.highlight)&&!dirty.value)await loadRoute();}
 catch(reason){failure(reason,true);}finally{busy.value=false;}
}
async function moveToTrash(){
 const item=state.entry;if(!item||busy.value||privacyLocked.value||!state.username||!window.confirm('将这段经历移入回收站？文字、照片与感悟都会保留，可以恢复。'))return;
 if(hasReflectionDraft(state.reflection)&&!window.confirm(state.reflection?.attempt?.uncertain?'上次感悟提交可能已经保存，结果尚未确认。放弃本页重试信息并移入回收站吗？':'这则感悟尚未保存。丢弃草稿并移入回收站吗？'))return;
 if(privacyLocked.value)return;
 busy.value=true;resetFeedback();const owner=state.username;
 try{await api.trash(item.entry.id,item.entry.version);if(state.username!==owner)return;state.reflection=null;busy.value=false;navigate('#/trash',true);notice.value='这段示例已移入演示回收站，本次浏览中可以恢复。';}
 catch(reason){failure(reason,true);}finally{busy.value=false;}
}
async function restore(item:EntryDetail){
 if(busy.value||privacyLocked.value||!state.username)return;busy.value=true;resetFeedback();const owner=state.username;
 try{await api.restore(item.entry.id,item.entry.version);if(state.username!==owner)return;if(route.value.kind==='entry'){busy.value=false;navigate(`#/entries/${item.entry.id}`,true);}else await loadRoute();notice.value='经历已恢复，照片与感悟也回到原处。';}
 catch(reason){failure(reason,true);}finally{busy.value=false;}
}
async function removePhoto(photoId:string){
 const item=state.entry;if(busy.value||privacyLocked.value||!state.username||!item||!window.confirm('从本次演示移除这张示例图片？可在「已移除的示例图片」中恢复，刷新后也会重置。'))return;
 if(privacyLocked.value)return;
 busy.value=true;resetFeedback();const owner=state.username;
 try{await api.removePhoto(item.entry.id,photoId,item.entry.version);if(state.username!==owner)return;notice.value='示例图片已移除，可恢复。';const data=await api.entry(item.entry.id);if(state.username===owner)state.entry=data;}
 catch(reason){failure(reason,true);}finally{busy.value=false;}
}
async function restorePhoto(photoId:string){
 const item=state.entry;if(busy.value||!state.username||!item||item.entry.deleted||!item.removedPhotos.some(photo=>photo.id===photoId))return;
 if(item.photos.length>=6){error.value='目前已有 6 张照片，请先移除一张再恢复。';return;}
 busy.value=true;resetFeedback();const owner=state.username;
 try{await api.restorePhoto(item.entry.id,photoId,item.entry.version);const data=await api.entry(item.entry.id);if(state.username===owner){state.entry=data;notice.value='示例图片已恢复。';}}
 catch(reason){failure(reason,true);}finally{busy.value=false;}
}

function applyFilters(){
 if(!listRoute.value)return;
 navigate(routeHash(listRoute.value.kind,{q:filter.q.trim(),year:filter.year?Number(filter.year):undefined,category:filter.category as Filters['category']||undefined,stageId:filter.stageId,highlight:filter.highlight}));
}
function pageLink(page:number){return listRoute.value?routeHash(listRoute.value.kind,{...listRoute.value.filters,page}):'#/entries';}
function openYear(){if(!/^[0-9]{1,4}$/.test(selectedYear.value)||Number(selectedYear.value)<1)return;navigate(`#/review?year=${Number(selectedYear.value)}`);}
async function resetDemo(){if(!permitNavigation())return;await api.reset();memoryPreview.reset();state.draft=null;state.reflection=null;await loadRoute();notice.value='演示已重置，临时内容已清空。';}
onMounted(async()=>{
 history.replaceState(historyState(historyIndex),'',base+acceptedHash.value);
 window.addEventListener('popstate',historyNavigation);window.addEventListener('hashchange',historyNavigation);window.addEventListener('beforeunload',beforeUnload);
 state.username='示例预览';state.draftOwner='示例预览';
 try{await loadRoute();}finally{checking.value=false;void focusPage();}
});
onUnmounted(()=>{fence.invalidate();window.removeEventListener('popstate',historyNavigation);window.removeEventListener('hashchange',historyNavigation);window.removeEventListener('beforeunload',beforeUnload);clearPrivateState(state,false);});
</script>

<template>
 <div class="j-app preview-mode glass-surface" @click.capture="linkClick">
  <a href="#main" class="j-skip" @click.prevent="main?.focus()">跳到主要内容</a>
  <header class="j-header"><div class="j-header-inner"><a href="#/" class="j-brand" aria-label="简章首页"><span aria-hidden="true">简</span>简章</a><nav v-if="state.username" aria-label="主导航" class="j-nav"><a href="#/" :aria-current="activeNav==='home'?'page':undefined">人生章节</a><a href="#/timeline" :aria-current="activeNav==='timeline'?'page':undefined">人生时间轴</a><a href="#/entries" :aria-current="activeNav==='entries'?'page':undefined">经历与感悟</a><a href="#/review" :aria-current="activeNav==='review'?'page':undefined">年度回望</a><a href="#/settings" :aria-current="activeNav==='settings'?'page':undefined">整理与备份</a></nav><a v-if="state.username" href="#/write" class="j-header-write">＋ <span>记一段经历</span></a><span v-else class="j-private-label">私人生活档案</span></div></header>
  <div class="j-preview-ribbon"><strong>示例预览 · 未连接后端 · 刷新后重置</strong><span>仅使用虚构内容，请勿填写真实私密信息</span></div>
  <main id="main" ref="main" tabindex="-1" class="j-main"><nav class="j-memory-tools" aria-label="记忆工具"><a href="#/fragments" :aria-current="memoryView==='fragments'?'page':undefined">片段箱</a><a href="#/topics" :aria-current="memoryView==='topics'?'page':undefined">人生专题</a><a href="#/compare" :aria-current="memoryView==='compare'?'page':undefined">当时与现在</a></nav>
   <p v-if="notice&&!privacyLocked" class="j-notice" role="status">{{notice}}</p>
   <div v-if="error&&!privacyLocked" class="j-error" role="alert"><p>{{error}}</p><ul v-if="Object.keys(fields).length"><li v-for="(message,name) in fields" :key="name">{{message}}</li></ul><button v-if="!state.draft&&!state.reflection&&state.username" type="button" class="j-text-button" :disabled="loading||busy" @click="loadRoute">重新读取这一页</button></div>
   <div v-if="checking" class="j-loading" role="status">正在翻开示例档案…</div>
   <div v-if="!checking&&state.username" class="j-preview-region">
    <div v-if="loading" class="j-loading" role="status">正在翻开这一页…</div>
    <MemoryToolsView v-else-if="memoryView" :key="acceptedHash" :view="memoryView" :entry-id="memoryParams.get('entryId')||undefined" :reflection-id="memoryParams.get('reflectionId')||undefined" @navigate="navigate" @dirty="value=>memoryDirty=value"/><template v-else-if="route.kind==='home'&&state.home">
     <div class="j-book-heading"><span>我的人生档案</span><span>虚构示例 · 仅供体验</span></div>
     <section class="j-cover"><div class="j-cover-copy"><p class="j-cover-state">{{cover?.ongoing?'这一章，还在继续':cover?'留在记忆里的日子':'从第一章开始'}}</p><h1>{{cover?.title||'你的人生，未完待续。'}}</h1><p class="j-cover-summary">{{cover?.summary||'把值得记得的日子，慢慢收成一本书。'}}</p><div class="j-actions"><a :href="cover?`#/chapters/${cover.id}`:'#/chapters/new'" class="j-button j-button-ink">{{cover?'翻开这一章':'开启人生第一章'}}</a><a :href="cover?`#/write?chapter=${cover.id}`:'#/write'" class="j-button j-button-light">＋ 写一段经历</a></div><p v-if="cover" class="j-cover-years">{{stageYears(cover)}}</p></div><figure class="j-sky-print"><img :src="coverUrl" width="1672" height="941" alt="" fetchpriority="high"><figcaption><span>天空与海</span><span>AI 生成装饰封面</span></figcaption></figure></section>
     <section v-if="state.home.latestReflection" class="j-latest-reflection"><div><h2>后来，再读这一页</h2><p class="j-muted">最近留下的感悟</p></div><div class="j-excerpt-page"><p>{{state.home.latestReflection.body}}</p><a :href="reflectionTargetHash(state.home.latestReflection.targetPath)" class="j-excerpt-source"><span>{{state.home.latestReflection.targetTitle}}</span><time>{{state.home.latestReflection.createdAt}}</time><span>继续阅读</span></a></div></section>
     <section class="j-section"><div class="j-section-heading"><h2>人生的不同章节</h2><a href="#/chapters/new" class="j-text-link">＋ 开启新章节</a></div><ol v-if="state.home.stages.length" class="j-chapters"><li v-for="(item,index) in state.home.stages" :key="item.id"><a :href="`#/chapters/${item.id}`"><span class="j-chapter-number">{{String(index+1).padStart(2,'0')}}</span><div><p class="j-muted">{{stageYears(item)}}</p><h3>{{item.title}}</h3><p class="j-chapter-summary">{{item.summary||'还没有写下这一章的简介。'}}</p><p class="j-chapter-counts"><span>{{item.experienceCount}} 段经历</span><span>{{item.reflectionCount}} 则感悟</span><span>翻阅</span></p></div></a></li></ol><p v-else class="j-empty-inline">还没有章节。可以先写经历，等想好名字时再归入章节。</p></section>
     <section class="j-section"><div class="j-section-heading"><h2>最近写下的经历</h2><a href="#/entries" class="j-text-link">查看全部</a></div><EntryCollection v-if="recentEntries.length" :items="recentEntries" :busy="busy" :reflection="null" @favorite="favorite"/><div v-else class="j-empty"><h3>从一个记得的场景开始。</h3><p>不必按时间写，也不必一次写完。</p><a href="#/write" class="j-button j-button-light">记下第一段经历</a></div></section>
    </template>
    <template v-else-if="(route.kind==='entryEditor'||route.kind==='chapterEditor')&&state.draft"><a :href="state.draft.kind==='entry'?'#/entries':'#/'" class="j-back-link">返回{{state.draft.kind==='entry'?'经历与感悟':'人生章节'}}</a><EditorForm :draft="state.draft" :stages="state.stages" :busy="busy" :fields="fields" @save="saveDraft"/></template>
    <article v-else-if="route.kind==='chapter'&&chapter&&state.chapter" class="j-reading-page"><div class="j-page-topline"><a href="#/" class="j-back-link">返回人生章节</a><a :href="`#/chapters/${chapter.id}/edit`" class="j-text-link">整理这一章</a></div><header class="j-detail-header"><p class="j-muted">{{stageYears(chapter)}}</p><h1>{{chapter.title}}</h1><p v-if="chapter.summary" class="j-lead">{{chapter.summary}}</p><p class="j-meta"><span>{{chapter.experienceCount}} 段经历</span><span>{{chapter.reflectionCount}} 则感悟</span><span v-if="chapter.ongoing">正在经历</span></p></header><section class="j-section"><div class="j-section-heading"><h2>收录在这一章</h2><a :href="`#/write?chapter=${chapter.id}`" class="j-button j-button-light">＋ 写一段经历</a></div><EntryCollection v-if="stageEntries.length" :items="stageEntries" :busy="busy" :reflection="null" @favorite="favorite"/><p v-else class="j-empty-inline">这一章还没有经历，先留个位置给未来的故事。</p><a v-if="chapter.experienceCount>state.chapter.entries.length" :href="`#/entries?stageId=${chapter.id}`" class="j-text-link">当前展示最早的 {{state.chapter.entries.length}} 段，分批查看全部经历</a></section><ReflectionSection :reflections="state.chapter.reflections" :target-id="chapter.id" target-kind="chapter" :title="chapter.title" :draft="state.reflection" :busy="busy" @open="openReflection" @save="saveReflection" @cancel="cancelReflection"/></article>
    <article v-else-if="route.kind==='entry'&&entry&&state.entry" class="j-reading-page"><div class="j-page-topline"><a :href="entry.deleted?'#/trash':'#/entries'" class="j-back-link">返回{{entry.deleted?'回收站':'经历与感悟'}}</a><a v-if="!entry.deleted" :href="`#/write?id=${entry.id}`" class="j-text-link">编辑这一段</a></div><p v-if="entry.deleted" class="j-notice">这段经历在回收站中。恢复后可以继续编辑、查看照片和追加感悟。</p><header class="j-detail-header"><p class="j-muted">{{entry.dateLabel}}</p><h1>{{entry.title}}</h1><p class="j-meta"><span>{{entry.categoryLabel}}</span><span v-if="entry.place">{{entry.place}}</span><span v-if="entry.mood">{{entry.mood}}</span><span v-if="entry.highlight">✧ 珍藏时刻</span></p><a v-if="entry.stageId" :href="`#/chapters/${entry.stageId}`" class="j-text-link">收录于：{{entry.stageTitle}}</a></header><div class="j-reading-sheet"><h2 class="j-reading-label">发生的事</h2><p class="j-prose">{{entry.body}}</p><section v-if="entry.feelings" class="j-feelings"><h2>当时的感受</h2><p class="j-prose">{{entry.feelings}}</p></section><p v-if="entry.tags" class="j-tags">标签：{{entry.tags}}</p></div><PhotoGallery :key="entry.id" :photos="state.entry.photos" :removed-photos="state.entry.removedPhotos" :busy="busy" :readonly="entry.deleted" @remove="removePhoto" @restore="restorePhoto" @unavailable="notice='这张示例图片暂时无法显示。'"/><ReflectionSection :reflections="state.entry.reflections" :target-id="entry.id" target-kind="entry" :title="entry.title" :draft="state.reflection" :busy="busy" :readonly="entry.deleted" @open="openReflection" @save="saveReflection" @cancel="cancelReflection"/><div class="j-record-actions"><a v-if="!entry.deleted" :href="`#/compare?entryId=${entry.id}`" class="j-text-link">对照当时与现在</a><button v-if="entry.deleted" type="button" class="j-button j-button-ink" :disabled="busy" @click="restore(state.entry)">恢复经历</button><template v-else><button type="button" class="j-button j-button-light" :disabled="busy" :aria-pressed="entry.highlight" @click="favorite(state.entry)">{{entry.highlight?'取消珍藏':'珍藏这个时刻'}}</button><button type="button" class="j-text-button j-danger" :disabled="busy" @click="moveToTrash">移入回收站</button></template></div></article>
    <template v-else-if="listRoute&&state.page">
     <header class="j-page-heading j-heading-with-action"><div><h1>{{listRoute.kind==='timeline'?'沿着时间，慢慢翻阅。':listRoute.kind==='trash'?'回收站':'经历与感悟'}}</h1><p>{{listRoute.kind==='timeline'?'发生的事、当时的感受、后来的感悟，留在同一段记忆里。':listRoute.kind==='trash'?'移走的经历仍在这里，文字、照片与感悟可以一起恢复。':'那些平常的、特别的、值得记得的日子。'}}</p></div><a v-if="listRoute.kind!=='trash'" href="#/write" class="j-button j-button-ink">＋ 记一段经历</a><a v-else href="#/settings" class="j-text-link">返回整理与备份</a></header>
     <form class="j-filters" @submit.prevent="applyFilters"><div class="j-field j-filter-search"><label for="filter-search">找一段记忆</label><input id="filter-search" v-model="filter.q" type="search" maxlength="200" placeholder="标题、正文、感受、标签或地点"></div><div class="j-field"><label for="filter-year">年份</label><input id="filter-year" v-model="filter.year" type="number" min="1" max="9999" placeholder="全部年份"></div><div class="j-field"><label for="filter-category">类别</label><select id="filter-category" v-model="filter.category"><option value="">全部类别</option><option v-for="item in categories" :key="item.value" :value="item.value">{{item.label}}</option></select></div><div class="j-field"><label for="filter-stage">章节</label><select id="filter-stage" v-model="filter.stageId"><option value="">全部章节</option><option v-for="item in state.stages" :key="item.id" :value="item.id">{{item.title}}</option></select></div><label class="j-check"><input v-model="filter.highlight" type="checkbox">只看珍藏</label><div class="j-actions"><button type="submit" class="j-button j-button-ink" :disabled="busy">查找</button><a :href="`#/${listRoute.kind}`" class="j-text-link">清除筛选</a></div></form>
     <p class="j-results-caption">第 {{state.page.page+1}} 页 · 本页 {{state.page.items.length}} 段经历<span v-if="listRoute.kind==='timeline'">按发生时间从近到远排列，时间不详的记忆排在最后。模糊日期保留原有精度。</span></p>
     <EntryCollection v-if="state.page.items.length" :items="state.page.items" :timeline="listRoute.kind==='timeline'" :trash="listRoute.kind==='trash'" :busy="busy" :reflection="state.reflection" @reflect="openReflection" @save-reflection="saveReflection" @cancel-reflection="cancelReflection" @favorite="favorite" @restore="restore"/>
     <div v-else class="j-empty"><h2>{{listRoute.kind==='trash'?'回收站里没有符合条件的经历。':'还没有找到这一段。'}}</h2><p>可以换一个关键词，或清除筛选再看看。</p><a :href="`#/${listRoute.kind}`" class="j-text-link">查看全部</a></div>
     <nav v-if="state.page.page>0||state.page.hasNext" class="j-pagination" aria-label="经历分页"><a v-if="state.page.page>0" :href="pageLink(state.page.page-1)" class="j-button j-button-light">上一页</a><span v-else></span><span>第 {{state.page.page+1}} 页</span><a v-if="state.page.hasNext" :href="pageLink(state.page.page+1)" class="j-button j-button-light">下一页</a><span v-else></span></nav>
    </template>
    <template v-else-if="route.kind==='review'&&state.review"><header class="j-page-heading j-heading-with-action"><div><h1>{{state.review.year}}，回望这一年。</h1><p>从写下的经历里，看见这一年留下的痕迹。</p></div><form class="j-year-form" @submit.prevent="openYear"><label for="review-year">回望年份</label><div class="j-actions"><input id="review-year" v-model="selectedYear" list="review-years" type="number" min="1" max="9999" required><datalist id="review-years"><option v-for="year in state.review.years" :key="year" :value="year"></option></datalist><button type="submit" class="j-button j-button-light">翻阅</button></div></form></header><div class="j-review-stats"><div><strong>{{state.review.total}}</strong><span>段经历</span></div><div><strong>{{state.review.highlights}}</strong><span>个珍藏时刻</span></div><div><strong>{{state.review.stageCount}}</strong><span>个人生章节</span></div></div><section class="j-section"><h2>这一年的生活侧面</h2><ul class="j-category-counts"><li v-for="item in state.review.categoryCounts" :key="item.label"><span>{{item.label}}</span><strong>{{item.count}} 段</strong></li></ul></section><section class="j-section"><div class="j-section-heading"><h2>这一年的珍藏时刻</h2><a :href="`#/entries?year=${state.review.year}`" class="j-text-link">查看这一年的全部经历</a></div><EntryCollection v-if="reviewEntries.length" :items="reviewEntries" :busy="busy" :reflection="null" @favorite="favorite"/><p v-else class="j-empty-inline">这一年还没有珍藏时刻。可以在经历中选择想珍藏的记忆。</p></section><p class="j-closing">不必急着给这一年下结论。</p></template>
    <template v-else-if="route.kind==='settings'"><header class="j-page-heading"><h1>整理与备份</h1><p>当前为前端示例，试写、珍藏与回收站操作只在本次打开期间有效。</p></header><div class="j-settings"><section><div><h2>回收站</h2><p>查看临时移走的示例经历，将文字和感悟一起恢复。</p></div><a href="#/trash" class="j-button j-button-light">打开回收站</a></section><section><div><h2>完整档案备份</h2><p>正式版的后端存储与 ZIP 导出没有连接到这个公开预览。</p></div><button class="j-button j-button-light" disabled>预览未开放导出</button></section><section><div><h2>重置这次演示</h2><p>清空当前临时操作，恢复最初的虚构示例。</p></div><button class="j-button j-button-light" @click="resetDemo">重置演示</button></section></div></template>
    <div v-else-if="!error" class="j-empty"><h1>这一页不在这里。</h1><p>链接可能已改变，或这段内容已不再可用。</p><a href="#/" class="j-button j-button-light">回到人生章节</a></div>
   </div>
   <footer class="j-footer"><span>简章 · 你的人生，未完待续。</span><span>Vue 前端示例 · 未连接后端</span></footer>
  </main>
  <nav class="j-bottom-nav" aria-label="手机主导航"><a href="#/" :aria-current="activeNav==='home'?'page':undefined">章节</a><a href="#/timeline" :aria-current="activeNav==='timeline'?'page':undefined">时间轴</a><a href="#/entries" :aria-current="activeNav==='entries'?'page':undefined">经历</a><a href="#/review" :aria-current="activeNav==='review'?'page':undefined">回望</a><a href="#/settings" :aria-current="activeNav==='settings'?'page':undefined">整理</a></nav>
 </div>
</template>
