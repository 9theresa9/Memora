<script setup lang="ts">
import {watch,computed,nextTick,onMounted,onUnmounted,reactive,ref} from 'vue';
import {api,ApiError} from './services/api';
import type {EntryDetail,EntryPage,StageDetail,FragmentDetail,TopicDetail,Review} from './services/api';
import {createStageDirectory,applyArchiveDetail,asEntryCards,ambiguousOutcome,captureMemoryAttempt,captureConversionAttempt,choosePhotoFiles,createFragmentDraft,createTopicDraft,createConversionDraft,failMemoryAttempt,isMemoryDirty,memoryChangedSinceAttempt,retainMemoryChanges,selectComparisonReflection,beginSessionCheck,canLeave,categories,chooseCover,clearPrivateState,createPrivacyGate,finishSessionCheck,lockPrivateScreen,createEntryDraft,createPrivateState,createReadFence,createStageDraft,captureDraftAttempt,captureReflectionAttempt,confirmReflectionChanges,draftChangedSinceAttempt,failDraftAttempt,failReflectionAttempt,hasReflectionDraft,reflectionChangedSinceAttempt,retainLaterDraftChanges,entryPayload,favoriteNeedsRefresh,isDraftDirty,isSessionExpired,parseRoute,reflectionTargetHash,resumeForUser,routeHash,stagePayload,stageYears} from './production/state';
import type {Draft,DraftAttempt,Filters,ListKind,Route,MemoryAttempt} from './production/state';
import ReflectionSection from './production/ReflectionSection.vue';
import EntryCollection from './production/EntryCollection.vue';
import DraftRecovery from './production/DraftRecovery.vue';
import YearTrail from './album/YearTrail.vue';
import type {RecallWork} from './memory/recall';
import type {AtlasState} from './memory/atlas';
import {MemoryAtlas,RecallDesk,TopicEditor,FragmentInbox,ReflectionComparison,SafetySettings,EditorForm,PhotoGallery} from './secondaryPages';
import {createSafetyCenter,createSafetyState} from './production/safetyCenter';
import {createDraftRecovery,createRecoveryState,restoreServerDraft} from './production/serverDrafts';
import type {ServerDraftSummary,ServerDraftKind} from './services/api';
import './production/safety.css';
import './production/production.css';
import BookNavigation from './album/BookNavigation.vue';
import AlbumHome from './album/AlbumHome.vue';
import AnnualReview from './album/AnnualReview.vue';
import AlbumCollection from './album/AlbumCollection.vue';
import TimelineBook from './album/TimelineBook.vue';
import AlbumIcon from './album/AlbumIcon.vue';
import {primarySectionIndex,primarySectionMotion,primaryRouteTheme} from './album/primaryNavigation';
import {createCoverMotion,normalizeCoverPoint} from './album/coverMotion';
import './memory/memory.css';
import './album/album.css';
import './album/productionAlbum.css';
import './album/editorial.css';

const base=import.meta.env.BASE_URL;
const initialHash=location.hash||`#/${location.pathname.startsWith(base)?location.pathname.slice(base.length):''}${location.search}`;
const acceptedHash=ref(initialHash||'#/');
const route=ref<Route>(parseRoute(acceptedHash.value));
const state=reactive(createPrivateState());
const fence=createReadFence();
const privacy=reactive(createPrivacyGate());
const windowFocused=ref(typeof document.hasFocus==='function'?document.hasFocus():true);
// In a split-pane browser, losing focus does not itself change the owner.
 // Keep all write guards and inert controls while unfocused. Conceal the
 // displayed archive only on an actual session check, hidden document, or
 // cross-window identity/logout notice.
 const privateViewLocked=computed(()=>!!state.username&&privacy.status!=='verified');
 const privacyLocked=computed(()=>!!state.username&&(privateViewLocked.value||!windowFocused.value));
let authChannel:BroadcastChannel|undefined;
function announceAuthChange(){try{authChannel?.postMessage('recheck');}catch{/* Focus verification remains available if a channel closes. */}}
function receiveAuthChange(event:MessageEvent<unknown>){if(event.data!=='recheck'||!state.username)return;hidden();void checkSession(false);}
const main=ref<HTMLElement|null>(null);
const checking=ref(true),loading=ref(false),busy=ref(false),loginBusy=ref(false),logoutPending=ref(false);
const openingBook=ref(false);
const error=ref(''),notice=ref(''),authNote=ref(''),fields=ref<Record<string,string>>({}),conflict=ref(false);
const username=ref(''),password=ref('');
const initialLoginFlag=new URLSearchParams(location.search||'').get('login');
const loginOpen=ref(initialLoginFlag==='error');
let loginFocusGeneration=0;
 let coverController:ReturnType<typeof createCoverMotion>|null=null;
 let coverMotionElement:HTMLElement|null=null;
 function clearCoverMotion(){coverController?.dispose();coverController=null;coverMotionElement=null;}
 function releaseCoverPointer(){coverController?.rest();}
 function trackCoverPointer(event:PointerEvent){
  if(loginPanelVisible.value||checking.value||event.pointerType!=='mouse'||typeof window.matchMedia!=='function'||!window.matchMedia('(hover: hover) and (pointer: fine) and (prefers-reduced-motion: no-preference)').matches)return;
  const element=event.currentTarget as HTMLElement|null;
  if(!element||typeof window.requestAnimationFrame!=='function')return;
  if(element!==coverMotionElement){
   clearCoverMotion();coverMotionElement=element;
   coverController=createCoverMotion({request:cb=>window.requestAnimationFrame(cb),cancel:id=>window.cancelAnimationFrame(id),emit:point=>{
    const {x,y}=point;
    element.style.setProperty('--memory-camera-x',`${-x*18}px`);
    element.style.setProperty('--memory-camera-y',`${-y*12}px`);
    element.style.setProperty('--memory-book-rx',`${-y*6}deg`);
    element.style.setProperty('--memory-book-ry',`${x*10}deg`);
    element.style.setProperty('--memory-book-x',`${x*11}px`);
    element.style.setProperty('--memory-book-y',`${y*8}px`);
    element.style.setProperty('--memory-glare-x',`${x*18}px`);
    element.style.setProperty('--memory-glare-y',`${y*18}px`);
   }});
  }
  coverController?.move(normalizeCoverPoint(element.getBoundingClientRect(),event.clientX,event.clientY));
 }
const loginPanelVisible=computed(()=>loginOpen.value||logoutPending.value);
if(initialLoginFlag==='error')authNote.value='账号或密码不正确，请重新检查。';
else if(initialLoginFlag==='logout')authNote.value='你已安全退出。';
function openLogin(){
 if(checking.value||loginBusy.value||busy.value)return;
 loginOpen.value=true;clearCoverMotion();const reveal=++loginFocusGeneration;
 const focusField=()=>{if(reveal===loginFocusGeneration&&loginOpen.value&&!loginBusy.value&&document.activeElement?.id!=='password')document.getElementById('username')?.focus({preventScroll:true});};
 void nextTick(()=>{
  if(typeof window.matchMedia==='function'&&!window.matchMedia('(prefers-reduced-motion: reduce)').matches)window.setTimeout(focusField,740);
  else focusField();
 });
}
function openBookFromStage(event:MouseEvent){
 if(loginPanelVisible.value||checking.value)return;
 const stage=event.currentTarget as HTMLElement|null;
 const front=stage?.querySelector('.archive-cover-front')?.getBoundingClientRect();
 if(front&&event.clientX>=front.left&&event.clientX<=front.right&&event.clientY>=front.top&&event.clientY<=front.bottom)openLogin();
}
function closeLogin(){if(loginBusy.value||busy.value||logoutPending.value)return;loginOpen.value=false;loginFocusGeneration++;password.value='';error.value='';void nextTick(()=>{document.getElementById('archive-cover-trigger')?.focus({preventScroll:true});});}
function waitForBookOpening(){
 // An intentional, bounded motion interval runs alongside the real archive read.
 // Reduced-motion and hidden windows never wait just for decoration.
 if(typeof window.matchMedia!=='function'||window.matchMedia('(prefers-reduced-motion: reduce)').matches||document.visibilityState==='hidden')return Promise.resolve();
 return new Promise<void>(resolve=>window.setTimeout(resolve,860));
}

const filter=reactive({q:'',year:'',category:'',stageId:'',highlight:false});
const candidateQuery=ref('');
const reviewDetails=ref<EntryDetail[]>([]);
const reviewHydrating=ref(false);
type ReadingOrigin={hash:string;leafId:string;reviewYear?:number;scroll?:number;pageTop?:number;mode?:'album'|'list';source?:string};
// The history index scopes a settled leaf or annual card to this document.
// No URL, storage, or cross-window message carries the private reading position.
const readingPositions=new Map<number,ReadingOrigin>();
const readingOrigins=new Map<number,ReadingOrigin>();
const timelineInitialId=ref('');
const timelineScroll=ref(0);
const reviewRestoreId=ref('');
const entryOrigin=ref<ReadingOrigin|null>(null);
function returnLabel(origin:ReadingOrigin){
 if(origin.reviewYear)return '返回 '+origin.reviewYear+' 年度回望';
 switch(parseRoute(origin.hash).kind){
  case 'home':return '返回书册';
  case 'chapter':return '返回章节';
  case 'entries':return '返回经历与相册';
  case 'trash':return '返回回收站';
  default:return '返回本章';
 }
}
const art=(name:string,frame=false)=>base+'assets/art-v1/'+name+(frame||window.innerWidth<=800?'-sm':'')+'.webp';
const coverUrl=art('ocean');
const atlas=ref<AtlasState>();
function toggleAtlas(mode:'people'|'places'){
 if(atlas.value?.mode===mode){atlas.value=undefined;return;}
 const selection={mode,selected:'',filter:'',limit:12};
 if(atlas.value)Object.assign(atlas.value,selection);
 else atlas.value={...selection,cards:[],page:0,more:true};
}
const collectionMode=ref<'album'|'list'>('album');
const focusedReading=ref(false);
const lastRead=ref<{id:string;title:string}|null>(null);
const coverName=ref('ocean');
const fragmentPage=ref(0),moreFragments=ref(false),paging=ref(false);
const recallPeriod=ref('');
const recall=ref<RecallWork|null>(null),recallBusy=ref(false);
const recallDirty=computed(()=>!!recall.value&&(!!recall.value.text.trim()||!!recall.value.answer.trim()||recall.value.rows.some(row=>!row.done)));
const dirty=computed(()=>(route.value.kind==='recall'&&recallDirty.value)||isDraftDirty(state.draft)||hasReflectionDraft(state.reflection)||isMemoryDirty(state.memoryDraft)||isMemoryDirty(state.conversion));
const uncertainSubmission=computed(()=>!!state.draft?.attempt?.uncertain||!!state.reflection?.attempt?.uncertain||!!state.memoryDraft?.attempt?.uncertain||!!state.conversion?.attempt?.uncertain);
const sectionMotion=ref<''|'forward'|'backward'>('');
const pendingPrimary=ref<Route|null>(null);
const primaryIndex=computed(()=>primarySectionIndex(pendingPrimary.value?.kind||route.value.kind));
const routeTheme=computed(()=>primaryRouteTheme(route.value.kind));
function routeMotionEnabled(){return typeof window.matchMedia!=='function'||!window.matchMedia('(prefers-reduced-motion: reduce)').matches;}
// A timer can expire before the first composited frame on a busy device.
// Follow only the finite entrance effects, never scroll-driven decorations.
function enterRoute(element:Element,done:()=>void){
 if(!sectionMotion.value||privateViewLocked.value||!routeMotionEnabled()){done();return;}
 if(!element.getAnimations){window.setTimeout(done,560);return;}
 const effects=element.getAnimations({subtree:true}).filter(animation=>
  'animationName' in animation&&/^(archive-(?:cover-volume|left-leaf-open|right-leaf-open|reading-arrive|photo-fan|photo-focus)|chapter-board-open|annual-folio-(?:open|digit))$/.test(String(animation.animationName))
 );
 if(!effects.length){window.setTimeout(done,440);return;}
 void Promise.allSettled(effects.map(effect=>effect.finished)).then(done);
}
function markLeavingRoute(element:Element){
 const html=element as HTMLElement;html.inert=true;html.setAttribute('aria-hidden','true');html.classList.add('archive-route-leaving');
}

const activeNav=computed(()=>['fragments','topics','compare'].includes(route.value.kind)?route.value.kind:route.value.kind==='timeline'?'timeline':route.value.kind==='review'?'review':['settings','trash'].includes(route.value.kind)?'settings':['entries','entry','entryEditor'].includes(route.value.kind)?'entries':'home');
const pageTitle=computed(()=>route.value.kind==='recall'?'拾忆':activeNav.value==='fragments'?'待整理片段':activeNav.value==='topics'?'人生专题':activeNav.value==='compare'?'当时与现在':activeNav.value==='home'?'人生章节':activeNav.value==='timeline'?'人生时间轴':activeNav.value==='entries'?'经历与感悟':activeNav.value==='review'?'年度回望':'整理与备份');
const listRoute=computed(()=>['entries','timeline','trash'].includes(route.value.kind)?route.value as {kind:ListKind;filters:Filters}:null);
const chapter= computed(()=>state.chapter?.stage);
const entry=computed(()=>state.entry?.entry);
const timelineChapter=computed(()=>{const current=route.value;return current.kind==='timeline'&&current.filters.stageId?state.stages.find(stage=>stage.id===current.filters.stageId):undefined;});
const clearListHash=computed(()=>listRoute.value?routeHash(listRoute.value.kind,timelineChapter.value?{stageId:timelineChapter.value.id}:{}):'#/entries');
const cover=computed(()=>chooseCover(state.home?.stages||[]));
const stageEntries=computed<EntryDetail[]>(()=>asEntryCards(state.chapter?.entries));
const reviewEntries=computed<EntryDetail[]>(()=>{
 if(!state.review)return [];
 const details=reviewDetails.value.filter(item=>!item.entry.deleted);
 const summaries=asEntryCards(state.review.entries).filter(item=>!details.some(detail=>detail.entry.id===item.entry.id));
 return [...details,...summaries];
});

