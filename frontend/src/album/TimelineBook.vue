<script setup lang="ts">
import {computed,nextTick,onMounted,onBeforeUnmount,ref,watch} from 'vue';
import type {EntryDetail,Stage} from '../services/api';
import {createTimelineReader,type ReadDetail} from './timelineReader';
import {horizontalSwipe} from './swipe';
import AlbumIcon from './AlbumIcon.vue';
import './timeline-page-turn.css';

const props=defineProps<{items:EntryDetail[];chapter?:Stage;busy?:boolean;active?:boolean;initialId?:string;initialScroll?:number;loadDetail?:ReadDetail}>();
const emit=defineEmits<{favorite:[EntryDetail];read:[string,MouseEvent];loadError:[unknown]}>();
const coverImage=import.meta.env.BASE_URL+'assets/art-v1/ocean-sm.webp';
const selectedId=ref(props.items.find(item=>item.entry.id===props.initialId)?.entry.id||props.items[0]?.entry.id||'');
const index=computed(()=>Math.max(0,props.items.findIndex(item=>item.entry.id===selectedId.value)));
const reader=props.loadDetail?createTimelineReader(props.loadDetail,reason=>emit('loadError',reason)):null;
const full=(item:EntryDetail)=>reader?.pages.get(item?.entry.id)||item;
const selected=computed(()=>full(props.items[index.value]));
function loadSelected(){
 if(!reader)return;
 if(props.active===false){reader.clear();return;}
 const connection=(navigator as Navigator&{connection?:{saveData?:boolean;effectiveType?:string}}).connection;
 reader.select(props.items,index.value,!connection?.saveData&&!connection?.effectiveType?.includes('2g'));
}
watch(()=>[props.active,selectedId.value,props.items],loadSelected,{flush:'sync'});
let restoring=true;
function restoreParagraph(){
 if(!restoring||!props.initialScroll||selectedId.value!==props.initialId)return;
 if(reader&&!reader.pages.get(selectedId.value))return;
 const page=leafWindow.value?.querySelector<HTMLElement>('.timeline-page-front');
 if(page){page.scrollTop=props.initialScroll;restoring=false;}
}
watch(selectedId,()=>{restoring=false;},{flush:'sync'});
watch(selected,restoreParagraph,{flush:'post'});
type Turn={key:number;direction:'forward'|'backward';from:string;to:string};
// Only IDs are retained during the turn. Both paper faces read the live input records.
const motion=ref<Turn|null>(null);
const bookRoot=ref<HTMLElement|null>(null);
const directory=ref<HTMLOListElement|null>(null);
const bookTop=ref<number|null>(null);
let sizingObserver:ResizeObserver|undefined;

