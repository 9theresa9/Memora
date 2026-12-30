<script setup lang="ts">
import {computed,nextTick,onBeforeUnmount,ref,watch} from 'vue';
import {horizontalSwipe} from '../album/swipe';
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
const zoom=ref(1),panX=ref(0),panY=ref(0);
const slide=horizontalSwipe(stepPreview);
let start:Touch|undefined,lastTap=0,baseX=0,baseY=0,span=0,scale=1;
function resetPhoto(){zoom.value=1;panX.value=panY.value=lastTap=0;start=undefined;span=0;}
function toggleZoom(){if(zoom.value>1)resetPhoto();else zoom.value=2;}
function gap(a:Touch,b:Touch){return Math.max(1,Math.hypot(a.clientX-b.clientX,a.clientY-b.clientY));}
function clamp(value:number,size:number){
 const bound=(zoom.value-1)*size/2;
 return Math.max(-bound,Math.min(bound,value));
}
const swipe={
 touchstart(e:TouchEvent){
  const [a,b]=Array.from(e.touches);
  slide.touchcancel();
  if(!a)return;
  start=a;baseX=panX.value;baseY=panY.value;scale=zoom.value;
  span=b?gap(a,b):0;
  if(!span&&scale===1)slide.touchstart(e);
 },
 touchmove(e:TouchEvent){
  if(!start)return;
  const [a,b]=Array.from(e.touches);
  const stage=e.currentTarget as HTMLElement;
  if(!a)return;
  if(b&&span)zoom.value=Math.max(1,Math.min(4,scale*gap(a,b)/span));
  if(span||scale>1){
   panX.value=clamp(baseX+(span?0:a.clientX-start.clientX),stage.clientWidth);
   panY.value=clamp(baseY+(span?0:a.clientY-start.clientY),stage.clientHeight);
  }else slide.touchmove(e);
 },
 touchcancel(){start=undefined;slide.touchcancel();},
 touchend(e:TouchEvent){
  const from=start,to=e.changedTouches[0];start=undefined;
  if(!from||!to||span||e.touches.length)return;
  const dx=to.clientX-from.clientX,dy=to.clientY-from.clientY;
  if(Math.hypot(dx,dy)<10){
   if(lastTap&&e.timeStamp-lastTap<300){toggleZoom();lastTap=0;}
   else lastTap=e.timeStamp;
  }else if(scale===1&&dy>90&&dy>2*Math.abs(dx))closePreview();
  else if(scale===1)slide.touchend(e);
 }
};
const direction=ref(1);
function stepPreview(delta:-1|1){
 direction.value=delta;
 if(!canShow.value||!selectedPhoto.value)return;
 const next=props.photos[previewIndex.value+delta];
 if(next)choosePreview(next.id);
}
function handlePreviewKey(event:KeyboardEvent){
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
     <button type="button" class="photo-viewer-control" :aria-label="zoom>1?'还原照片':'放大照片'" @click="toggleZoom">{{zoom>1?'−':'＋'}}</button>
     <button type="button" class="photo-viewer-control photo-viewer-close" aria-label="关闭照片查看器" autofocus @click="closePreview()"><svg viewBox="0 0 24 24" width="22" height="22" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" aria-hidden="true"><path d="m6 6 12 12M18 6 6 18"/></svg></button>
    </div>
    <div :key="selectedPhoto.id" class="photo-viewer-stage" v-on="swipe" :style="{'--offset':direction*28+'px','--image-scale':zoom,'--pan-x':panX+'px','--pan-y':panY+'px'}">
     <img v-if="!previewThumbnailFailed" :src="photoUrl(selectedPhoto.id)+'?thumbnail=true'" :alt="`第 ${previewIndex+1} 张照片`" :aria-hidden="originalReady" class="photo-viewer-thumb" :data-photo-id="selectedPhoto.id" decoding="async" @error="markPreviewThumbnailFailed">
     <img v-if="!isHeic(selectedPhoto)&&!originalFailed" :src="photoUrl(selectedPhoto.id)" :alt="`第 ${previewIndex+1} 张照片`" class="photo-viewer-full" :class="{'is-ready':originalReady}" :aria-hidden="!originalReady" :data-photo-id="selectedPhoto.id" decoding="async" @load="markOriginalReady" @error="markOriginalFailed">
     <p v-if="previewThumbnailFailed&&(originalFailed||isHeic(selectedPhoto))" class="photo-viewer-error" role="status">这张照片暂时无法读取。</p>
    </div>
    <div class="photo-viewer-footer">
     <button type="button" class="photo-viewer-control" aria-label="上一张照片" :aria-disabled="previewIndex<=0" @click="stepPreview(-1)">‹</button>
     <div class="photo-viewer-caption">
      <span v-if="originalFailed&&!previewThumbnailFailed">当前显示预览图</span>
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
.photo-viewer-control[aria-disabled="true"] {opacity:.28;cursor:default}
.photo-viewer-caption {display:flex;align-items:center;flex-wrap:wrap;justify-content:center;gap:5px 14px;font-size:12px;color:#d4e0df;text-align:center}
.photo-viewer-original {color:#ecf2ee!important;text-decoration:underline;text-underline-offset:4px;display:inline-flex;align-items:center;min-height:44px}
.photo-viewer :is(a,button):focus-visible {outline:3px solid #b6dce8;outline-offset:3px}
:global(html:has(.photo-viewer[open])) {overflow:hidden;scrollbar-gutter:stable}
@media(prefers-reduced-motion:no-preference){
 .photo-viewer[open] {animation:photo-viewer-open 240ms cubic-bezier(.2,.8,.2,1) both}
 .photo-viewer-stage {animation:photo-slide 220ms ease-out}
 @keyframes photo-slide {from{opacity:.55;transform:translateX(var(--offset))}}
 .photo-viewer-full {transition:opacity 150ms ease-out}
 @keyframes photo-viewer-open {from{opacity:0;transform:scale(.98)}to{opacity:1;transform:none}}
}
@media(max-width:760px){
 .photo-contact-grid.j-photo-grid {grid-template-columns:repeat(2,minmax(0,1fr));gap:10px}
}
@media(max-width:480px){
 .photo-viewer {width:100vw;height:100dvh;border:0;border-radius:0}
 .photo-viewer-inner {padding:max(12px,env(safe-area-inset-top)) max(13px,env(safe-area-inset-right)) max(12px,env(safe-area-inset-bottom)) max(13px,env(safe-area-inset-left));gap:9px}
 .photo-viewer-heading div {font-size:12px;gap:7px}
 .photo-contact-grid.j-photo-grid figure:only-child .photo-preview-trigger img {aspect-ratio:1.35;max-height:340px}
}
</style>