const serverVersionLink=computed(()=>state.draft?.id?`/${state.draft.kind==='entry'?'entries':'stages'}/${encodeURIComponent(state.draft.id)}`:'');

const recoveryState=reactive(createRecoveryState()),safetyState=reactive(createSafetyState());
const recoveryBusy=ref(false),entryConflict=ref<EntryDetail|null>(null);
const chapterConflict=ref<StageDetail|null>(null);
let chapterReviewDraft:Draft|null=null;
interface PhotoChange {kind:'entry'|'fragment';recordId:string;photoId:string;version:number;restoring:boolean;owner:string;generation:number}
const photoChangePending=ref<PhotoChange|null>(null);
const activeRecoveryDraft=computed(()=>state.draft?.kind==='entry'?state.draft:state.memoryDraft);
const recoveryKind=computed<ServerDraftKind|null>(()=>route.value.kind==='entryEditor'?'entry':route.value.kind==='fragments'?'fragment':route.value.kind==='topics'?'topic':null);
let privateGeneration=0;
const recoveryManager=createDraftRecovery(api,recoveryState,reason=>failure(reason));
const safetyCenter=createSafetyCenter(api,safetyState,reason=>failure(reason),()=>{
 recall.value=null;fence.invalidate();clearPrivateState(state,false);clearLoaded();password.value='';username.value='';announceAuthChange();
 authNote.value='当前会话已退出，本页的私人内容已清除。成功暂存的文字草稿可在原账号重新登录后恢复。';
});
const directory=createStageDirectory(()=>api.stages());
const stopDirectoryWatch=watch(()=>[state.username,privateViewLocked.value,busy.value],directory.clear,{flush:'sync'});
const stopAccountWatch=watch(()=>state.username,owner=>{atlas.value=undefined;if(owner&&recall.value?.owner!==owner)recall.value=null;if(!owner)recallPeriod.value='';recallBusy.value=false;fence.invalidate();lastRead.value=null;coverName.value='ocean';if(!owner){loginOpen.value=false;openingBook.value=false;}sectionMotion.value='';pendingPrimary.value=null;reviewDetails.value=[];reviewHydrating.value=false;readingPositions.clear();readingOrigins.clear();timelineInitialId.value='';timelineScroll.value=0;reviewRestoreId.value='';entryOrigin.value=null;photoChangePending.value=null;focusedReading.value=false;collectionMode.value='album';privateGeneration++;recoveryBusy.value=false;entryConflict.value=null;chapterConflict.value=null;chapterReviewDraft=null;recoveryManager.setAccount(owner);},{flush:'sync'});
const stopDraftWatch=watch(()=>{
 const draft=activeRecoveryDraft.value;
 // Track text fields and array edits without serializing the manuscript or retry payload.
 return [state.username,privacyLocked.value,busy.value,draft,draft?.attempt?.uncertain,
  draft&&'date' in draft?draft.date:null,draft&&'files' in draft?draft.files.length:0,
  draft?Object.values(draft.form).flat():null];
},(_,previous)=>{
 const draft=activeRecoveryDraft.value;
 const changed=()=>!!draft&&(draft.kind==='entry'?isDraftDirty(draft):isMemoryDirty(draft));
 // Establish the initial state immediately. During typing, compare only after the debounce.
 const entering=draft!==previous?.[3]||previous?.[1]||previous?.[2];
 recoveryManager.observe(draft,!privacyLocked.value&&!busy.value,entering?changed():changed);
},{flush:'sync'});
const stopSafetyWatch=watch(()=>[state.username,privacyLocked.value,route.value.kind],()=>{
 const available=!!state.username&&!privacyLocked.value&&route.value.kind==='settings';safetyCenter.setContext(state.username,available);if(available)void safetyCenter.load();
},{flush:'sync'});
async function revokeSecuritySession(handle?:string){
 if(busy.value||recoveryBusy.value||privacyLocked.value||!state.username)return;
 const current=handle&&safetyState.sessions?.items.find(item=>item.handle===handle)?.current;
 if(current&&!permitNavigation())return;
 if(!window.confirm(current?'结束当前会话并清除本页私人内容吗？成功暂存的文字草稿仍可由原账号恢复。':handle?'结束这个登录会话吗？对方需要重新登录。':'结束其他登录会话吗？当前页面的登录会保留。'))return;
 if(privacyLocked.value)return;busy.value=true;try{await safetyCenter.revoke(handle);}finally{busy.value=false;}
}
function captureEditorFence(){
 const read=()=>{const values=[state.draft,state.memoryDraft,state.conversion,state.reflection];const files:File[]=[];
  for(const value of values){if(value&&'files' in value){files.push(...value.files);if('heldFiles' in value)files.push(...value.heldFiles);}if(value?.attempt&&'files' in value.attempt)files.push(...value.attempt.files);}
  return {values,files,text:JSON.stringify(values)};
 };const before=read();return ()=>{const after=read();return before.text===after.text&&before.values.every((value,index)=>value===after.values[index])&&before.files.length===after.files.length&&before.files.every((file,index)=>file===after.files[index]);};
}
async function recoverPrivateDraft(item:ServerDraftSummary){
 if(busy.value||recoveryBusy.value||privacyLocked.value||!state.username||!permitNavigation())return;
 const owner=state.username,generation=privateGeneration,unchanged=captureEditorFence();recoveryBusy.value=true;
 try{const stored=await recoveryManager.recover(item);if(!stored||state.username!==owner||generation!==privateGeneration)return;
  if(!unchanged()){recoveryState.error='等待恢复时本页内容已改变，已保留后来的修改。请重新确认后再恢复。';return;}
  if(!['NEW','CURRENT'].includes(stored.target.status))return;
  const latest=stored.targetId?(stored.kind==='entry'?await api.entry(stored.targetId):stored.kind==='fragment'?await api.fragment(stored.targetId):await api.topic(stored.targetId)):undefined;
  if(state.username!==owner||generation!==privateGeneration||privacyLocked.value)return;
  if(!unchanged()){recoveryState.error='读取原记录时本页内容已改变，已保留后来的修改。请重新确认后再恢复。';return;}
  if(latest&&(('entry' in latest&&(latest.entry.deleted||latest.entry.version!==stored.targetVersion))||('fragment' in latest&&(latest.fragment.deleted||latest.fragment.convertedEntryId||latest.fragment.version!==stored.targetVersion))||('topic' in latest&&latest.topic.version!==stored.targetVersion))){recoveryState.error='原记录在读取时发生变化，请重新查看草稿后核对。';return;}
  const draft=restoreServerDraft(stored,latest);entryConflict.value=null;
  if(draft.kind==='entry'){state.memoryDraft=null;state.draft=draft;const hash=`#/write${draft.id?'?id='+encodeURIComponent(draft.id):''}`;acceptedHash.value=hash;route.value=parseRoute(hash);history.replaceState(historyState(historyIndex),'',base+hash);}
  else{state.draft=null;state.memoryDraft=draft;}state.conversion=null;state.memoryConflict=null;recoveryManager.adopt(activeRecoveryDraft.value!,stored);
  notice.value='已将草稿放回编辑器，尚未保存到正式记录。请核对后再提交；照片需要单独处理。';
 }catch(reason){if(state.username===owner&&generation===privateGeneration)failure(reason);}finally{if(generation===privateGeneration)recoveryBusy.value=false;}
}
async function discardPrivateDraft(item:ServerDraftSummary){
 if(busy.value||recoveryBusy.value||privacyLocked.value||!state.username||!window.confirm('丢弃这份服务器草稿吗？若正在编辑这份草稿，本页文字与未上传照片也会清除。正式记录不受影响。'))return;
 const generation=privateGeneration,active=recoveryManager.isActive(item.id),unchanged=captureEditorFence();recoveryBusy.value=true;
 try{if(await recoveryManager.discard(item)&&generation===privateGeneration&&active){if(!unchanged()){recoveryState.error='服务器草稿已丢弃，等待期间的新修改仍保留在本页。';const draft=activeRecoveryDraft.value;recoveryManager.observe(draft,!privacyLocked.value&&!busy.value,true);return;}if(state.draft?.kind==='entry')state.draft=null;else state.memoryDraft=null;await loadRoute();}}
 finally{if(generation===privateGeneration)recoveryBusy.value=false;}
}

async function readEntryVersion(){
 const draft=state.draft;if(draft?.kind!=='entry'||!draft.id||busy.value||recoveryBusy.value||privacyLocked.value||!state.username)return;
 const generation=privateGeneration;busy.value=true;resetFeedback();
 try{const latest=await api.entry(draft.id,true);if(generation===privateGeneration&&state.draft===draft)entryConflict.value=latest;}
 catch(reason){if(generation===privateGeneration)failure(reason);}finally{busy.value=false;}
}
async function useServerEntryVersion(){
 const draft=state.draft,latest=entryConflict.value;
 if(draft?.kind!=='entry'||!latest||draft.id!==latest.entry.id||latest.entry.deleted||busy.value||recoveryBusy.value||privacyLocked.value||!state.username)return;
 if(!window.confirm('采用刚查看的服务器版本，并丢弃本页草稿和未上传照片吗？曾经尝试的照片不会再次上传；需要保留的本页文字请先复制。'))return;
 if(privacyLocked.value)return;const generation=privateGeneration;busy.value=true;
 try{await recoveryManager.complete(draft);if(generation!==privateGeneration||state.draft!==draft)return;state.draft=createEntryDraft(latest.entry,'',undefined,latest.photos.length);entryConflict.value=null;resetFeedback();notice.value='已采用核对过的服务器版本。没有重新上传照片，也没有改写正式记录。';}
 finally{busy.value=false;}
}

async function readChapterVersion(){
 const draft=state.draft;if(draft?.kind!=='chapter'||!draft.id||busy.value||recoveryBusy.value||privacyLocked.value||!state.username)return;
 const generation=privateGeneration;busy.value=true;resetFeedback();chapterConflict.value=null;chapterReviewDraft=null;
 try{
  const latest=await api.stage(draft.id);if(generation!==privateGeneration||state.draft!==draft)return;
  const stage=latest?.stage,year=(value:unknown)=>value===null||(Number.isInteger(value)&&Number(value)>=1&&Number(value)<=9999);
  if(!stage||stage.id!==draft.id||!Number.isSafeInteger(stage.version)||stage.version<0||typeof stage.title!=='string'||typeof stage.summary!=='string'||typeof stage.ongoing!=='boolean'||!year(stage.startYear)||!year(stage.endYear)||!Array.isArray(latest.entries)||!Array.isArray(latest.reflections))throw new ApiError(502,'章节版本响应无法读取，请保留本页内容后重新核对。');
  chapterConflict.value=latest;chapterReviewDraft=draft;
 }catch(reason){if(generation===privateGeneration&&state.draft===draft)failure(reason);}finally{busy.value=false;}
}
function applyChapterVersion(keepLocal:boolean){
 const draft=state.draft,latest=chapterConflict.value;
 if(draft?.kind!=='chapter'||draft!==chapterReviewDraft||!latest||draft.id!==latest.stage.id||busy.value||recoveryBusy.value||privacyLocked.value||!state.username)return;
 if(!keepLocal&&!window.confirm('采用刚核对的服务器章节，并丢弃本页未保存的文字吗？正式记录不会被修改。'))return;
 if(privacyLocked.value||state.draft!==draft||draft!==chapterReviewDraft)return;
 const baseline=createStageDraft(latest.stage);
 if(keepLocal){draft.form.version=baseline.form.version;draft.form.submissionKey=baseline.form.submissionKey;draft.initial=baseline.initial;delete draft.attempt;}
 else state.draft=baseline;
 chapterConflict.value=null;chapterReviewDraft=null;resetFeedback();
 notice.value=keepLocal?'已保留本页文字并采用核对过的版本，尚未保存。请检查后再明确保存。':'已采用核对过的服务器章节。没有改写正式记录。';
}
function rebaseChapterDraft(){applyChapterVersion(true);}
function useServerChapterVersion(){applyChapterVersion(false);}

