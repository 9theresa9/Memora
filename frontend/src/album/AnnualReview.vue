<script setup lang="ts">
import {computed,nextTick,onBeforeUnmount,onMounted,ref,watch} from 'vue';
import type {Review,EntryDetail} from '../services/api';
import {horizontalSwipe} from './swipe';
import AlbumIcon from './AlbumIcon.vue';
import './annualReview.css';

const props=defineProps<{review:Review;entries:EntryDetail[];busy:boolean;active:boolean;hydrating?:boolean;restoreId?:string;restorationReady?:boolean}>();
const emit=defineEmits<{favorite:[item:EntryDetail];year:[year:number];unavailable:[];restored:[id:string]}>();
const years=computed(()=>[...new Set([props.review.year,...props.review.years])].filter(year=>Number.isInteger(year)&&year>=1&&year<=9999).sort((a,b)=>b-a));
const yearIndex=computed(()=>years.value.indexOf(props.review.year));
const photoUrl=(id:string)=>`/media/${encodeURIComponent(id)}?thumbnail=true`;
const failed=ref<string[]>([]);
const folio=ref<HTMLElement|null>(null),yearHeading=ref<HTMLElement|null>(null);
let disposed=false;
watch(()=>[props.review.year,props.active],()=>{failed.value=[];});
function belongsToYear(item:EntryDetail){
 const year=String(props.review.year).padStart(4,'0');
 return !!item.entry.occurredOn&&(item.entry.occurredOn===year||item.entry.occurredOn.startsWith(year+'-'));
}
function chronological(items:EntryDetail[]){
 return items.slice().sort((a,b)=>(a.entry.occurredOn||'9999').localeCompare(b.entry.occurredOn||'9999')||a.entry.id.localeCompare(b.entry.id));
}
const highlights=computed<EntryDetail[]>(()=>{
 const details=new Map(props.entries.map(item=>[item.entry.id,item]));
 const listed=props.review.entries.filter(entry=>!entry.deleted).map(entry=>{
  const detail=details.get(entry.id);
  return detail&&!detail.entry.deleted?{...detail,entry}:{entry,photos:[],removedPhotos:[],reflections:[]};
 });
 const ids=new Set(listed.map(item=>item.entry.id));
 return chronological([...listed,...props.entries.filter(item=>item.entry.highlight&&!item.entry.deleted&&!ids.has(item.entry.id)&&belongsToYear(item))]);
});
const overviewIds=computed(()=>new Set(props.review.entries.map(item=>item.id)));
const otherMemories=computed(()=>{
 const highlighted=new Set(highlights.value.map(item=>item.entry.id));
 return chronological(props.entries.filter(item=>!item.entry.deleted&&!highlighted.has(item.entry.id)&&belongsToYear(item)));
});
// The cover looks back from the latest selected moment. The cards start with the earliest.
const coverMemory=computed(()=>highlights.value.filter(item=>overviewIds.value.has(item.entry.id)).at(-1)||highlights.value.at(-1)||otherMemories.value.at(-1));
const coverPhoto=computed(()=>{
 const photo=coverMemory.value?.photos[0];
 return props.active&&photo&&!failed.value.includes(photo.id)?photo:null;
});
const coverExcerpt=computed(()=>{
 const body=coverMemory.value?.entry.body||'';
 // Keep the original words and avoid cutting an emoji surrogate pair.
 return body.length<=160?body:body.slice(0,160).replace(/[\uD800-\uDBFF]$/,'')+'…';
});
const memoryGroups=computed(()=>[
 {key:'highlights',title:'珍藏的那几页',caption:'你亲手珍藏的记录，按发生时间翻阅。',items:highlights.value},
 {key:'memories',title:'日子之间',caption:'那些留下文字和照片的寻常片刻。',items:otherMemories.value}
].filter(group=>group.items.length));
const story=ref<HTMLDialogElement>();
const page=ref(0);
const storyPages=computed(()=>chronological([...highlights.value,...otherMemories.value]));
const memory=computed(()=>storyPages.value[page.value]);
const direction=ref(1);
const reading=ref(false);
const storySwipe=horizontalSwipe(advance);
function openStory(){
 if(!props.active||!storyPages.value.length||!story.value)return;
 page.value=0;direction.value=1;reading.value=true;
 story.value.showModal();
}
function advance(delta:number){
 if(!props.active||!reading.value)return;
 const next=page.value+delta;
 if(next<0||next>=storyPages.value.length)return;
 direction.value=delta;page.value=next;
}
function stopStory(){
 storySwipe.touchcancel();reading.value=false;page.value=0;
}
watch(()=>[props.active,props.review.year],()=>story.value?.close(),{flush:'sync'});
function changeYear(year:number){
 if(props.active&&Number.isInteger(year)&&years.value.includes(year)&&year!==props.review.year)emit('year',year);
}
function favorite(item:EntryDetail){
 if(props.active&&!props.busy&&!item.entry.deleted)emit('favorite',item);
}
function onPhotoError(id:string){if(props.active&&!failed.value.includes(id)){failed.value.push(id);emit('unavailable');}}
function latestReflection(item:EntryDetail){return item.reflections.at(-1)?.body||'';}

