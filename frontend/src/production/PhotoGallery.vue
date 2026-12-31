<script setup lang="ts">
import {computed,nextTick,onBeforeUnmount,ref,watch} from 'vue';
import {horizontalSwipe} from '../album/swipe';
import {movePhoto,type Pose} from './photoTransform';
import type {Photo} from '../services/api';

const props=withDefaults(defineProps<{photos:Photo[];removedPhotos:Photo[];busy:boolean;readonly?:boolean;active?:boolean}>(),{active:true});
const emit=defineEmits<{remove:[photoId:string];restore:[photoId:string];unavailable:[]}>();
const failed=ref<string[]>([]);
const photoUrl=(id:string)=>`/media/${encodeURIComponent(id)}`;
const dialog=ref<HTMLDialogElement|null>(null);
const previewId=ref<string|null>(null);
const originalReady=ref(false);
const originalFailed=ref(false);
const previewThumbnailFailed=ref(false);
const canShow=computed(()=>props.active&&!props.readonly);
const previewIndex=computed(()=>props.photos.findIndex(photo=>photo.id===previewId.value));
const selectedPhoto=computed(()=>previewIndex.value>=0?props.photos[previewIndex.value]:undefined);
let opener:HTMLElement|null=null;
function isHeic(photo:Photo){
 const contentType='contentType' in photo?photo.contentType:undefined;
 return typeof contentType==='string'&&/^image\/hei[cf]$/i.test(contentType);
}
function originalUrl(photo:Photo){return photoUrl(photo.id)+(isHeic(photo)?'?download=true':'');}
function onError(id:string){
 if(!canShow.value||failed.value.includes(id))return;
 failed.value.push(id);emit('unavailable');
}
function choosePreview(id:string){
 resetPhoto();previewId.value=id;originalReady.value=false;originalFailed.value=false;previewThumbnailFailed.value=false;
}
async function openPreview(id:string,event:MouseEvent){
 if(!canShow.value||!props.photos.some(photo=>photo.id===id)||failed.value.includes(id))return;
 opener=event.currentTarget instanceof HTMLElement?event.currentTarget:null;
 choosePreview(id);
 await nextTick();
 if(canShow.value&&previewId.value===id&&dialog.value&&!dialog.value.open)dialog.value.showModal();
}
function closePreview(restoreFocus=true){
 const trigger=opener;opener=null;
 if(dialog.value?.open)dialog.value.close();
 resetPhoto();previewId.value=null;
 if(restoreFocus&&canShow.value&&trigger?.isConnected)trigger.focus({preventScroll:true});
}
function handleClosed(){if(!dialog.value?.open&&previewId.value!==null)closePreview();}
const stage=ref<HTMLElement>();
const initial=():Pose=>({scale:1,x:0,y:0});
const pose=ref(initial());
const zoom=computed(()=>pose.value.scale);
function followPhoto(distance:number){
 const el=stage.value;
 if(!el)return;
 if(!distance){
  el.style.removeProperty('--photo-drag');
  el.classList.remove('is-sliding');
  return;
 }
 const adjacent=props.photos[previewIndex.value+(distance<0?1:-1)];
 const shift=Math.sign(distance)*Math.min(88,Math.abs(distance)*(adjacent?0.42:0.12));
 el.style.setProperty('--photo-drag',shift+'px');
 el.classList.add('is-sliding');
}
const slide=horizontalSwipe(stepPreview,followPhoto);
type Point={x:number;y:number};
type Gesture={point:Point;span:number;pose:Pose;multi:boolean;dragged:boolean};
let gesture:Gesture|undefined,mouse:Pick<Gesture,'pose'|'point'>|undefined;
let lastTap:{time:number;point:Point}|undefined;
let lastTouch=0;
let hold:number|undefined;
const shortcuts=ref(false);
function cancelHold(){if(hold!==undefined)window.clearTimeout(hold);hold=undefined;}
function resetPhoto(){
 cancelHold();shortcuts.value=false;
 pose.value=initial();
 gesture=mouse=lastTap=undefined;
 slide.touchcancel();
}
function local(el:HTMLElement,x:number,y:number){
 const box=el.getBoundingClientRect();
 return {x:x-box.left-box.width/2,y:y-box.top-box.height/2};
}
function transform(base:Pose,from:Point,to:Point,scale:number){
 const el=stage.value;
 if(!el)return;
 const img=el.querySelector<HTMLImageElement>('.is-ready')||el.querySelector('img');
 const width=el.clientWidth,height=el.clientHeight;
 if(!width||!height)return;
 const imageRatio=img?.naturalWidth&&img.naturalHeight?img.naturalWidth/img.naturalHeight:width/height;
 pose.value=movePhoto({width,height,imageRatio},base,from,to,scale);
}
function toggleZoom(point:Point={x:0,y:0}){
 if(zoom.value>1)resetPhoto();
 else transform(pose.value,point,point,2);
}
watch(stage,(el,_,cleanup)=>{
 if(!el||typeof ResizeObserver==='undefined')return;
 const observer=new ResizeObserver(()=>{
  if(zoom.value>1)transform(pose.value,pose.value,pose.value,zoom.value);
 });
 observer.observe(el);
 cleanup(()=>observer.disconnect());
});
function touches(e:TouchEvent){
 const a=e.touches[0],b=e.touches[1]||a;
 return {
  point:local(e.currentTarget as HTMLElement,(a.clientX+b.clientX)/2,(a.clientY+b.clientY)/2),
  span:Math.max(1,Math.hypot(a.clientX-b.clientX,a.clientY-b.clientY))
 };
}
function begin(e:TouchEvent,multi:boolean){
 cancelHold();
 if(!multi&&!shortcuts.value)hold=window.setTimeout(()=>{
  if(!gesture||gesture.dragged||!canShow.value)return;
  gesture=lastTap=undefined;
  slide.touchcancel();
  shortcuts.value=true;
 },520);

 slide.touchcancel();
 gesture={...touches(e),pose:pose.value,multi,dragged:false};
 if(!multi&&zoom.value===1)slide.touchstart(e);
 else lastTap=undefined;
}
const swipe={
 touchstart(e:TouchEvent){begin(e,e.touches.length>1);},
 touchmove(e:TouchEvent){
  if(!gesture||!e.touches.length)return;
  const {point,span}=touches(e),base=gesture;
  if(Math.hypot(point.x-base.point.x,point.y-base.point.y)>=10){base.dragged=true;cancelHold();}
  if(base.multi||base.pose.scale>1){
   transform(base.pose,base.point,point,base.pose.scale*span/base.span);
  }else slide.touchmove(e);
 },
 touchcancel(){cancelHold();gesture=lastTap=undefined;slide.touchcancel();},
 touchend(e:TouchEvent){
  cancelHold();lastTouch=Date.now();
  const base=gesture,end=e.changedTouches[0];
  gesture=undefined;
  if(!base||!end)return;
  if(e.touches.length){begin(e,true);return;}
  if(base.multi)return;
  const point=local(e.currentTarget as HTMLElement,end.clientX,end.clientY);
  const dx=point.x-base.point.x,dy=point.y-base.point.y;
  if(!base.dragged&&Math.hypot(dx,dy)<10){
   if(lastTap&&e.timeStamp-lastTap.time<300&&Math.hypot(lastTap.point.x-point.x,lastTap.point.y-point.y)<32){
    toggleZoom(point);lastTap=undefined;
   }else lastTap={time:e.timeStamp,point};
   return;
  }
  lastTap=undefined;
  if(base.pose.scale===1&&dy>90&&dy>2*Math.abs(dx))closePreview();
  else if(base.pose.scale===1)slide.touchend(e);
 }
};
function mouseZoom(e:MouseEvent){
 if(Date.now()-lastTouch>500)toggleZoom(local(e.currentTarget as HTMLElement,e.clientX,e.clientY));
}
function panStart(e:PointerEvent){
 if(e.pointerType!=='mouse'||e.button!==0||zoom.value<=1)return;
 const el=e.currentTarget as HTMLElement;
 el.setPointerCapture(e.pointerId);
 mouse={pose:pose.value,point:{x:e.clientX,y:e.clientY}};
}
function endPan(){mouse=undefined;}
function pan(e:PointerEvent){
 if(mouse&&e.pointerType==='mouse'&&e.buttons===1)
  transform(mouse.pose,mouse.point,{x:e.clientX,y:e.clientY},mouse.pose.scale);
}
const direction=ref(1);
function stepPreview(delta:-1|1){
 followPhoto(0);
 direction.value=delta;
 if(!canShow.value||!selectedPhoto.value)return;
 const next=props.photos[previewIndex.value+delta];
 if(next)choosePreview(next.id);
}
function handlePreviewKey(event:KeyboardEvent){
 if(event.ctrlKey||event.metaKey||event.altKey)return;
 if(['+','=','-','0'].includes(event.key)){
  event.preventDefault();
  transform(pose.value,pose.value,pose.value,event.key==='0'?1:zoom.value+(event.key==='-'?-.5:.5));
  return;
 }
 if(zoom.value>1&&event.key.startsWith('Arrow')){
  event.preventDefault();
  const x=event.key==='ArrowLeft'?60:event.key==='ArrowRight'?-60:0;
  const y=event.key==='ArrowUp'?60:event.key==='ArrowDown'?-60:0;
  transform(pose.value,{x:0,y:0},{x,y},zoom.value);
  return;
 }
 if(event.key==='ArrowLeft'||event.key==='ArrowRight'){
  event.preventDefault();stepPreview(event.key==='ArrowLeft'?-1:1);
 }
}
function previewImageId(event:Event){return event.currentTarget instanceof HTMLImageElement?event.currentTarget.dataset.photoId:undefined;}
function markOriginalReady(event:Event){if(canShow.value&&previewId.value===previewImageId(event))originalReady.value=true;}
function markOriginalFailed(event:Event){
 const id=previewImageId(event);
 if(!canShow.value||!id||previewId.value!==id)return;
 originalFailed.value=true;
 if(previewThumbnailFailed.value)onError(id);
}
function markPreviewThumbnailFailed(event:Event){
 const id=previewImageId(event);
 if(!canShow.value||!id||previewId.value!==id)return;
 previewThumbnailFailed.value=true;
 if(originalFailed.value||(selectedPhoto.value&&isHeic(selectedPhoto.value)))onError(id);
}
// Privacy lock, account switching, deletion and stale route teardown must
// remove the top-layer dialog and all full-resolution photo requests.
watch([canShow,selectedPhoto],()=>{
 if(!canShow.value||!selectedPhoto.value)closePreview(false);
 if(!canShow.value)failed.value=[];
},{flush:'sync'});
onBeforeUnmount(()=>closePreview(false));
</script>
<template>
 <section v-if="photos.length||removedPhotos.length" class="j-photos" aria-label="这段经历的照片">
  <div class="j-section-heading"><h2>记忆里的画面</h2><span class="j-muted">{{photos.length}} 张照片</span></div>
  <p v-if="readonly" class="j-muted">恢复这段经历后即可查看照片。</p>
  <div v-else-if="canShow" class="j-photo-grid photo-contact-grid">
   <figure v-for="(photo,index) in photos" :key="photo.id">
    <button v-if="!failed.includes(photo.id)" type="button" class="photo-preview-trigger" :aria-label="`查看照片 ${index+1}`" aria-haspopup="dialog" @click="openPreview(photo.id,$event)">
     <img :src="photoUrl(photo.id)+'?thumbnail=true'" :alt="`这段经历的第 ${index+1} 张照片`" :loading="index===0?'eager':'lazy'" :fetchpriority="index===0?'auto':'low'" decoding="async" @error="onError(photo.id)">
     <span class="photo-preview-mark" aria-hidden="true"><svg viewBox="0 0 24 24" width="19" height="19" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round"><path d="M14 4h6v6M20 4l-6 6M10 20H4v-6M4 20l6-6"/></svg></span>
    </button>
    <p v-else class="j-photo-unavailable">这张照片暂时无法读取，请重新打开这一页。</p>
    <figcaption><span>照片 {{index+1}}</span><button type="button" class="j-text-button j-danger" :disabled="busy" @click="emit('remove',photo.id)">移除照片</button></figcaption>
   </figure>
  </div>
  <div v-if="canShow&&removedPhotos.length" class="j-removed-photos"><h3>已移除的照片</h3><p class="j-hint">原照片仍私密保留。恢复后可再次查看。{{photos.length>=6?'目前已有 6 张照片，请先移除一张再恢复。':''}}</p><ul class="j-file-list"><li v-for="(photo,index) in removedPhotos" :key="photo.id"><span>已移除照片 {{index+1}}</span><button type="button" class="j-text-button" :disabled="busy||photos.length>=6" @click="emit('restore',photo.id)">恢复照片</button></li></ul></div>
  <dialog ref="dialog" class="photo-viewer" aria-label="照片查看器" @cancel.prevent="closePreview()" @close="handleClosed" @click.self="closePreview()" @keydown="handlePreviewKey">
   <div v-if="canShow&&selectedPhoto" class="photo-viewer-inner">
    <div class="photo-viewer-heading">
     <div><span>记忆里的画面</span><strong aria-live="polite">{{previewIndex+1}} / {{photos.length}}</strong></div>
     <button type="button" class="photo-viewer-control" aria-label="照片操作" :aria-expanded="shortcuts" @click="shortcuts=!shortcuts">···</button>
     <button type="button" class="photo-viewer-control" :aria-label="zoom>1?'还原照片':'放大照片'" @click="toggleZoom()">{{zoom>1?'−':'＋'}}</button>
     <button type="button" class="photo-viewer-control photo-viewer-close" aria-label="关闭照片查看器" autofocus @click="closePreview()"><svg viewBox="0 0 24 24" width="22" height="22" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" aria-hidden="true"><path d="m6 6 12 12M18 6 6 18"/></svg></button>
    </div>
    <div ref="stage" :key="selectedPhoto.id" class="photo-viewer-stage" v-on="swipe"
      :class="{'is-zoomed':zoom>1}" @dblclick="mouseZoom" @dragstart.prevent
      @pointerdown="panStart" @pointermove="pan" @lostpointercapture="endPan" :style="{'--offset':direction*28+'px','--image-scale':zoom,'--pan-x':pose.x+'px','--pan-y':pose.y+'px'}">
     <img v-if="!previewThumbnailFailed" :src="photoUrl(selectedPhoto.id)+'?thumbnail=true'" :alt="`第 ${previewIndex+1} 张照片`" :aria-hidden="originalReady" class="photo-viewer-thumb" :data-photo-id="selectedPhoto.id" decoding="async" @error="markPreviewThumbnailFailed">
     <img v-if="!isHeic(selectedPhoto)&&!originalFailed" :src="photoUrl(selectedPhoto.id)" :alt="`第 ${previewIndex+1} 张照片`" class="photo-viewer-full" :class="{'is-ready':originalReady}" :aria-hidden="!originalReady" :data-photo-id="selectedPhoto.id" decoding="async" @load="markOriginalReady" @error="markOriginalFailed">
     <p v-if="previewThumbnailFailed&&(originalFailed||isHeic(selectedPhoto))" class="photo-viewer-error" role="status">这张照片暂时无法读取。</p>
    </div>
    <div v-if="shortcuts" class="photo-shortcuts" role="group" aria-label="快捷操作">
     <a :href="photoUrl(selectedPhoto.id)+'?download=true'" download>保存原图</a>
     <button @click="toggleZoom();shortcuts=false">{{zoom>1?'还原大小':'放大细看'}}</button>
     <button @click="shortcuts=false">收起</button>
    </div>
    <div class="photo-viewer-footer">
     <button type="button" class="photo-viewer-control" aria-label="上一张照片" :aria-disabled="previewIndex<=0" @click="stepPreview(-1)">‹</button>
     <div class="photo-viewer-caption">
      <button type="button" v-if="originalFailed" class="photo-viewer-control photo-retry" @click="choosePreview(selectedPhoto.id)">重试原图</button>
      <span v-else-if="!originalReady&&!isHeic(selectedPhoto)" role="status">原图加载中…</span>
      <a :href="originalUrl(selectedPhoto)" target="_blank" rel="noopener" class="photo-viewer-original">{{isHeic(selectedPhoto)?'下载原图':'查看原图'}}</a>
     </div>
     <button type="button" class="photo-viewer-control" aria-label="下一张照片" :aria-disabled="previewIndex>=photos.length-1" @click="stepPreview(1)">›</button>
    </div>
   </div>
  </dialog>
 </section>