function clearLoaded(){reviewDetails.value=[];reviewHydrating.value=false;focusedReading.value=false;entryConflict.value=null;chapterConflict.value=null;chapterReviewDraft=null;state.home=null;state.entry=null;state.chapter=null;state.page=null;state.review=null;state.stages=[];state.fragments=[];state.topics=[];state.topic=null;state.candidates=null;}
function resetFeedback(){error.value='';fields.value={};conflict.value=false;}
function isAccountChanged(reason:unknown){return reason instanceof ApiError&&'code' in reason&&reason.code==='SESSION_CHANGED';}
function failure(reason:unknown,mutation=false,context:'archive'|'login'='archive',announce=true){
 if(reason instanceof ApiError&&isSessionExpired(reason.status,context)){
  const changed=isAccountChanged(reason);if(changed)recall.value=null;
  fence.invalidate();clearPrivateState(state,!changed);loading.value=false;notice.value='';resetFeedback();if(announce)announceAuthChange();
  filter.q='';filter.year='';filter.category='';filter.stageId='';filter.highlight=false;candidateQuery.value='';
  authNote.value=!changed&&recallDirty.value?'登录已过期。拾忆预览只保留在本页，请用原账号重新登录继续。':changed?'登录账号已改变，原账号的私人内容与草稿已从本页清除。请确认账号后重新登录。':state.draft||state.reflection||state.memoryDraft||state.conversion?'登录已过期。未保存内容仍在本页内存中，请用原账号重新登录继续。已成功暂存的文字可在原账号恢复，保留 7 天；未暂存文字与照片仍需保留本页。':'登录已过期，请重新登录。';
  return;
 }
 error.value=reason instanceof Error?reason.message:'这次操作没有完成，请重试。';
 fields.value=reason instanceof ApiError?reason.fields:{};
 if(reason instanceof ApiError&&reason.status===403&&state.username)void checkSession();
 conflict.value=reason instanceof ApiError&&reason.status===409;
 if(conflict.value)error.value+=' 当前内容没有覆盖服务器。草稿仍留在这一页，请先查看最新版本。';
 if(mutation&&reason instanceof ApiError&&reason.status===0)error.value+=' 保存结果尚未确认，请保留本页后重试；本次提交标识不会改变。';
}
function setFilters(filters:Filters){filter.q=filters.q||'';filter.year=filters.year?.toString()||'';filter.category=filters.category||'';filter.stageId=filters.stageId||'';filter.highlight=!!filters.highlight;}
async function hydrateReview(data:Review,current:()=>boolean){
 if(current()&&data.details){reviewDetails.value=data.details;reviewHydrating.value=false;return;}
 if(!current()||data.total<=0||typeof api.entries!=='function')return;
 reviewHydrating.value=true;
 let details:EntryDetail[]=[];
 try{
  const page=await api.entries({year:data.year,page:0},false,fence.signal);
  if(!current())return;
  details=page.items.filter(item=>!item.entry.deleted).slice(0,6);
  reviewDetails.value=details.slice();
  if(typeof api.entry==='function'){
   const missing=data.entries.filter(item=>!item.deleted&&!details.some(detail=>detail.entry.id===item.id)).slice(0,3);
   const outcomes=await Promise.allSettled(missing.map(item=>api.entry(item.id,false,fence.signal)));
   if(!current())return;
   for(const [index,result] of outcomes.entries()){
    if(result.status==='fulfilled'&&result.value.entry.id===missing[index].id&&!result.value.entry.deleted)details.push(result.value);
    else if(result.status==='rejected'&&result.reason instanceof ApiError&&(result.reason.status===401||result.reason.status===403||isAccountChanged(result.reason)))throw result.reason;
   }
   reviewDetails.value=details.slice();
  }
 }catch(reason){if(current()&&reason instanceof ApiError&&(reason.status===401||reason.status===403||isAccountChanged(reason)))failure(reason);}
 finally{if(current())reviewHydrating.value=false;}
}
function installHome(data:NonNullable<typeof state.home>){
 state.home=data;
 state.stages=data.stages;
 if(!privateViewLocked.value)directory.remember(data.stages);
}
async function loadMoreFragments(){
 const r=route.value;
 if(r.kind!=='fragments'||paging.value||!moreFragments.value||privacyLocked.value)return;
 const signal=fence.signal;if(!signal)return;
 paging.value=true;
 try{
  const data=await api.fragmentPage(r.trash,fragmentPage.value+1,signal);
  if(signal.aborted||r!==route.value)return;
  const seen=new Set(state.fragments.map(d=>d.fragment.id));
  state.fragments.push(...data.items.filter(d=>!seen.has(d.fragment.id)));
  fragmentPage.value=data.page;moreFragments.value=data.hasNext;
 }catch(reason){if(!signal.aborted)failure(reason);}
 finally{if(!signal.aborted)paging.value=false;}
}
async function loadRoute(){
 pendingPrimary.value=null;
 if(!state.username)return;
 if(['entryEditor','fragments','topics'].includes(route.value.kind))void recoveryManager.refresh();
 const stamp=fence.next(),r=route.value,owner=state.username;loading.value=true;resetFeedback();clearLoaded();
 try{
  if(r.kind==='home'){const data=await api.home(true,fence.signal);if(fence.current(stamp)){installHome(data);}}
  else if(r.kind==='chapter'){const data=await api.stage(r.id);if(fence.current(stamp))state.chapter=data;}
  else if(r.kind==='entry'){const data=await api.entry(r.id,r.trash,fence.signal);if(fence.current(stamp)){
    state.entry=data;
    if(!data.entry.deleted)lastRead.value={id:r.id,title:data.entry.title};
   }}
  else if(r.kind==='recall'){
   const today=new Date();
   recall.value??={owner,text:'',answer:'',question:Math.floor(Date.UTC(today.getFullYear(),today.getMonth(),today.getDate())/86400000),rows:[],hashes:new Set(),tab:0,page:0};
   void directory.load().then(stages=>{if(fence.current(stamp))state.stages=stages;})
    .catch(reason=>{if(fence.current(stamp))failure(reason);});
  }else if(r.kind==='fragments'){
   paging.value=false;moreFragments.value=false;
   const [data,stages]=await Promise.all([api.fragmentPage(r.trash,0,fence.signal),directory.load()]);
   if(fence.current(stamp)){
    state.fragments=data.items;state.stages=stages;fragmentPage.value=data.page;moreFragments.value=data.hasNext;
   }
  }else if(r.kind==='topics'){
   const [topics,detail,candidates]=await Promise.all([api.topics(),r.id?api.topic(r.id):Promise.resolve(null),api.entries({},true,fence.signal)]);
   if(fence.current(stamp)){state.topics=topics;state.topic=detail;state.candidates=candidates;}
  }else if(r.kind==='compare'){
   const [candidates,detail]=await Promise.all([api.entries({},true,fence.signal),r.entryId?api.entry(r.entryId):Promise.resolve(null)]);
   if(fence.current(stamp)){state.candidates=candidates;state.entry=detail;}
  }
  else if(r.kind==='entries'||r.kind==='timeline'||r.kind==='trash'){
   setFilters(r.filters);const [page,stages]=await Promise.all([api.entries(r.filters,true,fence.signal),directory.load()]);
   if(fence.current(stamp)){state.page=page;state.stages=stages;}
  }else if(r.kind==='review'){
   const data=await api.review(r.year,true,fence.signal),current=()=>fence.current(stamp)&&state.username===owner;
   if(current()){state.review=data;void hydrateReview(data,current);}
  }
  else if(r.kind==='entryEditor'){
   const existing=state.draft?.kind==='entry'&&state.draft.id===r.id?state.draft:null;
   const [stages,data]=await Promise.all([directory.load(),r.id&&!existing?api.entry(r.id):Promise.resolve(null)]);
   if(fence.current(stamp)){state.stages=stages;if(!existing)state.draft=createEntryDraft(data?.entry,r.stageId,undefined,data?.photos.length||0);}
  }else if(r.kind==='chapterEditor'){
   const existing=state.draft?.kind==='chapter'&&state.draft.id===r.id;
   const data=r.id&&!existing?await api.stage(r.id):null;
   if(fence.current(stamp)&&!existing)state.draft=createStageDraft(data?.stage);
  }
 }catch(reason){if(fence.current(stamp))failure(reason);}
 finally{if(fence.current(stamp))loading.value=false;}
 // Wait for v-if="!loading" to mount the current route before looking up its links.
 const point=readingPositions.get(historyIndex);
 if(!point||point.hash!==acceptedHash.value||point.pageTop===undefined||!fence.current(stamp))return;
 await nextTick();
 if(!fence.current(stamp)||privateViewLocked.value)return;
 if(r.kind==='timeline'){
  if(state.page?.items.some(i=>i.entry.id===point.leafId))window.scrollTo({top:point.pageTop,behavior:'instant'});
  return;
 }
 // Recheck the freshly loaded page. A removed entry or a changed shortcut
 // must never restore to another item occupying its old position.
 if(r.kind!=='home'&&!hasReadingEntry(r.kind,point.leafId))return;
 const links=main.value?.querySelectorAll<HTMLAnchorElement>(
  '.archive-route-body:not(.archive-route-leaving) :is([data-album-entry],[data-reading-source])'
 );
 const link=Array.from(links||[]).find(a=>a.dataset.readingSource===point.source&&(
  r.kind==='home'?a.getAttribute('href')===`#/entries/${point.leafId}`:a.dataset.albumEntry===point.leafId
 ));
 if(!link)return;
 window.scrollTo({top:point.pageTop,behavior:'instant'});
 link.focus({preventScroll:true});
 const rect=link.getBoundingClientRect();
 if(rect.bottom<0||rect.top>window.innerHeight)link.scrollIntoView({block:'center',behavior:'instant'});
}
async function focusPage(){await nextTick();document.title=`${pageTitle.value} · 简章`;if(route.value.kind==='review'&&reviewRestoreId.value)return;window.scrollTo({top:0,behavior:'instant'});main.value?.focus({preventScroll:true});}
function permitNavigation(signingOut=false){
 if(recallBusy.value){notice.value='正在整理拾忆，请暂停或完成后再离开。';return false;}
 const allowed=canLeave(dirty.value||(signingOut&&recallDirty.value),busy.value||recoveryBusy.value,()=>window.confirm(signingOut&&recallDirty.value?'退出后会清除未收录的拾忆文字、照片、重试信息和其他未保存内容，仍要退出吗？':recallDirty.value&&route.value.kind==='recall'?'还有未收录的内容。站内切换会保留拾忆预览，刷新或退出账号会清除。确定离开吗？':uncertainSubmission.value?'上次提交的结果尚未确认，它可能已经保存。离开会丢失本页的重试信息和草稿，请先确认保存结果。仍然离开吗？':'这一页还有未保存的内容。离开会丢失尚未暂存的文字与照片；成功暂存的文字草稿仍会保留 7 天。确定离开吗？'));
 if(!allowed&&busy.value)notice.value='正在保存，请等操作完成后再翻页。';return allowed;
}
const savedHistory=history.state?.journal;
const historyKey=typeof savedHistory?.key==='string'?savedHistory.key:crypto.randomUUID();
let historyIndex=Number.isInteger(savedHistory?.index)?savedHistory.index:0;
let restoringHistory=false;
function historyState(index:number){return {...history.state,journal:{key:historyKey,index}};}
function hasPrimaryContent(){
 const kind=route.value.kind;
 return kind==='home'?!!state.home:kind==='timeline'||kind==='entries'?!!state.page:kind==='review'?!!state.review:false;
}
async function switchPrimary(next:Route,hash:string){
 const owner=state.username,stamp=fence.next();pendingPrimary.value=next;resetFeedback();
 const current=()=>fence.current(stamp)&&state.username===owner&&acceptedHash.value===hash;
 try{
  let install:()=>void;
  if(next.kind==='home'){const data=await api.home(true,fence.signal);install=()=>{installHome(data);};}
  else if(next.kind==='timeline'||next.kind==='entries'){const [page,stages]=await Promise.all([api.entries(next.filters,true,fence.signal),directory.load()]);install=()=>{setFilters(next.filters);state.page=page;state.stages=stages;};}
  else if(next.kind==='review'){const data=await api.review(next.year,true,fence.signal);install=()=>{state.review=data;void hydrateReview(data,current);};}
  else return;
  if(!current())return;
  sectionMotion.value=privateViewLocked.value?'':route.value.kind==='review'&&next.kind==='review'?(Number(next.year||new Date().getFullYear())<(state.review?.year||0)?'backward':'forward'):primarySectionMotion(route.value.kind,next.kind);
  clearLoaded();route.value=next;install();pendingPrimary.value=null;void focusPage();
 }catch(reason){
  if(!current())return;
  sectionMotion.value='';pendingPrimary.value=null;clearLoaded();route.value=next;failure(reason);void focusPage();
 }
}
function applyRoute(hash:string,discardDraft=true){
 
 if(discardDraft){if(!recallDirty.value)recall.value=null;state.draft=null;state.reflection=null;state.memoryDraft=null;state.conversion=null;state.memoryConflict=null;}
 const next=parseRoute(hash);if(next.kind!=='recall')recallPeriod.value='';acceptedHash.value=hash;notice.value='';
 const reading=readingPositions.get(historyIndex),origin=readingOrigins.get(historyIndex);
 if(origin?.source!=='atlas'&&reading?.source!=='atlas')atlas.value=undefined;
 timelineInitialId.value=next.kind==='timeline'&&reading?.hash===hash&&!reading.reviewYear?reading.leafId:'';
 timelineScroll.value=timelineInitialId.value?reading?.scroll||0:0;
 if(next.kind==='entries'&&reading?.hash===hash&&reading.mode)collectionMode.value=reading.mode;
 reviewRestoreId.value=next.kind==='review'&&reading?.hash===hash&&reading.reviewYear===next.year?reading.leafId:'';
 entryOrigin.value=next.kind==='entry'&&origin?.leafId===next.id&&next.trash===(parseRoute(origin.hash).kind==='trash')?origin:null;
 if(pendingPrimary.value&&JSON.stringify(next)===JSON.stringify(route.value)){
  fence.invalidate();pendingPrimary.value=null;sectionMotion.value='';resetFeedback();
  if(next.kind==='review'&&state.review&&reviewHydrating.value){
   const stamp=fence.next(),owner=state.username;
   void hydrateReview(state.review,()=>fence.current(stamp)&&state.username===owner&&acceptedHash.value===hash);
  }
  return;
 }
 if(!timelineInitialId.value&&!reviewRestoreId.value&&state.username&&!privateViewLocked.value&&!loading.value&&hasPrimaryContent()&&primaryRouteTheme(next.kind)!=='none'&&(primaryRouteTheme(next.kind)!==routeTheme.value||(next.kind==='review'&&route.value.kind==='review'&&next.year!==state.review?.year))){
  void switchPrimary(next,hash);return;
 }
 sectionMotion.value='';pendingPrimary.value=null;route.value=next;void loadRoute();void focusPage();
}
function navigate(hash:string,confirmed=false,origin?:ReadingOrigin,returning?:ReadingOrigin){
 if(hash===acceptedHash.value)return;
 if(!confirmed&&!permitNavigation())return;
 if(origin)readingPositions.set(historyIndex,origin);
 historyIndex++;
 // A new navigation discards the browser's forward history and its bookmarks.
 for(const collection of [readingPositions,readingOrigins])for(const index of collection.keys())if(index>=historyIndex)collection.delete(index);
 if(origin)readingOrigins.set(historyIndex,origin);
 if(returning)readingPositions.set(historyIndex,returning);
 history.pushState(historyState(historyIndex),'',base+hash);applyRoute(hash);
}
function sameTabClick(event:MouseEvent){return event.button===0&&!event.metaKey&&!event.ctrlKey&&!event.shiftKey&&!event.altKey;}
const readTimelinePage=(id:string,signal:AbortSignal)=>api.entry(id,false,signal);
function timelineError(reason:unknown){
 if(reason instanceof ApiError&&(reason.status===401||reason.status===403))failure(reason);
}
function openTimelineEntry(id:string,event:MouseEvent){
 if(!sameTabClick(event))return;
 event.preventDefault();
 if(!state.username||privacyLocked.value||pendingPrimary.value||route.value.kind!=='timeline'||!state.page?.items.some(item=>item.entry.id===id&&!item.entry.deleted))return;
 const leaf=(event.target as Element|null)?.closest?.('.timeline-page-front');
 navigate(`#/entries/${id}`,false,{hash:acceptedHash.value,leafId:id,scroll:leaf?.scrollTop,pageTop:window.scrollY});
}
function openReviewEntry(id:string,event:MouseEvent){
 if(!sameTabClick(event))return;
 event.preventDefault();
 const year=route.value.kind==='review'?state.review?.year:undefined;
 if(!state.username||privacyLocked.value||pendingPrimary.value||!year||!reviewEntries.value.some(item=>item.entry.id===id&&!item.entry.deleted)||!permitNavigation())return;
 const hash=`#/review?year=${year}`;
 // The default review link resolves a year. Preserve that year in this history
 // entry before leaving so Back cannot reinterpret it as a different year.
 if(acceptedHash.value!==hash){
  history.replaceState(historyState(historyIndex),'',base+hash);acceptedHash.value=hash;route.value={kind:'review',year};
 }
 navigate(`#/entries/${id}`,true,{hash,leafId:id,reviewYear:year});
}
function finishReviewRestore(id:string){
 if(route.value.kind==='review'&&reviewRestoreId.value===id)reviewRestoreId.value='';
}
function returnToReadingOrigin(event:MouseEvent){
 if(event.defaultPrevented||!sameTabClick(event)||!entryOrigin.value)return;
 event.preventDefault();
 if(!state.username||privacyLocked.value)return;
 const origin=entryOrigin.value;
 // Reuse the adjacent history entry. The popstate guard handles unsaved
 // edits, including cancellation, just as it does for a browser back swipe.
 const mark=history.state?.journal;
 if(mark?.key===historyKey&&mark.index===historyIndex&&readingPositions.get(historyIndex-1)===readingOrigins.get(historyIndex)){
  history.back();
  return;
 }
 navigate(origin.hash,false,undefined,origin);
}
function historyNavigation(){
 const targetHash=location.hash||'#/';const mark=history.state?.journal;
 const targetIndex=mark?.key===historyKey&&Number.isInteger(mark.index)?mark.index:undefined;
 if(restoringHistory){if(targetHash===acceptedHash.value){restoringHistory=false;}return;}
 if(targetHash===acceptedHash.value&&(targetIndex===undefined||targetIndex===historyIndex))return;
 if(!permitNavigation()){
  if(targetIndex!==undefined&&targetIndex!==historyIndex){restoringHistory=true;history.go(historyIndex-targetIndex);}
  else history.replaceState(historyState(historyIndex),'',base+acceptedHash.value);
  return;
 }
 historyIndex=targetIndex??historyIndex+1;
 if(targetIndex===undefined)history.replaceState(historyState(historyIndex),'',base+targetHash);
 applyRoute(targetHash);
}
function hasReadingEntry(kind:Route['kind'],id:string){
 if(kind==='entries'&&atlas.value?.cards.some(card=>card.id===id))return true;
 if(kind==='chapter')return state.chapter?.entries.some(e=>e.id===id&&!e.deleted);
 return (kind==='entries'||kind==='trash')&&state.page?.items.some(i=>i.entry.id===id&&!!i.entry.deleted===(kind==='trash'));
}
function linkClick(event:MouseEvent){
 if(event.defaultPrevented||event.button!==0||event.metaKey||event.ctrlKey||event.shiftKey||event.altKey)return;
 const target=event.target instanceof Element?event.target.closest('a'):null;if(!target||target.target==='_blank'||target.hasAttribute('download'))return;
 const href=target.getAttribute('href')||'';
 // Capture runs before the leaf's click listener. Preserve its context here,
 // rather than allowing the generic hash handler to open a bare entry.
 const albumId=target.getAttribute('data-album-entry');
 const source=target.getAttribute('data-reading-source')||undefined;
 const kind=route.value.kind;
 if((albumId||source&&kind==='home')&&href.startsWith('#/entries/')){
  event.preventDefault();
  const dest=parseRoute(href);
  if(dest.kind!=='entry'||dest.trash!==(kind==='trash')||privacyLocked.value||pendingPrimary.value)return;
  if(kind!=='home'&&(dest.id!==albumId||!hasReadingEntry(kind,dest.id)))return;
  navigate(href,false,{hash:acceptedHash.value,leafId:dest.id,pageTop:window.scrollY,source,
   mode:kind==='entries'?collectionMode.value:undefined});
  return;
 }
 const readingLeaf=target.getAttribute('data-reading-leaf');
 if(readingLeaf!==null){
  if(!readingLeaf||target.getAttribute('aria-disabled')==='true'||href!==`#/entries/${readingLeaf}`){event.preventDefault();return;}
  openTimelineEntry(readingLeaf,event);return;
 }
 const readingCard=target.getAttribute('data-reading-card');
 if(readingCard!==null){
  if(!readingCard||href!==`#/entries/${readingCard}`){event.preventDefault();return;}
  openReviewEntry(readingCard,event);return;
 }
 if(target.hasAttribute('data-reading-return')){
  if(!entryOrigin.value||href!==entryOrigin.value.hash){event.preventDefault();return;}
  returnToReadingOrigin(event);return;
 }
 if(href.startsWith('#/')){event.preventDefault();navigate(href);}
 else if(href&&!href.startsWith('#')&&!permitNavigation())event.preventDefault();
}
function beforeUnload(event:BeforeUnloadEvent){if(dirty.value||recallDirty.value||busy.value||recallBusy.value){event.preventDefault();event.returnValue='';}}
async function checkSession(announce=true){
 if(document.visibilityState==='hidden'||!state.username||loginBusy.value||logoutPending.value)return;
 const owner=state.username,stamp=beginSessionCheck(privacy);
 try{
  const result=await api.session();if(privacy.generation!==stamp||state.username!==owner)return;
  if(result.username!==owner){recall.value=null;fence.invalidate();clearPrivateState(state,false);candidateQuery.value='';notice.value='';resetFeedback();authNote.value='登录账号已改变，原账号的私人内容与草稿已从本页清除。请重新登录后打开档案。';if(announce)announceAuthChange();}
  finishSessionCheck(privacy,stamp,true);
 }catch(reason){
  if(privacy.generation!==stamp||state.username!==owner)return;
  if(reason instanceof ApiError&&reason.status===401){failure(reason,false,'archive',announce);finishSessionCheck(privacy,stamp,true);}
  else finishSessionCheck(privacy,stamp,false);
 }
}
function hidden(){if(state.username)lockPrivateScreen(privacy);}
let resumeGeneration=-1;
function resumeVisible(){
 if(privacy.status==='checking'&&privacy.generation===resumeGeneration)return;
 hidden();
 void checkSession();
 resumeGeneration=privacy.generation;
}
function leavingPage(){
 if(!privacyLocked.value&&!busy.value&&!recoveryBusy.value)void recoveryManager.background();
}
function pageHidden(){leavingPage();hidden();}
function reconnected(){
 if(!privacyLocked.value&&!busy.value&&!recoveryBusy.value)void recoveryManager.reconnect();
}
function blurred(){leavingPage();resumeGeneration=-1;windowFocused.value=false;if(document.visibilityState==='hidden')hidden();}
function focused(){windowFocused.value=true;resumeVisible();}
function visible(){if(document.visibilityState==='hidden')pageHidden();else resumeVisible();}
function pageShown(event:PageTransitionEvent){if(event.persisted)resumeVisible();}