// Wait for the year and its asynchronous cards. A removed card can still
// return to its year; a previous account or departed folio cannot regain focus.
function readyToRestore(){return props.active&&props.restorationReady!==false&&!props.hydrating;}
async function restoreCard(){
 const id=props.restoreId,year=props.review.year;
 if(!id||!readyToRestore())return;
 await nextTick();
 if(disposed||id!==props.restoreId||year!==props.review.year||!readyToRestore())return;
 const card=Array.from(folio.value?.querySelectorAll<HTMLElement>('a[data-reading-card]')||[]).find(element=>element.getAttribute('data-reading-card')===id);
 const target=card||yearHeading.value;
 if(!target)return;
 target.scrollIntoView({block:card?'center':'start',behavior:'instant'});
 target.focus({preventScroll:true});
 emit('restored',id);
}
onMounted(restoreCard);
watch(()=>[props.restoreId,props.hydrating,props.active,props.restorationReady,props.review.year],restoreCard,{flush:'post'});
onBeforeUnmount(()=>{disposed=true;});
</script>

<template>
 <div ref="folio" class="annual-review" role="region" aria-label="年度回望">
  <header class="annual-year-hero">
   <div class="annual-folio-cover" :class="{'with-photo':coverPhoto}">
    <div class="annual-hero-caption">
     <nav class="annual-year-switch" aria-label="选择回望年份">
      <button type="button" :disabled="!active||yearIndex>=years.length-1" aria-label="更早的年份" @click="changeYear(years[yearIndex+1])">‹</button>
      <div class="annual-year-choice">
       <h1 ref="yearHeading" tabindex="-1" class="annual-year-digits" :aria-label="String(review.year)"><span v-for="(digit,i) in String(review.year)" :key="i" aria-hidden="true">{{digit}}</span></h1>
       <label><span class="annual-visually-hidden">回望年份</span><select :value="review.year" :disabled="!active" @change="changeYear(Number(($event.target as HTMLSelectElement).value))"><option v-for="year in years" :key="year" :value="year">{{year}} 年</option></select></label>
      </div>
      <button type="button" :disabled="!active||yearIndex<=0" aria-label="更新的年份" @click="changeYear(years[yearIndex-1])">›</button>
     </nav>
     <template v-if="coverMemory">
      <span class="annual-cover-date">{{coverMemory.entry.dateLabel}} · {{coverMemory.entry.stageTitle||coverMemory.entry.categoryLabel}}</span>
      <p class="annual-cover-title">{{coverMemory.entry.title}}</p>
      <p class="annual-cover-excerpt">{{coverExcerpt}}</p>
     </template>
     <template v-else><h2>这一年，留给自己的书页。</h2><p>{{review.total?'继续翻阅你写下的日子。':'第一段经历尚待写下。'}}</p></template>
     <button v-if="storyPages.length" class="j-text-button open-story" type="button" :disabled="!active||hydrating" @click="openStory">逐页回望 · {{storyPages.length}} 段</button>
    </div>
    <img v-if="coverPhoto" class="annual-cover-photo" :src="photoUrl(coverPhoto.id)" alt="" decoding="async" @error="onPhotoError(coverPhoto.id)">
   </div>
  </header>
  <dialog ref="story" class="year-story" aria-label="逐页回望" @keydown.left.prevent="advance(-1)" @keydown.right.prevent="advance(1)" @close="stopStory">
   <header><strong role="status">{{review.year}} · {{page+1}} / {{storyPages.length}}</strong><button class="j-text-button" type="button" @click="story?.close()">合上</button></header>
   <article v-if="active&&reading&&memory" :key="memory.entry.id" v-on="storySwipe"
    :style="{'--story-offset':direction*24+'px'}" tabindex="0" aria-live="polite">
    <img v-if="memory.photos[0]&&!failed.includes(memory.photos[0].id)" :src="photoUrl(memory.photos[0].id)" loading="lazy" alt="这一页的照片" @error="onPhotoError(memory.photos[0].id)">
    <time>{{memory.entry.dateLabel}}</time>
    <h2>{{memory.entry.title}}</h2><p>{{memory.entry.body}}</p>
    <blockquote v-if="memory.entry.feelings"><small>那时的感受</small>{{memory.entry.feelings}}</blockquote>
    <blockquote v-if="latestReflection(memory)"><small>后来写下</small>{{latestReflection(memory)}}</blockquote>
   </article>
   <footer><button type="button" class="j-text-button" :disabled="page===0" @click="advance(-1)">上一篇</button><button type="button" class="j-text-button" :disabled="page>=storyPages.length-1" @click="advance(1)">下一篇</button></footer>
  </dialog>
  <section class="annual-chapter annual-memories" aria-labelledby="annual-memories-title">
   <div class="annual-section-head">
    <div><h2 id="annual-memories-title">翻阅这一年</h2><p>只取自你留下的经历与照片。</p></div>
    <a class="annual-all-link" :href="`#/entries?year=${review.year}`">查看全部经历 <span aria-hidden="true">↗</span></a>
   </div>
   <div v-for="group in memoryGroups" :key="group.key" class="annual-memory-group" :class="'annual-story-'+group.key">
    <header class="annual-memory-group-heading"><h3>{{group.title}}</h3><p>{{group.caption}}</p></header>
    <ol class="annual-memory-grid">
     <li v-for="(item,i) in group.items" :key="item.entry.id" class="annual-memory-card" :class="{'has-photo':active&&item.photos.length>0,'is-overview':overviewIds.has(item.entry.id),'is-late-memory':!overviewIds.has(item.entry.id)}">
      <article>
       <a :href="`#/entries/${item.entry.id}`" :data-reading-card="item.entry.id" class="annual-memory-reading">
        <figure v-if="active&&item.photos.length" class="annual-memory-image" :class="{'has-contact-sheet':item.photos.length>1}">
         <div class="annual-photo-main"><img v-if="!failed.includes(item.photos[0].id)" :src="photoUrl(item.photos[0].id)" :alt="`${item.entry.title}的第一张照片`" loading="lazy" decoding="async" fetchpriority="low" @error="onPhotoError(item.photos[0].id)"><p v-else class="annual-photo-unavailable">照片暂时无法读取，请打开这一页查看。</p></div>
         <div v-if="item.photos.length>1" class="annual-photo-rail">
          <div v-for="photo in item.photos.slice(1,3)" :key="photo.id"><img v-if="!failed.includes(photo.id)" :src="photoUrl(photo.id)" :alt="`${item.entry.title}的其他照片`" loading="lazy" decoding="async" fetchpriority="low" @error="onPhotoError(photo.id)"><span v-else>照片暂不可用</span></div>
         </div>
         <figcaption>{{item.photos.length}} 张照片</figcaption>
        </figure>
        <figure v-else-if="active&&overviewIds.has(item.entry.id)" class="annual-memory-image annual-memory-plate" aria-hidden="true"><span>记忆手札</span><strong>{{String(i+1).padStart(2,'0')}}</strong><small>{{item.entry.dateLabel}}</small></figure>
        <div class="annual-memory-copy">
         <div class="annual-memory-meta"><time>{{item.entry.dateLabel}}</time><span v-if="item.entry.highlight" class="annual-memory-seal">珍藏</span></div>
         <h4>{{item.entry.title}}</h4><p class="annual-story-excerpt">{{item.entry.body}}</p>
         <blockquote v-if="item.entry.feelings" class="annual-story-note"><span>当时的感受</span><p>{{item.entry.feelings}}</p></blockquote>
         <blockquote v-else-if="latestReflection(item)" class="annual-story-note"><span>后来写下</span><p>{{latestReflection(item)}}</p></blockquote>
         <div class="annual-memory-footer"><span class="annual-memory-category">{{item.entry.stageTitle||item.entry.categoryLabel}}</span><span class="annual-read-mark">读这一页 <b aria-hidden="true">↗</b></span></div>
        </div>
       </a>
       <button type="button" class="annual-memory-save" :disabled="busy||!active" :aria-pressed="item.entry.highlight" :aria-label="`${item.entry.highlight?'取消珍藏':'珍藏'}：${item.entry.title}`" @click="favorite(item)"><AlbumIcon name="star"/></button>
      </article>
     </li>
    </ol>
   </div>
   <div v-if="!review.total" class="annual-empty"><AlbumIcon name="book"/><h3>留给未来的空白页</h3><p>这一年还没有写下经历。</p><a href="#/write">写下第一段经历 <span aria-hidden="true">↗</span></a></div>
   <div v-else-if="!hydrating&&!memoryGroups.length" class="annual-empty"><AlbumIcon name="book"/><p>暂未读取到这一年的经历。</p><a :href="`#/entries?year=${review.year}`">翻阅这一年的经历 <span aria-hidden="true">↗</span></a></div>
   <div v-if="hydrating" class="annual-details-loading" role="status"><span class="archive-button-spinner" aria-hidden="true"></span>正在整理更多经历与照片…</div>
  </section>

  <footer class="annual-chapter annual-epilogue">
   <details v-if="review.total" class="annual-index">
    <summary>收录索引</summary>
    <p class="annual-cover-colophon"><span>{{review.total}} 段经历</span><span>{{review.highlights}} 个珍藏时刻</span><span>{{review.stageCount}} 个人生章节</span></p>
    <div v-if="review.categoryCounts.length" class="annual-index-note">
     <ul><li v-for="item in review.categoryCounts" :key="item.label">{{item.label}} <span>{{item.count}}</span></li></ul>
    </div>
   </details>
   <span class="annual-section-label">{{review.year}} · 年度回望</span>
   <a class="annual-all-link" :href="`#/entries?year=${review.year}`">翻阅这一年的每一页 <span aria-hidden="true">↗</span></a>
   <p class="annual-end-mark" aria-hidden="true">— 简章 —</p>
  </footer>
 </div>
</template>