// Sum untransformed offsets so the physical book entrance never changes the
// available reading height. This only runs after layout/viewport changes.
function documentTop(element:HTMLElement){
 let top=0,node:HTMLElement|null=element;
 while(node){top+=node.offsetTop;node=node.offsetParent as HTMLElement|null;}
 return Math.max(0,Math.round(top));
}
// The book's height affects its observed parent. Defer layout writes until
// the next frame, outside the current ResizeObserver delivery cycle.
let sizingFrame:number|undefined;
function queueBookTop(){
 if(sizingFrame!==undefined)return;
 sizingFrame=requestAnimationFrame(()=>{
  sizingFrame=undefined;
  updateBookTop();
 });
}
function updateBookTop(){
 const element=bookRoot.value;
 if(!element||!element.getClientRects().length)return;
 const top=documentTop(element);
 if(bookTop.value!==top)bookTop.value=top;
}
function keepSelectedDateVisible(){
 const list=directory.value,button=list?.querySelector<HTMLElement>('button[aria-current="true"]');
 if(!list||!button)return;
 const rail=list.getBoundingClientRect(),active=button.getBoundingClientRect();
 // Scroll only the local date rail, never the document or reading pane.
 if(active.top<rail.top)list.scrollTop-=rail.top-active.top;
 else if(active.bottom>rail.bottom)list.scrollTop+=active.bottom-rail.bottom;
 if(active.left<rail.left)list.scrollLeft-=rail.left-active.left;
 else if(active.right>rail.right)list.scrollLeft+=active.right-rail.right;
}
onMounted(()=>{
 updateBookTop();
 keepSelectedDateVisible();
 // The first measured book height changes the scroll limit on compact screens.
 loadSelected();
 if(props.initialScroll)void nextTick(restoreParagraph);
 window.addEventListener('resize',queueBookTop,{passive:true});
 if(typeof ResizeObserver!=='undefined'&&bookRoot.value){
  sizingObserver=new ResizeObserver(queueBookTop);
  const parent=bookRoot.value.parentElement;
  if(parent)sizingObserver.observe(parent);
  for(let el=bookRoot.value.previousElementSibling;el;el=el.previousElementSibling)sizingObserver.observe(el);
 }
});
watch(index,keepSelectedDateVisible,{flush:'post'});
const pendingId=ref('');
let turnSerial=0;
let fallBack:ReturnType<typeof setTimeout>|undefined;
const sheets=computed(()=>{
 if(!selected.value||props.active===false)return [];
 const current=motion.value;
 const still=selected.value;
 if(!current)return [{item:still,moving:false,key:0,renderKey:'page-'+still.entry.id}];
 const from=props.items.find(item=>item.entry.id===current.from);
 const to=props.items.find(item=>item.entry.id===current.to);
 if(!from||!to)return [{item:still,moving:false,key:0,renderKey:'page-'+still.entry.id}];
 const forward=current.direction==='forward';
 const reading=full(forward?to:from);
 const moving=full(forward?from:to);
 return [
  {item:reading,moving:false,key:0,renderKey:'page-'+reading.entry.id},
  {item:moving,moving:true,key:current.key,renderKey:'page-'+moving.entry.id}
 ];
});
function finishTurn(key?:number,continueQueue=true){
 if(key!==undefined&&motion.value?.key!==key)return;
 if(fallBack!==undefined){clearTimeout(fallBack);fallBack=undefined;}
 dragging.value=false;
 leafWindow.value?.style?.removeProperty('--turn-offset');
 leafWindow.value?.style?.removeProperty('--turn-duration');
 motion.value=null;
 const pending=pendingId.value;pendingId.value='';
 if(continueQueue&&pending&&props.active!==false){
  const next=props.items.findIndex(item=>item.entry.id===pending);
  if(next>=0&&next!==index.value)turn(next);
 }
}
watch(()=>props.items.map(item=>item.entry.id),()=>{
 pendingId.value='';finishTurn(undefined,false);
 if(!props.items.some(item=>item.entry.id===selectedId.value))selectedId.value=props.items[0]?.entry.id||'';
},{flush:'sync'});
watch(()=>props.active,active=>{if(active===false){pendingId.value='';finishTurn(undefined,false);}},{flush:'sync'});
onBeforeUnmount(()=>{reader?.clear();pendingId.value='';finishTurn(undefined,false);sizingObserver?.disconnect();if(sizingFrame!==undefined)cancelAnimationFrame(sizingFrame);window.removeEventListener('resize',queueBookTop);});