async function signIn(){
 if(loginBusy.value||busy.value||logoutPending.value||privacyLocked.value)return;
 loginBusy.value=true;resetFeedback();
 try{
  const previousOwner=state.draftOwner;const result=await api.login(username.value.trim(),password.value);password.value='';
  openingBook.value=!state.username;
  const motion=openingBook.value?waitForBookOpening():Promise.resolve();
  const changed=previousOwner&&previousOwner!==result.username;
  resumeForUser(state,result.username);announceAuthChange();privacy.status='verified';if(document.visibilityState==='hidden')hidden();authNote.value='';
  if(changed){acceptedHash.value='#/';route.value={kind:'home'};history.replaceState(historyState(historyIndex),'',base+'#/');notice.value='已切换账号，上一账号的未保存内容已从本页清除。';}
  else if(state.draft||state.reflection||state.memoryDraft||state.conversion)notice.value='已重新登录，未保存内容仍在。请检查后再保存。';
  await Promise.all([loadRoute(),motion]);
  // A cross-window change or blur during this interval locks the private region.
  // Revalidate it before the opening screen is dismissed, rather than leaving
  // a skipped loginBusy check unresolved.
  loginBusy.value=false;
  if(state.username&&privacy.status!=='verified'&&document.visibilityState!=='hidden')await checkSession(false);
  openingBook.value=false;await focusPage();
 }catch(reason){failure(reason,false,'login');}
 finally{openingBook.value=false;password.value='';loginBusy.value=false;}
}
async function signOut(retry=false){
 if(busy.value||loginBusy.value||privacyLocked.value||(!retry&&!permitNavigation(true))||privacyLocked.value)return;
 busy.value=true;resetFeedback();
 let confirmed=false,changed=false;
 try{await api.logout();confirmed=true;}catch(reason){if(isAccountChanged(reason))changed=true;else if(reason instanceof ApiError&&reason.status===401)confirmed=true;else failure(reason);}
 finally{
  recall.value=null;fence.invalidate();clearPrivateState(state,false);loading.value=false;busy.value=false;username.value='';password.value='';
  filter.q='';filter.year='';filter.category='';filter.stageId='';filter.highlight=false;candidateQuery.value='';
  acceptedHash.value='#/';route.value={kind:'home'};history.replaceState(historyState(historyIndex),'',base+'#/');
  notice.value='';privacy.status='verified';logoutPending.value=!confirmed&&!changed;announceAuthChange();
  authNote.value=changed?'登录账号已改变，本页内容与草稿已清除，当前会话未退出。请确认账号后重新登录。':confirmed?'已退出登录，本页的私人内容与草稿已清除。':'本页内容已清除，但无法确认服务器已退出。请重试退出后再离开。';
 }
}
async function saveDraft(){
 if(busy.value||recoveryBusy.value||privacyLocked.value||!state.draft||!state.username)return;
 // Existing chapter edits use optimistic versions, not create idempotency.
 // After an uncertain response or conflict, another click must only read.
 if(state.draft.kind==='chapter'&&state.draft.id&&state.draft.attempt){await readChapterVersion();return;}
 if(state.draft.kind==='entry'&&!recoveryManager.canSubmit(state.draft)){error.value='原提交包含照片，恢复的文字草稿不能作为无照片重试。请先核对原提交结果。';return;}
 busy.value=true;resetFeedback();const draft=state.draft,owner=state.username,generation=privateGeneration;
 let attempt:DraftAttempt|undefined;
 try{
  attempt=captureDraftAttempt(draft);
  if(draft.kind==='entry'&&attempt.kind==='entry')await recoveryManager.checkpoint(draft,attempt);
  if(state.username!==owner||generation!==privateGeneration||privacyLocked.value)return;
  const result=attempt.kind==='entry'?await api.saveEntry(attempt.form,attempt.id,attempt.files):await api.saveStage(attempt.form,attempt.id);
  const saved='entry' in result?result.entry:result.stage;
  if(!saved||typeof saved.id!=='string'||!Number.isSafeInteger(saved.version))throw new ApiError(502,'服务器响应无法确认保存结果，请按原内容重试。');
  if(draft.kind==='entry'&&state.username===owner)await recoveryManager.complete(draft);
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
  busy.value=false;navigate(`#/${attempt.kind==='entry'?'entries':'chapters'}/${saved.id}`,true);notice.value='已保存到私人档案。';
 }catch(reason){if(state.username!==owner||generation!==privateGeneration)return;failDraftAttempt(draft,reason instanceof ApiError?reason.status:undefined);failure(reason,true);await nextTick();main.value?.focus({preventScroll:true});}
 finally{busy.value=false;}
}

function openReflection(kind:'entry'|'chapter',id:string,title:string){
 if(busy.value||recoveryBusy.value)return;
 if(state.reflection?.id===id&&state.reflection.kind===kind)return;
 if(hasReflectionDraft(state.reflection)&&!window.confirm(state.reflection?.attempt?.uncertain?'上次感悟提交可能已经保存，结果尚未确认。放弃重试信息，改写另一则吗？':'还有一则未保存的感悟。丢弃它，改写这一则吗？'))return;
 state.reflection={kind,id,title,body:'',submissionKey:crypto.randomUUID()};resetFeedback();
 void nextTick(()=>document.getElementById(`reflection-${id}`)?.focus());
}
function cancelReflection(){if(busy.value||recoveryBusy.value)return;if(hasReflectionDraft(state.reflection)&&!window.confirm(state.reflection?.attempt?.uncertain?'上次感悟提交可能已经保存，结果尚未确认。确定放弃本页重试信息吗？':'丢弃这则未保存的感悟吗？'))return;state.reflection=null;resetFeedback();}
async function saveReflection(){
 const draft=state.reflection;if(busy.value||recoveryBusy.value||privacyLocked.value||!draft||(!draft.attempt&&!draft.body.trim())||!state.username)return;
 busy.value=true;resetFeedback();const owner=state.username;
 try{
  const attempt=captureReflectionAttempt(draft),sent=attempt.payload;
  const data=sent.kind==='entry'?await api.reflectEntry(sent.id,sent.body,sent.submissionKey):await api.reflectStage(sent.id,sent.body,sent.submissionKey);
  if(!data||!Array.isArray(data.reflections))throw new ApiError(502,'服务器响应无法确认感悟是否保存，请按原内容重试。');
  const changed=state.reflection!==draft||reflectionChangedSinceAttempt(draft,attempt);
  if(changed){if(state.reflection===draft)confirmReflectionChanges(draft);}else state.reflection=null;
  if(state.username!==owner)return;applyArchiveDetail(state,data);
  notice.value=changed?'原来的感悟已确认追加。后来输入的文字仍保留，尚未保存。':'这则感悟已追加，原来的记录保持不变。';
 }catch(reason){failReflectionAttempt(draft,reason instanceof ApiError?reason.status:undefined);failure(reason,true);}
 finally{busy.value=false;}
}