</template>
<style scoped>
/* Uniform contact prints, with a single full-width frame when there is only one image. */
.photo-contact-grid.j-photo-grid {grid-template-columns:repeat(3,minmax(0,1fr));gap:14px;align-items:start}
.photo-contact-grid.j-photo-grid figure:nth-child(n) {grid-column:auto;margin-top:0;min-width:0;padding:7px 7px 0;border-radius:12px}
.photo-contact-grid.j-photo-grid figure:only-child {grid-column:1/-1}
.photo-preview-trigger {position:relative;display:block;width:100%;padding:0;border:0;border-radius:9px;overflow:hidden;background:#e8e9e4;cursor:zoom-in}
.photo-contact-grid.j-photo-grid figure:nth-child(n) .photo-preview-trigger img {
 display:block;width:100%;height:auto;aspect-ratio:1.28;max-height:none;object-fit:cover;border-radius:0;
}
.photo-contact-grid.j-photo-grid figure:only-child .photo-preview-trigger img {aspect-ratio:1.9;object-fit:contain;max-height:420px}
.photo-preview-mark {
 position:absolute;right:8px;bottom:8px;color:#fff;background:#203742c9;border-radius:7px;
 width:32px;height:32px;display:grid;place-items:center;
}
.photo-contact-grid figcaption {gap:8px;flex-wrap:wrap;padding:8px 2px 5px}
.photo-viewer {
 box-sizing:border-box;width:min(94vw,1100px);height:min(89dvh,850px);max-width:none;max-height:none;
 margin:auto;padding:0;overflow:hidden;background:#182b36;color:#f4f1e8;border:1px solid #a2b4b45e;
 border-radius:20px;box-shadow:0 22px 88px #07172290;overscroll-behavior:contain;
}
.photo-viewer::backdrop {background:#0c1e2bea}
.photo-viewer-inner {height:100%;display:grid;grid-template-rows:auto minmax(0,1fr) auto;gap:12px;padding:18px;box-sizing:border-box}
.photo-viewer-heading,.photo-viewer-footer {display:flex;align-items:center;justify-content:space-between;gap:12px}
.photo-viewer-heading {padding:0 4px}
.photo-viewer-heading div {display:flex;flex-wrap:wrap;align-items:center;gap:12px;font-size:14px}
.photo-viewer-heading strong {font-family:Georgia,serif;font-weight:400;font-size:20px;color:#c0d9df}
.photo-viewer-stage {position:relative;min-height:0;min-width:0;overflow:hidden;display:grid;place-items:center;background:#10212c;border-radius:10px}
.photo-shortcuts{position:absolute;z-index:2;bottom:max(84px,calc(env(safe-area-inset-bottom) + 70px));left:50%;transform:translateX(-50%);display:flex;justify-content:center;gap:4px;padding:6px;background:#203846;border-radius:18px;box-shadow:0 4px 20px #0004}
.photo-shortcuts :is(button,a){display:flex;align-items:center;white-space:nowrap;min-height:44px;background:none;border:none;color:white;padding:8px;font:15px system-ui;cursor:pointer}
.photo-viewer-stage {-webkit-touch-callout:none;cursor:zoom-in;user-select:none;-webkit-user-select:none}
.photo-viewer-stage.is-zoomed {cursor:grab}
.photo-viewer-stage.is-zoomed:active {cursor:grabbing}
.photo-viewer-stage img {transform:translate3d(var(--pan-x),var(--pan-y),0) scale(var(--image-scale));position:absolute;inset:0;width:100%;height:100%;object-fit:contain}
.photo-viewer-full {opacity:0}
.photo-viewer-full.is-ready {opacity:1}
.photo-viewer-error {font-size:14px;color:#e8dfd1;padding:16px;text-align:center}
.photo-viewer-footer {padding:0 8px}
.photo-viewer-control {
 width:44px;height:44px;display:grid;place-content:center;padding:0;flex:none;
 border:1px solid #bdcecf6b;background:#28404c;color:#fff;border-radius:11px;
 font-family:system-ui,sans-serif;font-size:30px;line-height:1;cursor:pointer;
}
.photo-viewer-control.photo-retry {width:auto;font-size:14px;padding:0 12px}
.photo-viewer-control[aria-disabled="true"] {opacity:.28;cursor:default}
.photo-viewer-caption {display:flex;align-items:center;flex-wrap:wrap;justify-content:center;gap:5px 14px;font-size:12px;color:#d4e0df;text-align:center}
.photo-viewer-original {color:#ecf2ee!important;text-decoration:underline;text-underline-offset:4px;display:inline-flex;align-items:center;min-height:44px}
.photo-viewer :is(a,button):focus-visible {outline:3px solid #b6dce8;outline-offset:3px}
:global(html:has(.photo-viewer[open])) {overflow:hidden;scrollbar-gutter:stable}
@media(prefers-reduced-motion:no-preference){
 .photo-viewer[open] {animation:photo-viewer-open 240ms cubic-bezier(.2,.8,.2,1) both}
 .photo-viewer-stage {animation:photo-slide 220ms ease-out;translate:var(--photo-drag,0px) 0;transition:translate 160ms ease-out}
 .photo-viewer-stage.is-sliding {transition:none}
 @keyframes photo-slide {from{opacity:.55;transform:translateX(var(--offset))}}
 .photo-viewer-full {transition:opacity 150ms ease-out}
 @keyframes photo-viewer-open {from{opacity:0;transform:scale(.98)}to{opacity:1;transform:none}}
}
@media(max-width:760px){
 .photo-contact-grid.j-photo-grid {grid-template-columns:repeat(2,minmax(0,1fr));gap:10px}
}
@media(max-width:480px), (max-height:480px) and (pointer:coarse){
 .photo-viewer {width:100vw;height:100dvh;border:0;border-radius:0}
 .photo-viewer-inner {padding:max(12px,env(safe-area-inset-top)) max(13px,env(safe-area-inset-right)) max(12px,env(safe-area-inset-bottom)) max(13px,env(safe-area-inset-left));gap:9px}
 .photo-viewer-heading div {font-size:12px;gap:7px}
 .photo-contact-grid.j-photo-grid figure:only-child .photo-preview-trigger img {aspect-ratio:1.35;max-height:340px}
}
</style>