const requestedIndex=computed(()=>pendingId.value?Math.max(0,props.items.findIndex(item=>item.entry.id===pendingId.value)):index.value);
// Scrub the same two paper faces used for button turns. The selected page
// changes only after release, so a cancelled gesture never changes history.
const leafWindow=ref<HTMLElement|null>(null);
const dragging=ref(false);
// The gesture owns only the animation clock. Do not re-render the whole book on every touch.
let dragProgress=0,dragWidth=320;
function drag(distance:number){
 if(props.active===false||window.matchMedia('(prefers-reduced-motion: reduce)').matches)return;
 if(motion.value&&!dragging.value)return;
 const target=props.items[index.value+(distance<0?1:-1)];
 if(!distance||!target){
  if(!dragging.value)return;
  const key=motion.value!.key;
  const animations=bookRoot.value?.querySelector('.is-turning')?.getAnimations?.()||[];
  if(!animations[0]?.effect?.updateTiming){finishTurn(key);return;}
  const animation=animations[0];
  const progress=dragProgress;
  // Run the partial turn back to its origin, including a touch cancellation.
  animation.effect?.updateTiming({delay:0});
  animation.currentTime=progress*440;
  animation.playbackRate=-1;
  animation.play();
  fallBack=setTimeout(()=>finishTurn(key),Math.ceil(progress*440)+40);
  dragging.value=false;
  return;
 }
 const to=target.entry.id;
 if(motion.value?.to!==to)motion.value={from:selected.value.entry.id,to,key:++turnSerial,direction:distance<0?'forward':'backward'};
 if(!dragging.value)dragWidth=Math.max(240,leafWindow.value?.clientWidth||320);
 dragging.value=true;
 dragProgress=Math.min(.92,Math.abs(distance)/dragWidth);
 leafWindow.value?.style.setProperty('--turn-offset',(-440*dragProgress)+'ms');
}
const swipe=horizontalSwipe((delta,speed)=>{
 if(dragging.value){
  const current=motion.value!;
  if(current.to!==props.items[index.value+delta]?.entry.id){finishTurn(current.key);return;}
  selectedId.value=current.to;
  // Adjust both duration and negative delay, preserving the current rotation.
  const duration=Math.round(440-Math.min(1,speed/1.8)*190);
  leafWindow.value?.style.setProperty('--turn-duration',duration+'ms');
  leafWindow.value?.style.setProperty('--turn-offset',(-duration*dragProgress)+'ms');
  dragging.value=false;
  fallBack=setTimeout(()=>finishTurn(current.key),740);
 }else turn(requestedIndex.value+delta);
},drag);
function turn(next:number){
 if(next<0||next>=props.items.length||props.active===false)return;
 const to=props.items[next].entry.id;
 // A rapid tap records the final destination without interrupting the sheet
 // already in flight. Repeated taps can advance to the newest queued page.
 if(motion.value){pendingId.value=to;return;}
 if(next===index.value)return;
 const previous=index.value;
 const from=selected.value.entry.id;
 const key=++turnSerial;
 const reduced=typeof window!=='undefined'&&window.matchMedia('(prefers-reduced-motion: reduce)').matches;
 selectedId.value=to;
 if(reduced)return;
 motion.value={key,direction:next>previous?'forward':'backward',from,to};
 // Animationend removes only the moving paper; this guard handles CSS cancellation.
 fallBack=setTimeout(()=>finishTurn(key),740);
}
function focusTurnedPage(){
 const frame=leafWindow.value;
 if(frame&&props.active!==false&&!motion.value&&document.activeElement===frame)
  frame.querySelector<HTMLElement>('.timeline-page-front')?.focus({preventScroll:true});
}
watch(motion,focusTurnedPage,{flush:'post'});
function keyTurn(event:KeyboardEvent){
 if(event.altKey||event.ctrlKey||event.metaKey||event.shiftKey||event.isComposing||
    props.active===false||window.getSelection()?.toString())return;
 const delta=event.key==='ArrowLeft'?-1:event.key==='ArrowRight'?1:0;
 if(!delta)return;
 event.preventDefault();
 // Keep the focus target mounted until the animation replaces the old paper.
 leafWindow.value?.focus({preventScroll:true});
 turn(requestedIndex.value+delta);
 if(!motion.value)void nextTick(focusTurnedPage);
}
function read(id:string,event:MouseEvent){
 if(event.defaultPrevented)return;
 if(motion.value||props.active===false||selected.value?.entry.id!==id){event.preventDefault();return;}
 if(event.button===0&&!event.metaKey&&!event.ctrlKey&&!event.shiftKey&&!event.altKey)emit('read',id,event);
}
function favorite(item:EntryDetail){
 if(!motion.value&&props.active!==false&&!props.busy&&selected.value?.entry.id===item.entry.id)emit('favorite',item);
}
</script>
<template>
 <section v-if="selected" ref="bookRoot" :style="bookTop===null?undefined:{'--timeline-book-top':bookTop+'px'}" class="timeline-book" aria-label="时间轴书册" :class="{'is-inactive':active===false}">
   <div class="timeline-opening-hinge" aria-hidden="true"><div class="timeline-opening-cover" :style="{backgroundImage: `linear-gradient(145deg,#274d61dc,#16344cef),url(${coverImage})`}"><span>简章</span><i></i><strong>{{chapter?.title||'时间之书'}}</strong><small>每一页，都是走过的日子</small></div><div class="timeline-opening-inside"></div></div>
  <aside class="timeline-book-index">
   <div class="timeline-index-head"><a href="#/" class="archive-page-bookmark timeline-bookmark"><AlbumIcon name="book"/><span>合上书册 · 返回目录</span></a><span>{{chapter?.title||'这一册'}}</span><h2>时间目录</h2><p>选择日期，翻开那一页。</p></div>
   <ol ref="directory" class="timeline-leaf-list" aria-label="本页时间目录">
    <li v-for="(item,i) in items" :key="item.entry.id"><button type="button" :aria-current="i===index?'true':undefined" :aria-label="`翻到 ${item.entry.dateLabel}，${item.entry.title}`" :disabled="active===false" @click="turn(i)"><span class="timeline-leaf-node" aria-hidden="true"></span><span class="timeline-leaf-caption"><time>{{item.entry.dateLabel}}</time><strong>{{item.entry.title}}</strong></span><span class="timeline-leaf-number" aria-hidden="true">{{String(i+1).padStart(2,'0')}}</span></button></li>
   </ol>
   <div class="timeline-index-foot"><span>{{items.length}} 页记忆</span><a v-if="chapter" :href="`#/chapters/${chapter.id}`" class="j-text-link">本章简介与感悟</a></div>
  </aside>
  <div class="timeline-book-leaves" v-on="swipe">

   <div class="timeline-book-backing" aria-hidden="true"></div>
   <div ref="leafWindow" class="timeline-leaf-window" tabindex="-1"
    role="group" aria-label="正文，使用左右方向键翻页" aria-keyshortcuts="ArrowLeft ArrowRight" @keydown.self="keyTurn" :class="{'is-flipping':motion,'is-dragging':dragging}" :aria-busy="!!motion" aria-live="polite">
    <div v-for="leaf in sheets" :key="leaf.renderKey"
      class="timeline-page-sheet"
      :class="leaf.moving&&motion?['is-turning','turn-'+motion.direction]:[]"
      :inert="!!motion||active===false" :aria-hidden="motion?'true':undefined"
      @animationend.self="leaf.moving&&finishTurn(leaf.key)"
      @animationcancel.self="leaf.moving&&finishTurn(leaf.key)">
      <article class="timeline-readable-leaf timeline-page-front" :tabindex="!motion&&active!==false?0:-1" @keydown.self="keyTurn" :aria-label="leaf.item.entry.title">
        <div class="timeline-leaf-heading"><span>{{leaf.item.entry.dateLabel}}</span><span>{{leaf.item.entry.categoryLabel}}</span></div>
        <h2>{{leaf.item.entry.title}}</h2>
        <p v-if="leaf.item.entry.stageTitle" class="timeline-leaf-stage">{{leaf.item.entry.stageTitle}}</p>
        <p class="timeline-leaf-body">{{leaf.item.entry.body}}</p>
        <div v-if="reader&&!reader.pages.get(leaf.item.entry.id)" class="timeline-page-status" role="status">
         <template v-if="reader.pages.has(leaf.item.entry.id)">正文未能完整加载。<button type="button" class="j-text-button" @click="reader.retry(leaf.item)">重试</button></template>
         <template v-else>正在展开全文…</template>
        </div>
        <blockquote v-if="leaf.item.entry.feelings" class="timeline-leaf-feeling"><span>那时的感受</span><p>{{leaf.item.entry.feelings}}</p></blockquote>
        <section v-if="leaf.item.reflections.at(-1)" class="timeline-leaf-reflection"><span>后来，重新读懂</span><p>{{leaf.item.reflections.at(-1)?.body}}</p></section>
        <div class="timeline-leaf-links">
         <a class="j-text-link" :href="`#/entries/${leaf.item.entry.id}`" :data-reading-leaf="leaf.item.entry.id" :aria-disabled="!!motion||active===false" @click="read(leaf.item.entry.id,$event)">读完整这一页 <span aria-hidden="true">↗</span></a>
         <button type="button" class="timeline-leaf-star" :aria-pressed="leaf.item.entry.highlight" :disabled="busy||active===false||!!motion" :aria-label="leaf.item.entry.highlight?'取消珍藏':'珍藏这一页'" @click="favorite(leaf.item)"><AlbumIcon name="star"/></button>
        </div>
      </article>
      <div v-if="leaf.moving" class="timeline-page-back" aria-hidden="true"></div>
    </div>
    <div v-if="motion&&active!==false" :key="motion.key" class="timeline-cast-shadow" :class="'shadow-'+motion.direction" aria-hidden="true"></div>
   </div>
   <nav class="timeline-book-controls" aria-label="翻阅本册">
    <button type="button" class="timeline-turn" :disabled="requestedIndex===0||active===false" @click="turn(requestedIndex-1)"><span aria-hidden="true">‹</span> 上一页</button>
    <span class="timeline-page-counter" role="status" aria-live="polite"><strong>{{String(index+1).padStart(2,'0')}}</strong><span> / {{String(items.length).padStart(2,'0')}}</span></span>
    <button type="button" class="timeline-turn" :disabled="requestedIndex===items.length-1||active===false" @click="turn(requestedIndex+1)">下一页 <span aria-hidden="true">›</span></button>
   </nav>
  </div>
 </section>
</template>