async function favorite(item:EntryDetail){
 if(busy.value||recoveryBusy.value||privacyLocked.value||!state.username)return;busy.value=true;resetFeedback();const owner=state.username;
 try{
  const {id,version,highlight}=item.entry;
  const result=await api.setHighlight(id,version,!highlight);
  if(state.username!==owner)return;
  const row=state.page?.items.find(card=>card.entry.id===id)??item;
  applyArchiveDetail(state,{...row,entry:{...row.entry,highlight:result.highlight,version:result.version}});
  notice.value=result.highlight?'已珍藏这个时刻。':'已取消珍藏。';
  if(favoriteNeedsRefresh(route.value,result.highlight)&&!dirty.value)await loadRoute();
 }
 catch(reason){failure(reason,true);}finally{busy.value=false;}
}
async function moveToTrash(){
 const item=state.entry;if(!item||busy.value||recoveryBusy.value||privacyLocked.value||!state.username||!window.confirm('将这段经历移入回收站？文字、照片与感悟都会保留，可以恢复。'))return;
 if(hasReflectionDraft(state.reflection)&&!window.confirm(state.reflection?.attempt?.uncertain?'上次感悟提交可能已经保存，结果尚未确认。放弃本页重试信息并移入回收站吗？':'这则感悟尚未保存。丢弃草稿并移入回收站吗？'))return;
 if(privacyLocked.value)return;
 busy.value=true;resetFeedback();const owner=state.username;
 try{await api.trash(item.entry.id,item.entry.version);if(state.username!==owner)return;lastRead.value=null;state.reflection=null;busy.value=false;navigate('#/trash',true);notice.value='这段经历已移入回收站，可随时恢复。';}
 catch(reason){failure(reason,true);}finally{busy.value=false;}
}
async function restore(item:EntryDetail){
 if(busy.value||recoveryBusy.value||privacyLocked.value||!state.username)return;busy.value=true;resetFeedback();const owner=state.username;
 try{await api.restore(item.entry.id,item.entry.version);if(state.username!==owner)return;if(route.value.kind==='entry'){busy.value=false;navigate(`#/entries/${item.entry.id}`,true);}else await loadRoute();notice.value='经历已恢复，照片与感悟也回到原处。';}
 catch(reason){failure(reason,true);}finally{busy.value=false;}
}
async function readPhotoChange(pending:PhotoChange){
 try{
  const data=pending.kind==='entry'?await api.entry(pending.recordId):await api.fragment(pending.recordId);
  if(state.username!==pending.owner||privateGeneration!==pending.generation)return;
  const record='entry' in data?data.entry:data.fragment;
  if(record.id!==pending.recordId||!Array.isArray(data.photos)||!Array.isArray(data.removedPhotos))throw new ApiError(502,'照片状态响应无法读取。');
  if('entry' in data)applyArchiveDetail(state,data);else state.fragments=state.fragments.map(item=>item.fragment.id===data.fragment.id?data:item);
  const confirmed=(pending.restoring?data.photos:data.removedPhotos).some(photo=>photo.id===pending.photoId);
  photoChangePending.value=null;resetFeedback();
  notice.value=confirmed?(pending.restoring?'已确认照片恢复。':'已确认照片移除，原照片仍私密保留，可在下方恢复。'):'服务器当前照片状态与这次操作不一致，操作结果未确认。请核对当前列表，如仍需修改，请再次明确操作。';
 }catch(reason){
  if(state.username!==pending.owner||privateGeneration!==pending.generation)return;
  failure(reason);
  if(state.username===pending.owner)error.value='照片操作结果尚未确认。请核对服务器照片状态后再继续；不会自动重试修改。 '+error.value;
 }
}
async function reconcilePhotoChange(){
 const pending=photoChangePending.value;if(!pending||busy.value||recoveryBusy.value||privacyLocked.value||state.username!==pending.owner)return;
 busy.value=true;resetFeedback();try{await readPhotoChange(pending);}finally{busy.value=false;}
}
async function changePhoto(kind:'entry'|'fragment',recordId:string,photoId:string,restoring:boolean){
 if(busy.value||recoveryBusy.value||privacyLocked.value||!state.username)return;
 if(photoChangePending.value){await reconcilePhotoChange();return;}
 const item=kind==='entry'?state.entry:state.fragments.find(item=>item.fragment.id===recordId);
 if(!item)return;const record='entry' in item?item.entry:item.fragment;
 if(record.id!==recordId||record.deleted||('convertedEntryId' in record&&record.convertedEntryId))return;
 if(!(restoring?item.removedPhotos:item.photos).some(photo=>photo.id===photoId))return;
 if(restoring&&item.photos.length>=6){error.value='目前已有 6 张照片，请先移除一张再恢复。';return;}
 if(!restoring&&!window.confirm('移除这张照片？原照片仍会私密保留，可在「已移除的照片」中恢复。文字与感悟保持不变。'))return;
 if(privacyLocked.value)return;
 const pending:PhotoChange={kind,recordId,photoId,version:record.version,restoring,owner:state.username,generation:privateGeneration};
 busy.value=true;resetFeedback();notice.value='';
 try{
  if(kind==='entry'){if(restoring)await api.restorePhoto(recordId,photoId,pending.version);else await api.removePhoto(recordId,photoId,pending.version);}
  else{if(restoring)await api.restoreFragmentPhoto(recordId,photoId,pending.version);else await api.removeFragmentPhoto(recordId,photoId,pending.version);}
  if(state.username!==pending.owner||privateGeneration!==pending.generation)return;
  photoChangePending.value=pending;await readPhotoChange(pending);
 }catch(reason){
  if(state.username!==pending.owner||privateGeneration!==pending.generation)return;
  if(ambiguousOutcome(reason instanceof ApiError?reason.status:undefined)||(reason instanceof ApiError&&reason.status===409)){
   photoChangePending.value=pending;await readPhotoChange(pending);
  }else failure(reason,true);
 }finally{busy.value=false;}
}
async function removePhoto(photoId:string){if(state.entry)await changePhoto('entry',state.entry.entry.id,photoId,false);}
async function restorePhoto(photoId:string){if(state.entry)await changePhoto('entry',state.entry.entry.id,photoId,true);}
async function changeFragmentPhoto(id:string,photoId:string,restoring:boolean){await changePhoto('fragment',id,photoId,restoring);}

function applyFilters(){
 if(!listRoute.value)return;
 navigate(routeHash(listRoute.value.kind,{q:filter.q.trim(),year:filter.year?Number(filter.year):undefined,category:filter.category as Filters['category']||undefined,stageId:timelineChapter.value?.id||filter.stageId,highlight:filter.highlight}));
}
function pageLink(page:number){return listRoute.value?routeHash(listRoute.value.kind,{...listRoute.value.filters,page}):'#/entries';}
function selectReviewYear(year:number){if(!Number.isInteger(year)||year<1||year>9999||year===state.review?.year)return;navigate(`#/review?year=${year}`);}
const resolvedConversion=computed(()=>state.conversion?state.fragments.find(item=>item.fragment.id===state.conversion?.id&&item.fragment.convertedEntryId):undefined);
const candidateEntries=computed(()=>state.candidates?.items.map(item=>item.entry)||[]);
const comparisonReflectionId=computed(()=>route.value.kind==='compare'?(route.value.reflectionId||selectComparisonReflection(state.entry?.reflections||[])?.id||''):'');
const fragmentPhotoUrl=(id:string,thumbnail=false)=>`/api/fragments/photos/${encodeURIComponent(id)}${thumbnail?'?thumbnail=true':''}`;
function editFragmentById(id:string){const item=state.fragments.find(f=>f.fragment.id===id);if(item)startFragment(item);}
function convertFragmentById(id:string){const item=state.fragments.find(f=>f.fragment.id===id);if(item)openConversion(item);}
function trashFragmentById(id:string){const item=state.fragments.find(f=>f.fragment.id===id);if(item)void changeFragmentTrash(item,true);}
function restoreFragmentById(id:string){const item=state.fragments.find(f=>f.fragment.id===id);if(item)void changeFragmentTrash(item,false);}
function openTopic(id:string){navigate(`#/topics/${encodeURIComponent(id)}`);}
function toggleTopicEntry(id:string){
 const draft=state.memoryDraft;if(draft?.kind!=='topic'||busy.value||recoveryBusy.value||privacyLocked.value||draft.attempt?.uncertain)return;
 const index=draft.form.entryIds.indexOf(id);
 if(index>=0)draft.form.entryIds.splice(index,1);
 else if(draft.form.entryIds.length>=200)error.value='每个专题最多收录 200 段经历。';
 else if(candidateEntries.value.some(e=>e.id===id&&!e.deleted))draft.form.entryIds.push(id);
}
function moveTopicEntry(index:number,direction:number){
 const draft=state.memoryDraft;if(draft?.kind!=='topic'||busy.value||recoveryBusy.value||privacyLocked.value||draft.attempt?.uncertain)return;
 const target=index+direction;if(!Number.isInteger(index)||![-1,1].includes(direction)||index<0||index>=draft.form.entryIds.length||target<0||target>=draft.form.entryIds.length)return;
 const [id]=draft.form.entryIds.splice(index,1);draft.form.entryIds.splice(target,0,id);
}
async function loadCandidates(page=0){
 if(!state.username||privacyLocked.value||busy.value)return;
 const owner=state.username,stamp=fence.next();
 try{const rows=await api.entries({q:candidateQuery.value,page},true,fence.signal);if(state.username===owner&&fence.current(stamp))state.candidates=rows;}
 catch(reason){if(state.username===owner&&fence.current(stamp))failure(reason);}
}
function startFragment(item?:FragmentDetail){
 if(busy.value||recoveryBusy.value||privacyLocked.value||!state.username||!permitNavigation())return;
 if(item&&(item.fragment.deleted||item.fragment.convertedEntryId))return;
 state.memoryDraft=createFragmentDraft(item);state.conversion=null;state.memoryConflict=null;resetFeedback();
}
function startTopic(detail?:TopicDetail){
 if(busy.value||recoveryBusy.value||privacyLocked.value||!state.username||!permitNavigation())return;
 state.memoryDraft=createTopicDraft(detail);state.conversion=null;state.memoryConflict=null;resetFeedback();
}
function openConversion(item:FragmentDetail){
 if(busy.value||recoveryBusy.value||privacyLocked.value||!state.username||!permitNavigation()||item.fragment.deleted||item.fragment.convertedEntryId)return;
 state.memoryDraft=null;state.conversion=createConversionDraft(item);resetFeedback();
}
function cancelMemoryDraft(){
 if(busy.value||!permitNavigation())return;
 state.memoryDraft=null;state.conversion=null;state.memoryConflict=null;resetFeedback();
}
function selectFragmentFiles(files:File[]){
 const draft=state.memoryDraft;if(draft?.kind!=='fragment'||busy.value||recoveryBusy.value||draft.attempt?.uncertain)return;
 const selected=choosePhotoFiles(draft.files,files,draft.existingPhotos);draft.files=selected.files;error.value=selected.error;
}
async function readMemoryVersion(){
 const draft=state.memoryDraft;if(!draft?.id||busy.value||recoveryBusy.value||privacyLocked.value||!state.username)return;
 busy.value=true;resetFeedback();const owner=state.username;
 try{const latest=draft.kind==='fragment'?await api.fragment(draft.id,true):await api.topic(draft.id);
  if(state.username===owner&&state.memoryDraft===draft)state.memoryConflict=latest;}
 catch(reason){failure(reason);}finally{busy.value=false;}
}
function rebaseMemoryDraft(){
 const draft=state.memoryDraft,latest=state.memoryConflict;if(!draft||!latest||busy.value||recoveryBusy.value||privacyLocked.value)return;
 if(draft.kind==='fragment'&&'fragment' in latest){
  if(draft.attempt?.filesUnavailable){error.value='恢复的草稿缺少原提交照片，不能按纯文字继续重试。请核对服务器后选择采用服务器版本，或回到保留照片的原页面。';return;}
  if(latest.fragment.deleted||latest.fragment.convertedEntryId){error.value='服务器上的片段已移入回收站或已整理。原草稿仍保留，请先查看原记录。';return;}
  // If the old write may have committed, hold its files visibly outside the next
  // payload. Only an explicit per-file choice can include them again.
  if(draft.attempt&&latest.fragment.version!==draft.attempt.form.version){
   draft.heldFiles.push(...draft.attempt.files.filter(file=>!draft.heldFiles.includes(file)));
   draft.files=draft.files.filter(file=>!draft.attempt?.files.includes(file));
  }
  draft.form.version=latest.fragment.version;draft.existingPhotos=latest.photos.length;
  draft.initial=createFragmentDraft(latest).initial;delete draft.attempt;
 }else if(draft.kind==='topic'&&'topic' in latest){
  draft.form.version=latest.topic.version;draft.initial=createTopicDraft(latest).initial;delete draft.attempt;
 }else return;
 state.memoryConflict=null;conflict.value=false;
 notice.value='已保留你的文字与排序，并采用刚查看的服务器版本。尚未保存；请检查后再提交。';
}
function useServerMemoryVersion(){
 const draft=state.memoryDraft,latest=state.memoryConflict;if(!draft||!latest||busy.value||recoveryBusy.value||privacyLocked.value||!window.confirm('使用服务器版本，并放弃本页这份草稿和未上传照片吗？'))return;
 state.memoryDraft=null;state.memoryConflict=null;resetFeedback();void loadRoute();
}
function chooseHeldFragmentPhoto(index:number,include:boolean){
 const draft=state.memoryDraft;if(draft?.kind!=='fragment'||busy.value||recoveryBusy.value||privacyLocked.value||draft.attempt?.uncertain)return;
 const file=draft.heldFiles[index];if(!file)return;
 if(include){const selected=choosePhotoFiles(draft.files,[...draft.files,file],draft.existingPhotos);if(selected.error){error.value=selected.error;return;}draft.files=selected.files;}
 draft.heldFiles.splice(index,1);
}
function acknowledgeConversion(){
 if(busy.value||recoveryBusy.value||privacyLocked.value||!resolvedConversion.value||!window.confirm('已生成的经历和原片段都会保留。结束本次整理，并放弃表单里未保存的改动吗？'))return;
 state.conversion=null;resetFeedback();notice.value='已确认关联到现有经历，原片段继续保留。';
}
async function saveMemoryDraft(){
 const draft=state.memoryDraft;if(!draft||busy.value||recoveryBusy.value||privacyLocked.value||!state.username)return;
 if(!recoveryManager.canSubmit(draft)){error.value='原提交包含照片，恢复的文字草稿不能作为无照片重试。请先核对原提交结果。';return;}
 if(draft.kind==='fragment'&&draft.heldFiles.length){error.value='请先逐张核对暂存照片，决定是否加入下次上传。文字草稿仍保留。';return;}
 busy.value=true;resetFeedback();const owner=state.username,generation=privateGeneration;let attempt:MemoryAttempt|undefined;
 try{
  attempt=captureMemoryAttempt(draft);
  await recoveryManager.checkpoint(draft,attempt);
  if(state.username!==owner||generation!==privateGeneration||privacyLocked.value)return;
  const result=attempt.kind==='fragment'?await api.saveFragment(attempt.form,attempt.id,attempt.files):await api.saveTopic(attempt.form,attempt.id);
  const record='fragment' in result?result.fragment:result.topic;
  if(!record||typeof record.id!=='string'||!Number.isSafeInteger(record.version))throw new ApiError(502,'服务器响应无法确认保存结果，请按原内容重试。');
  if(state.username!==owner||state.memoryDraft!==draft)return;
  await recoveryManager.complete(draft);
  if(memoryChangedSinceAttempt(draft,attempt)){retainMemoryChanges(draft,attempt,result);notice.value='原提交已保存，后来改动的草稿仍在。请检查后再保存。';return;}
  state.memoryDraft=null;
  await loadRoute();notice.value=attempt.kind==='fragment'?'片段已保存，想好时再整理进人生章节。':'专题已保存，引用的原经历保持完整。';
 }catch(reason){if(state.username!==owner)return;failMemoryAttempt(draft,reason instanceof ApiError?reason.status:undefined);failure(reason,true);}
 finally{busy.value=false;}
}
async function saveConversion(){
 const draft=state.conversion;if(!draft||busy.value||recoveryBusy.value||privacyLocked.value||!state.username)return;
 busy.value=true;resetFeedback();const owner=state.username;
 try{
  const attempt=captureConversionAttempt(draft),result=await api.convertFragment(attempt.id,attempt.form);
  if(!result?.fragment?.convertedEntryId)throw new ApiError(502,'无法确认整理结果，请按原内容重试。');
  if(state.username!==owner||state.conversion!==draft)return;
  if(memoryChangedSinceAttempt(draft,attempt)){
   state.fragments=state.fragments.map(item=>item.fragment.id===result.fragment.id?result:item);
   notice.value='原片段已整理成经历，原始内容已保留。后来改动仍留在表单中，请先复制，再打开已生成的经历继续编辑。';return;
  }
  state.conversion=null;await loadRoute();notice.value='已整理成经历，原片段与原始照片仍保留在片段箱中。';
 }catch(reason){if(state.username!==owner)return;failMemoryAttempt(draft,reason instanceof ApiError?reason.status:undefined);failure(reason,true);}
 finally{busy.value=false;}
}
async function changeFragmentTrash(item:FragmentDetail,trash:boolean){
 if(busy.value||recoveryBusy.value||privacyLocked.value||!state.username)return;
 if(trash&&!window.confirm('把这段片段移入回收站？以后可以恢复，已经整理出的经历会保留。'))return;
 if(privacyLocked.value)return;
 busy.value=true;resetFeedback();const owner=state.username;
 try{if(trash)await api.trashFragment(item.fragment.id,item.fragment.version);else await api.restoreFragment(item.fragment.id,item.fragment.version);
  if(state.username===owner){await loadRoute();notice.value=trash?'片段已移入回收站，可以恢复。':'片段已恢复。';}}
 catch(reason){failure(reason,true);}finally{busy.value=false;}
}
function chooseComparisonEntry(id:string){navigate(`#/compare?entry=${encodeURIComponent(id)}`);}
function chooseComparisonReflection(id:string){if(state.entry)navigate(`#/compare?entry=${encodeURIComponent(state.entry.entry.id)}&reflection=${encodeURIComponent(id)}`);}
async function downloadArchive(){
 if(busy.value||recoveryBusy.value||privacyLocked.value||!state.username)return;busy.value=true;resetFeedback();const owner=state.username;
 try{const blob=await api.export();if(state.username!==owner)return;const url=URL.createObjectURL(blob),link=document.createElement('a');link.href=url;link.download=`简章档案-${new Date().toISOString().slice(0,10)}.zip`;document.body.append(link);link.click();link.remove();setTimeout(()=>URL.revokeObjectURL(url),1000);notice.value='ZIP 已交给浏览器下载。请妥善保管，其中包含你的私人记录与照片。';}
 catch(reason){failure(reason);}finally{busy.value=false;if(state.username===owner&&route.value.kind==='settings')void safetyCenter.load(0,0);}
}
onMounted(async()=>{
 history.replaceState(historyState(historyIndex),'',base+acceptedHash.value);
 try{if(typeof window.BroadcastChannel==='function'){authChannel=new window.BroadcastChannel('jianzhang-auth');authChannel.addEventListener('message',receiveAuthChange);}}catch{/* Focus/blur is the fallback in restricted browsers. */}
 window.addEventListener('focus',focused);window.addEventListener('blur',blurred);window.addEventListener('popstate',historyNavigation);window.addEventListener('hashchange',historyNavigation);window.addEventListener('beforeunload',beforeUnload);window.addEventListener('pageshow',pageShown);window.addEventListener('pagehide',pageHidden);window.addEventListener('online',reconnected);document.addEventListener('visibilitychange',visible);
 try{const session=await api.session();resumeForUser(state,session.username);if(document.visibilityState==='hidden')hidden();await loadRoute();}
 catch(reason){if(!(reason instanceof ApiError&&reason.status===401))failure(reason);}
 finally{checking.value=false;}
});
onUnmounted(()=>{clearCoverMotion();stopAccountWatch();stopDirectoryWatch();directory.clear();stopDraftWatch();stopSafetyWatch();recoveryManager.dispose();safetyCenter.dispose();authChannel?.removeEventListener('message',receiveAuthChange);authChannel?.close();authChannel=undefined;window.removeEventListener('focus',focused);window.removeEventListener('blur',blurred);fence.invalidate();window.removeEventListener('popstate',historyNavigation);window.removeEventListener('hashchange',historyNavigation);window.removeEventListener('beforeunload',beforeUnload);window.removeEventListener('pageshow',pageShown);window.removeEventListener('pagehide',pageHidden);window.removeEventListener('online',reconnected);document.removeEventListener('visibilitychange',visible);clearPrivateState(state,false);});
</script>

<template>
 <div class="j-app album-app editorial-app archive-edition" :class="{'album-focused':focusedReading&&route.kind==='entry','archive-public':checking||!state.username||openingBook}" @click.capture="linkClick">
  <a href="#main" class="j-skip" @click.prevent="main?.focus()">跳到主要内容</a>
  <main id="main" ref="main" tabindex="-1" class="j-main">
   <div v-if="notice&&!privacyLocked&&!openingBook" class="j-notice book-notice" role="status">
    <span>{{notice}}</span><button type="button" aria-label="关闭提示" @click="notice=''"><AlbumIcon name="close"/></button>
   </div>
   <div v-if="error&&!privacyLocked&&state.username&&!openingBook" class="j-error" role="alert"><p>{{error}}</p><ul v-if="Object.keys(fields).length"><li v-for="(message,name) in fields" :key="name">{{message}}</li></ul><a v-if="conflict&&serverVersionLink" :href="serverVersionLink" target="_blank" rel="noopener" class="j-text-link">在新标签页查看服务器版本</a><button v-if="!state.draft&&!state.reflection&&!state.memoryDraft&&!state.conversion&&state.username" type="button" class="j-text-button" :disabled="loading||busy" @click="loadRoute">重新读取这一页</button></div>
   <div v-if="!checking&&privateViewLocked&&!openingBook" class="archive-session-reconnect" :class="{'is-blocked':privacy.status==='blocked'}" role="status" aria-live="polite"><span v-if="privacy.status==='blocked'">连接暂时中断，记录仍保留。</span><span v-else class="archive-session-spinner" aria-label="正在同步档案"></span><button v-if="privacy.status==='blocked'" type="button" class="j-text-button" @click="checkSession()">重新连接</button></div>
   <Transition name="archive-opening">
    <section v-if="openingBook" class="archive-opening-screen" role="status" aria-live="polite" aria-label="正在翻开书册">
     <div class="archive-opening-backdrop" aria-hidden="true"></div>
     <div class="archive-opening-center">
      <div class="archive-opening-book" aria-hidden="true">
       <div class="archive-opening-papers"><span></span><span></span></div>
       <div class="archive-opening-spine"></div>
       <div class="archive-opening-leaves"><i></i><i></i><i></i></div>
       <div class="archive-opening-cover"><img :src="coverUrl" alt=""><span>简章</span></div>
      </div>
      <h1>翻开你的书册</h1>
      <p>{{loading?'正在读取你的档案':'书页正在展开'}}<span class="archive-opening-dots" aria-hidden="true"><i></i><i></i><i></i></span></p>
     </div>
    </section>
   </Transition>
   <section v-if="checking||!state.username" class="archive-entrance" :class="{'is-open':loginPanelVisible&&!checking,'is-checking':checking}" :aria-labelledby="loginPanelVisible&&!checking?'archive-login-heading':'login-heading'" @pointermove.passive="trackCoverPointer" @pointerleave="releaseCoverPointer">
     <div class="archive-camera-layer" aria-hidden="true"><img class="archive-horizon" :src="coverUrl" alt="" fetchpriority="high" width="1672" height="941"></div>
     <div class="archive-sky-shade" aria-hidden="true"></div>
     <div class="archive-living-light" aria-hidden="true"></div>
     <header class="archive-entrance-bar"><a href="#/" class="archive-entrance-brand" @click.prevent="closeLogin"><AlbumIcon name="book"/><span>简章</span></a><button v-if="loginPanelVisible&&!checking" type="button" class="archive-login-back" :disabled="checking||loginBusy||busy||logoutPending" @click="closeLogin">‹ 返回封面</button></header>
     <div class="archive-cinema-sweep" aria-hidden="true"></div>
     <div class="archive-ocean-glow" aria-hidden="true"></div>
     <div class="archive-cover-scene archive-cinematic-scene">
       <div class="archive-memory-montage" aria-hidden="true">
        <figure v-if="!checking&&routeMotionEnabled()" class="archive-memory-frame archive-memory-train"><img :src="art('train',true)" alt="" width="1672" height="941"></figure>
        <figure v-if="!checking&&routeMotionEnabled()" class="archive-memory-frame archive-memory-desk"><img :src="art('desk',true)" alt="" width="1672" height="941"></figure>
        <figure class="archive-memory-frame archive-memory-sea"><img :src="coverUrl" alt="" width="1672" height="941"></figure>
       </div>
       <div class="archive-cover-copy" :aria-hidden="loginPanelVisible&&!checking" :inert="loginPanelVisible&&!checking">
        <span class="archive-cover-kicker">一本只属于自己的书</span>
        <h1 id="login-heading"><span class="archive-title-line">把时间，</span><span class="archive-title-line">写成一本书。</span></h1>
        <p class="archive-cover-subtitle">那些平凡的、闪光的日子，<br>慢慢写下，好好记得。</p>
        <p v-if="authNote" class="archive-cover-notice" role="status">{{authNote}}</p><p v-if="error" class="archive-cover-notice" role="alert">{{error}}</p>
       </div>
       <div class="archive-book-stage" @click="openBookFromStage">
        <div class="archive-live-depth">
        <div class="archive-physical-book" data-book-identity="continuous">
          <div class="archive-book-paper" id="archive-login-panel">
            <div class="archive-paper-rule" aria-hidden="true"></div>
      <form v-if="loginPanelVisible&&!checking" class="j-login-form archive-login-form" @submit.prevent="signIn"><h2 id="archive-login-heading">翻开你的书册</h2><p v-if="authNote" class="j-auth-note" role="status">{{authNote}}</p><p v-else class="j-muted">使用已有账号登录你的私人档案。</p><p v-if="error" class="j-error" role="alert">{{error}}</p><template v-if="!logoutPending"><div class="j-field"><label for="username">账号</label><input id="username" v-model="username" name="username" autocomplete="username" required :disabled="loginBusy||busy" autocapitalize="none" spellcheck="false"></div><div class="j-field"><label for="password">密码</label><input id="password" v-model="password" name="password" type="password" autocomplete="current-password" required :disabled="loginBusy||busy"></div><button class="j-button j-button-ink" type="submit" :disabled="loginBusy||busy"><span v-if="loginBusy" class="archive-button-spinner" aria-hidden="true"></span>{{loginBusy?'正在翻开…':'翻开档案'}}</button></template><button v-else type="button" class="j-button j-button-ink" :disabled="busy||recoveryBusy" @click="signOut(true)">{{busy?'退出中…':'重试退出登录'}}</button></form>
          </div>
          <div class="archive-cover-hinge" aria-hidden="true">
           <div class="archive-cover-cloth archive-cover-front"><img :src="coverUrl" alt=""><div><span>我的人生书册</span><strong>简<br>章</strong><span>未完待续</span></div><span class="archive-cover-shine"></span><span class="archive-cover-responsive-glare"></span></div>
           <div class="archive-cover-inside">
            <img :src="coverUrl" alt=""><div class="archive-inside-copy"><span>这一刻，从此开始</span><strong>慢慢写下，<br>好好记得。</strong><p>简章，写给自己的长篇。</p></div>
           </div>
          </div>
          <div class="archive-spine-line" aria-hidden="true"></div>
          <button v-if="!loginPanelVisible&&!checking" type="button" id="archive-cover-trigger" class="archive-cover-touch-target" aria-label="翻开简章" title="点击封面翻开书册" aria-controls="archive-login-panel" @click="openLogin"></button>
        </div>
        </div>
       </div>
     </div>
     <div v-if="checking" class="archive-arrival-loader" role="status"><span class="archive-loading-book" aria-hidden="true"><i></i><i></i><i></i></span><span>正在开启档案…</span></div>
     <footer class="archive-entrance-foot"><span>一页一页，成为自己。</span><span>天空与海 · AI 生成的装饰封面</span></footer>
   </section>
   <div v-if="pendingPrimary?.kind==='review'&&state.username&&!privateViewLocked" class="annual-navigation-status" role="status"><span class="archive-button-spinner" aria-hidden="true"></span>正在翻阅{{pendingPrimary.year?pendingPrimary.year+' 年':'年度回望'}}…</div>
   <div v-if="!checking&&state.username" class="j-private-region" :hidden="privateViewLocked||openingBook" :inert="privacyLocked||openingBook||!!pendingPrimary">

    <BookNavigation @unavailable="checkSession()" v-if="!focusedReading" :index="primaryIndex" :current="acceptedHash" :blocked="privacyLocked||openingBook||!!pendingPrimary" @navigate="navigate"/>
    <DraftRecovery v-if="recoveryKind" :key="recoveryKind" :state="recoveryState" :kind="recoveryKind" :editing="!!activeRecoveryDraft" :busy="busy||recoveryBusy" :blocked="!!activeRecoveryDraft&&!recoveryManager.canSubmit(activeRecoveryDraft)" @refresh="recoveryManager.refresh" @retry="recoveryManager.flush" @recover="recoverPrivateDraft" @discard="discardPrivateDraft"/>
    <section v-if="state.draft?.kind==='entry'&&state.draft.id&&(state.draft.attempt?.uncertain||conflict)" class="memory-recovery j-notice" aria-label="经历保存结果核对"><h2>先核对服务器上的经历</h2><p>本页文字与照片仍保留。原提交可能已经保存；不会自动更换版本号或重复上传照片。</p><button class="j-button j-button-light" :disabled="busy||recoveryBusy" @click="readEntryVersion">读取服务器版本</button></section>
    <section v-if="state.draft?.kind==='chapter'&&state.draft.id&&state.draft.attempt" class="memory-recovery j-notice" aria-label="章节保存结果核对"><h2>先核对服务器上的章节</h2><p>本页文字仍保留。读取当前版本不会改写章节，也不会自动重试保存。</p><button type="button" class="j-button j-button-light" :disabled="busy||recoveryBusy" @click="readChapterVersion">读取章节服务器版本</button></section>
    <section v-if="chapterConflict&&state.draft?.kind==='chapter'" class="draft-preview" aria-label="章节服务器当前版本"><h2>服务器上的章节 · 版本 {{chapterConflict.stage.version}}</h2><h3>{{chapterConflict.stage.title}}</h3><p>{{stageYears(chapterConflict.stage)}}<span v-if="chapterConflict.stage.ongoing"> · 正在经历</span></p><p class="j-prose">{{chapterConflict.stage.summary}}</p><p>请与本页文字核对。即使内容相同，也不代表已确认是哪一次提交保存的。</p><div class="j-actions"><button type="button" class="j-button j-button-ink" :disabled="busy||recoveryBusy" @click="rebaseChapterDraft">保留本页文字，继续编辑</button><button type="button" class="j-button j-button-light" :disabled="busy||recoveryBusy" @click="useServerChapterVersion">已核对，采用服务器章节</button></div></section>
    <section v-if="photoChangePending" class="memory-recovery j-notice" aria-label="照片操作结果核对"><h2>先核对照片状态</h2><p>上次照片操作的结果尚未确认。读取服务器状态后再继续，不会自动重复修改。</p><button type="button" class="j-button j-button-light" :disabled="busy||recoveryBusy" @click="reconcilePhotoChange">核对照片状态</button></section>
    <section v-if="entryConflict&&state.draft?.kind==='entry'" class="draft-preview" aria-label="经历服务器当前版本"><h2>服务器上的经历 · 版本 {{entryConflict.entry.version}}</h2><h3>{{entryConflict.entry.title}}</h3><p class="j-prose">{{entryConflict.entry.body}}</p><p class="j-prose">{{entryConflict.entry.feelings}}</p><p>服务器已保存 {{entryConflict.photos.length}} 张照片。需要保留的本页文字请先复制。</p><a :href="`#/entries/${entryConflict.entry.id}${entryConflict.entry.deleted?'?trash=true':''}`" target="_blank" rel="noopener" class="j-text-link">在新标签页核对经历与照片</a><p v-if="entryConflict.entry.deleted" class="j-hint">经历已在回收站中。请先查看原记录；不会从草稿自动恢复。</p><button v-else class="j-button j-button-light" :disabled="busy||recoveryBusy" @click="useServerEntryVersion">已核对，采用服务器版本</button></section>
    <section v-if="state.memoryDraft?.id&&(state.memoryDraft.attempt?.uncertain||conflict)" class="memory-recovery j-notice" aria-label="保存结果核对"><h2>先核对服务器上的记录</h2><p>本页草稿仍在。先读取当前版本，再决定如何继续；不会自动覆盖或重复上传照片。</p><button class="j-button j-button-light" :disabled="busy||recoveryBusy" @click="readMemoryVersion">读取服务器版本</button></section>
    <section v-if="state.memoryConflict" class="memory-recovery j-reading-sheet" aria-label="服务器当前版本"><template v-if="'fragment' in state.memoryConflict"><h2>服务器上的片段 · 版本 {{state.memoryConflict.fragment.version}}</h2><p class="j-prose">{{state.memoryConflict.fragment.body}}</p><p>{{state.memoryConflict.fragment.dateLabel}}</p><div v-if="!state.memoryConflict.fragment.deleted" class="fragment-photos"><img v-for="photo in state.memoryConflict.photos" :key="photo.id" :src="fragmentPhotoUrl(photo.id,true)" alt="服务器已保存的片段照片"></div><p v-if="state.memoryConflict.fragment.deleted||state.memoryConflict.fragment.convertedEntryId">这条片段已移入回收站或整理成经历，只能保留原文或查看关联记录。</p></template><template v-else><h2>{{state.memoryConflict.topic.title}} · 版本 {{state.memoryConflict.topic.version}}</h2><p class="j-prose">{{state.memoryConflict.topic.description}}</p><ol><li v-for="item in state.memoryConflict.entries" :key="item.entryId">{{item.unavailable?'原经历暂不可用':item.entry?.title}}</li></ol></template><p>继续编辑会保留本页文字与排序，采用上方版本号。曾尝试上传的照片会单独保留，待你检查后决定是否再次加入。</p><div class="j-actions"><button class="j-button j-button-ink" :disabled="busy||recoveryBusy" @click="rebaseMemoryDraft">保留本页内容，继续编辑</button><button class="j-text-button" :disabled="busy||recoveryBusy" @click="useServerMemoryVersion">使用服务器版本</button></div></section>
    <section v-if="state.memoryDraft?.kind==='fragment'&&state.memoryDraft.heldFiles.length" class="memory-recovery j-notice" aria-label="待核对的照片"><h2>这些照片没有自动再次上传</h2><p>它们可能已在上次保存中上传。请对照服务器照片后逐张决定，避免重复。</p><ul><li v-for="(file,index) in state.memoryDraft.heldFiles" :key="index">{{file.name}} <button class="j-text-button" :disabled="busy||state.memoryDraft.attempt?.uncertain" @click="chooseHeldFragmentPhoto(index,true)">加入下次上传</button><button class="j-text-button" :disabled="busy||state.memoryDraft.attempt?.uncertain" @click="chooseHeldFragmentPhoto(index,false)">无需再传</button></li></ul></section>
    <section v-if="resolvedConversion&&state.conversion" class="memory-recovery j-notice" aria-label="已整理片段的结果核对"><h2>这条片段已关联到一段经历</h2><p>请核对已生成经历。当前表单内容仍在内存中：{{state.conversion.form.title||'未填写标题'}}，{{state.conversion.form.feelings||'未填写当时感受'}}。</p><a :href="`#/entries/${resolvedConversion.fragment.convertedEntryId}${resolvedConversion.fragment.convertedEntryUnavailable?'?trash=true':''}`" target="_blank" rel="noopener" class="j-text-link">在新标签页核对已生成经历</a><button class="j-text-button" :disabled="busy||recoveryBusy" @click="acknowledgeConversion">确认关联，结束本次整理</button></section>
    <div class="archive-route-stage" :data-motion="sectionMotion" :data-pending="!!pendingPrimary">
    <div v-if="loading" class="j-loading archive-page-loader" role="status"><span class="archive-loading-book" aria-hidden="true"><i></i><i></i><i></i></span>正在翻开这一页…</div>
    <Transition :name="'archive-'+routeTheme" :css="!!sectionMotion&&!privateViewLocked&&routeMotionEnabled()" :duration="routeTheme==='book'?240:0" @enter="enterRoute" @before-leave="markLeavingRoute">
    <div v-if="!loading" :key="route.kind==='review'&&state.review?'review-'+state.review.year:route.kind" class="archive-route-body" :data-section-motion="sectionMotion" :data-route-theme="routeTheme" :data-scene="route.kind">
    <a v-if="route.kind!=='home'&&route.kind!=='chapter'&&!(route.kind==='timeline'&&state.page?.items.length)" href="#/" class="archive-page-bookmark"><AlbumIcon name="book"/><span>返回目录</span></a>
    <template v-if="route.kind==='home'&&state.home">
     <AlbumHome :home="state.home" :cover="cover" :image="art(coverName)" :last-read="lastRead" @cover="coverName=$event"/>
    </template>
    <RecallDesk v-else-if="route.kind==='recall'&&recall&&recall.owner===state.username" :work="recall" :period="recallPeriod" :stages="state.stages" :active="!privacyLocked" @busy="recallBusy=$event" @auth="checkSession()"/>
    <template v-else-if="route.kind==='fragments'">
     <div class="j-actions memory-filter-links"><a v-if="!route.trash" href="#/recall" class="j-text-link">拾忆 · 批量补记</a><a :href="route.trash?'#/fragments':'#/fragments?trash=true'" class="j-text-link">{{route.trash?'返回片段箱':'片段回收站'}}</a><a v-if="!state.stages.length" href="#/chapters/new" class="j-text-link">先建一个人生章节，便于稍后整理</a></div>
     <FragmentInbox :items="state.fragments" :draft="state.memoryDraft?.kind==='fragment'?state.memoryDraft:null" :conversion="state.conversion" :stages="state.stages" :busy="busy||recoveryBusy" :error="error" :allow-management="true" :photo-url="fragmentPhotoUrl" @new="startFragment()" @save="saveMemoryDraft" @cancel="cancelMemoryDraft" @files="selectFragmentFiles" @open-convert="convertFragmentById" @convert="saveConversion" @cancel-convert="cancelMemoryDraft" @edit="editFragmentById" @trash="trashFragmentById" @restore="restoreFragmentById" @remove-photo="(id,photoId)=>changeFragmentPhoto(id,photoId,false)" @restore-photo="(id,photoId)=>changeFragmentPhoto(id,photoId,true)" @unavailable="checkSession" @navigate="navigate"/>
     <button v-if="moreFragments" class="j-button" :disabled="paging||busy" @click="loadMoreFragments">{{paging?'正在翻页…':'再看一些片段'}}</button>
    </template>
    <template v-else-if="route.kind==='topics'">
     <form v-if="state.memoryDraft?.kind==='topic'" class="j-filters memory-picker-filter" @submit.prevent="loadCandidates()"><div class="j-field"><label for="topic-entry-search">查找要收录的经历</label><input id="topic-entry-search" v-model="candidateQuery" type="search" maxlength="200" :disabled="busy||state.memoryDraft.attempt?.uncertain"></div><button class="j-button j-button-light" :disabled="busy||recoveryBusy">查找</button></form>
     <TopicEditor :topics="state.topics" :detail="state.topic" :draft="state.memoryDraft?.kind==='topic'?state.memoryDraft:null" :entries="candidateEntries" :busy="busy||recoveryBusy" :error="error" @new="startTopic()" @open="openTopic" @edit="startTopic(state.topic||undefined)" @save="saveMemoryDraft" @cancel="cancelMemoryDraft" @toggle="toggleTopicEntry" @remove="toggleTopicEntry" @move="moveTopicEntry" @navigate="navigate"/>
     <nav v-if="state.memoryDraft?.kind==='topic'&&state.candidates&&(state.candidates.hasNext||state.candidates.page>0)" class="j-pagination" aria-label="可收录经历分页"><button class="j-button j-button-light" :disabled="busy||state.candidates.page===0" @click="loadCandidates(state.candidates.page-1)">上一页</button><span>第 {{state.candidates.page+1}} 页</span><button class="j-button j-button-light" :disabled="busy||!state.candidates.hasNext" @click="loadCandidates(state.candidates.page+1)">下一页</button></nav>
    </template>
    <template v-else-if="route.kind==='compare'">
     <form class="j-filters memory-picker-filter" @submit.prevent="loadCandidates()"><div class="j-field"><label for="comparison-search">查找一段经历</label><input id="comparison-search" v-model="candidateQuery" type="search" maxlength="200"></div><button class="j-button j-button-light" :disabled="busy||recoveryBusy">查找</button></form>
     <ReflectionComparison :entries="candidateEntries" :selected="state.entry" :reflection-id="comparisonReflectionId" :busy="busy||recoveryBusy" @entry-change="chooseComparisonEntry" @reflection-change="chooseComparisonReflection" @navigate="navigate"/>
     <nav v-if="state.candidates&&(state.candidates.hasNext||state.candidates.page>0)" class="j-pagination" aria-label="对照经历分页"><button class="j-button j-button-light" :disabled="state.candidates.page===0" @click="loadCandidates(state.candidates.page-1)">上一页</button><span>第 {{state.candidates.page+1}} 页</span><button class="j-button j-button-light" :disabled="!state.candidates.hasNext" @click="loadCandidates(state.candidates.page+1)">下一页</button></nav>
    </template>
    <template v-else-if="(route.kind==='entryEditor'||route.kind==='chapterEditor')&&state.draft"><a :href="state.draft.kind==='entry'?'#/entries':'#/'" class="j-back-link">返回{{state.draft.kind==='entry'?'经历与感悟':'人生章节'}}</a><EditorForm :blocked="privacyLocked" :autosave="recoveryState.status" :draft="state.draft" :stages="state.stages" :busy="busy||recoveryBusy" :fields="fields" @save="saveDraft"/></template>
    <article v-else-if="route.kind==='chapter'&&chapter&&state.chapter" class="j-reading-page album-chapter-page"><div class="j-page-topline"><a href="#/" class="j-back-link">返回人生章节</a><a :href="`#/chapters/${chapter.id}/edit`" class="j-text-link">整理这一章</a></div><header class="album-chapter-cover"><img :src="coverUrl" alt="AI 生成的海面，章节装饰封面"><div><p>{{stageYears(chapter)}}<span v-if="chapter.ongoing">正在经历</span></p><h1>{{chapter.title}}</h1><p v-if="chapter.summary" class="j-lead">{{chapter.summary}}</p><p class="j-meta"><span>{{chapter.experienceCount}} 段经历</span><span>{{chapter.reflectionCount}} 则感悟</span></p></div><small>AI 生成装饰封面</small></header><section class="j-section"><div class="j-section-heading"><h2>收录在这一章</h2><a :href="`#/write?chapter=${chapter.id}`" class="j-button j-button-light">＋ 写一段经历</a></div><EntryCollection v-if="stageEntries.length" :items="stageEntries" :busy="busy||recoveryBusy" @favorite="favorite"/><p v-else class="j-empty-inline">这一章还没有经历，先留个位置给未来的故事。</p><a v-if="chapter.experienceCount>state.chapter.entries.length" :href="`#/entries?stageId=${chapter.id}`" class="j-text-link">当前展示最早的 {{state.chapter.entries.length}} 段，分批查看全部经历</a></section><ReflectionSection :reflections="state.chapter.reflections" :target-id="chapter.id" target-kind="chapter" :title="chapter.title" :draft="state.reflection" :busy="busy||recoveryBusy" @open="openReflection" @save="saveReflection" @cancel="cancelReflection"/></article>
    <article v-else-if="route.kind==='entry'&&entry&&state.entry" class="j-reading-page album-entry-page"><div class="j-page-topline"><a v-if="entryOrigin" :href="entryOrigin.hash" class="j-back-link" data-reading-return @click="returnToReadingOrigin">{{returnLabel(entryOrigin)}}</a><a v-else :href="entry.deleted?'#/trash':'#/entries'" class="j-back-link">返回{{entry.deleted?'回收站':'经历与感悟'}}</a><div class="album-reading-tools"><button type="button" class="j-text-button" :aria-pressed="focusedReading" @click="focusedReading=!focusedReading"><AlbumIcon :name="focusedReading?'close':'focus'"/>{{focusedReading?'退出专注':'专注阅读'}}</button><a v-if="!entry.deleted" :href="`#/write?id=${entry.id}`" class="j-text-link">编辑这一段</a></div></div><p v-if="entry.deleted" class="j-notice">这段经历在回收站中。恢复后可以继续编辑、查看照片和追加感悟。</p><header class="j-detail-header"><p class="j-muted">{{entry.dateLabel}}</p><h1>{{entry.title}}</h1><p class="j-meta"><span>{{entry.categoryLabel}}</span><span v-if="entry.place">{{entry.place}}</span><span v-if="entry.mood">{{entry.mood}}</span><span v-if="entry.highlight">✧ 珍藏时刻</span></p><a v-if="entry.stageId" :href="`#/chapters/${entry.stageId}`" class="j-text-link">收录于：{{entry.stageTitle}}</a></header><div class="album-entry-spread"><div class="j-reading-sheet"><h2 class="j-reading-label">发生的事</h2><p class="j-prose">{{entry.body}}</p><section v-if="entry.feelings" class="j-feelings"><h2>当时的感受</h2><p class="j-prose">{{entry.feelings}}</p></section><p v-if="entry.tags" class="j-tags">标签：{{entry.tags}}</p></div><PhotoGallery :key="entry.id" :active="!privacyLocked&&!openingBook&&!pendingPrimary" :photos="state.entry.photos" :removed-photos="state.entry.removedPhotos" :busy="busy||recoveryBusy" :readonly="entry.deleted" @remove="removePhoto" @restore="restorePhoto" @unavailable="checkSession"/></div><a v-if="!entry.deleted" :href="`#/compare?entry=${entry.id}`" class="j-text-link memory-compare-link">对照当时与后来的感悟</a><ReflectionSection :reflections="state.entry.reflections" :target-id="entry.id" target-kind="entry" :title="entry.title" :draft="state.reflection" :busy="busy||recoveryBusy" :readonly="entry.deleted" @open="openReflection" @save="saveReflection" @cancel="cancelReflection"/><div class="j-record-actions"><button v-if="entry.deleted" type="button" class="j-button j-button-ink" :disabled="busy||recoveryBusy" @click="restore(state.entry)">恢复经历</button><template v-else><button type="button" class="j-button j-button-light" :disabled="busy||recoveryBusy" :aria-pressed="entry.highlight" @click="favorite(state.entry)">{{entry.highlight?'取消珍藏':'珍藏这个时刻'}}</button><button type="button" class="j-text-button j-danger" :disabled="busy||recoveryBusy" @click="moveToTrash">移入回收站</button></template></div></article>
    <template v-else-if="listRoute&&state.page">
     <header v-if="listRoute.kind==='trash'" class="j-page-heading j-heading-with-action"><div><h1>回收站</h1><p>移走的经历仍在这里，文字、照片与感悟可以一起恢复。</p></div><a href="#/settings" class="j-text-link">返回整理与备份</a></header>
     <h1 v-else class="archive-sr-title">{{listRoute.kind==='timeline'?'时间之书':'经历与感悟'}}</h1>
     <details class="album-filter-drawer" :open="!!(filter.q||filter.year||filter.category||(!timelineChapter&&filter.stageId)||filter.highlight)"><summary><AlbumIcon name="search"/>找一段记忆<span>关键词、时间、章节与珍藏</span></summary><YearTrail v-if="listRoute.kind==='timeline'" :stages="state.stages" :year="listRoute.filters.year" @period="recallPeriod=$event" @auth="checkSession()"/><form class="j-filters" @submit.prevent="applyFilters"><div class="j-field j-filter-search"><label for="filter-search">找一段记忆</label><input id="filter-search" v-model="filter.q" type="search" maxlength="200" placeholder="标题、正文、感受、标签或地点"></div><div class="j-field"><label for="filter-year">年份</label><input id="filter-year" v-model="filter.year" type="number" min="1" max="9999" placeholder="全部年份"></div><div class="j-field"><label for="filter-category">类别</label><select id="filter-category" v-model="filter.category"><option value="">全部类别</option><option v-for="item in categories" :key="item.value" :value="item.value">{{item.label}}</option></select></div><div v-if="!timelineChapter" class="j-field"><label for="filter-stage">章节</label><select id="filter-stage" v-model="filter.stageId"><option value="">全部章节</option><option v-for="item in state.stages" :key="item.id" :value="item.id">{{item.title}}</option></select></div><label class="j-check"><input v-model="filter.highlight" type="checkbox">只看珍藏</label><div class="j-actions"><button type="submit" class="j-button j-button-ink" :disabled="busy||recoveryBusy">查找</button><a :href="clearListHash" class="j-text-link">清除筛选</a></div></form></details>
     <template v-if="listRoute.kind==='entries'">
      <div class="atlas-tools" role="group" aria-label="从全部经历中寻找">
       <button :aria-expanded="atlas?.mode==='people'" @click="toggleAtlas('people')">一起走过的人</button>
       <button :aria-expanded="atlas?.mode==='places'" @click="toggleAtlas('places')">我的足迹</button>
      </div>
      <MemoryAtlas v-if="atlas&&!privateViewLocked" :atlas="atlas" @auth="checkSession()"/>
     </template>
     <div class="album-collection-bar"><p class="j-results-caption">第 {{state.page.page+1}} 页 / 本页 {{state.page.items.length}} 段经历<span v-if="listRoute.kind==='timeline'">按发生时间从近到远排列，时间不详的记忆排在最后。模糊日期保留原有精度。</span></p><div v-if="listRoute.kind==='entries'" class="album-segment" role="group" aria-label="当前页浏览方式"><button type="button" :aria-pressed="collectionMode==='album'" @click="collectionMode='album'"><AlbumIcon name="photo"/>相册</button><button type="button" :aria-pressed="collectionMode==='list'" @click="collectionMode='list'"><AlbumIcon name="list"/>列表</button></div></div>
     <AlbumCollection v-if="listRoute.kind==='entries'&&collectionMode==='album'&&state.page.items.length" :items="state.page.items" :busy="busy||recoveryBusy||privacyLocked" :active="!privateViewLocked" @favorite="favorite" @unavailable="checkSession"/>
     <TimelineBook v-else-if="listRoute.kind==='timeline'&&state.page.items.length" :initial-id="timelineInitialId" :initial-scroll="timelineScroll" :load-detail="readTimelinePage" @load-error="timelineError" :items="state.page.items" :chapter="timelineChapter" :busy="busy||recoveryBusy||privacyLocked" :active="!privateViewLocked" @favorite="favorite" @read="openTimelineEntry"/>
     <EntryCollection v-else-if="state.page.items.length" :items="state.page.items" :trash="listRoute.kind==='trash'" :busy="busy||recoveryBusy" @favorite="favorite" @restore="restore"/>
     <div v-else class="j-empty"><h2>{{listRoute.kind==='trash'?'回收站里没有符合条件的经历。':'还没有找到这一段。'}}</h2><p>可以换一个关键词，或清除筛选再看看。</p><div v-if="timelineChapter" class="j-actions"><a :href="`#/write?chapter=${timelineChapter.id}`" class="j-button j-button-light">写一段经历</a><a :href="`#/chapters/${timelineChapter.id}`" class="j-text-link">本章简介与感悟</a></div><a :href="clearListHash" class="j-text-link">查看全部</a></div>
     <nav v-if="state.page.page>0||state.page.hasNext" class="j-pagination" aria-label="经历分页"><a v-if="state.page.page>0" :href="pageLink(state.page.page-1)" class="j-button j-button-light">{{listRoute.kind==='timeline'?'上一册':'上一页'}}</a><span v-else></span><span>第 {{state.page.page+1}} {{listRoute.kind==='timeline'?'册':'页'}}</span><a v-if="state.page.hasNext" :href="pageLink(state.page.page+1)" class="j-button j-button-light">{{listRoute.kind==='timeline'?'下一册':'下一页'}}</a><span v-else></span></nav>
    </template>
    <AnnualReview v-else-if="route.kind==='review'&&state.review" :review="state.review" :entries="reviewEntries" :hydrating="reviewHydrating" :restore-id="reviewRestoreId" :restoration-ready="!privacyLocked&&!pendingPrimary" :busy="busy||recoveryBusy||privacyLocked" :active="!privateViewLocked" @favorite="favorite" @year="selectReviewYear" @unavailable="checkSession" @restored="finishReviewRestore"/>
    <template v-else-if="route.kind==='settings'"><header class="j-page-heading"><h1>整理与备份</h1><p>让记忆有序，也给它们留一份妥善保管的副本。</p></header><SafetySettings :state="safetyState" :busy="busy||safetyState.busy" @refresh="safetyCenter.load()" @revoke="revokeSecuritySession" @events="page=>safetyCenter.load(page)" @history="page=>safetyCenter.load(undefined,page)" @export="downloadArchive"/><div class="j-settings"><section><div><h2>回收站</h2><p>查看移走的经历，将文字、照片和感悟一起恢复。</p></div><a href="#/trash" class="j-button j-button-light">打开回收站</a></section><section><div><h2>登录与退出</h2><p>当前账号：{{state.username}}。退出会清除本页的私人内容和未保存草稿。</p></div><button type="button" class="j-button j-button-light" :disabled="busy||privacyLocked" @click="signOut()">退出登录</button></section></div></template>
    <div v-else-if="!error" class="j-empty"><h1>这一页不在这里。</h1><p>链接可能已改变，或这段内容已不再可用。</p><a href="#/" class="j-button j-button-light">回到人生章节</a></div>
    </div>
    </Transition>
    </div>
   </div>
   <footer v-if="state.username&&!checking&&!openingBook" class="j-footer"><a href="#/" class="archive-footer-home"><AlbumIcon name="book"/> 简章 · 你的人生，未完待续。</a><div><button type="button" class="j-text-button" :disabled="busy||privacyLocked" @click="signOut()">退出登录</button></div></footer>
  </main>
 </div>
</template>
