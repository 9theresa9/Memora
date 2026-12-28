<script setup lang="ts">
import {computed,ref,watch} from 'vue';
import type {Review,EntryDetail} from '../services/api';
import AlbumIcon from './AlbumIcon.vue';
import './annualReview.css';

const props=defineProps<{review:Review;entries:EntryDetail[];busy:boolean;active:boolean;hydrating?:boolean}>();
const emit=defineEmits<{favorite:[item:EntryDetail];year:[year:number];unavailable:[]}>();
const years=computed(()=>[...new Set([props.review.year,...props.review.years])].filter(year=>Number.isInteger(year)&&year>=1&&year<=9999).sort((a,b)=>b-a));
const yearIndex=computed(()=>years.value.indexOf(props.review.year));
const photoUrl=(id:string)=>`/media/${encodeURIComponent(id)}?thumbnail=true`;
const failed=ref<string[]>([]);
watch(()=>[props.review.year,props.active],()=>{failed.value=[];});
function belongsToYear(item:EntryDetail){
 const year=String(props.review.year).padStart(4,'0');
 return !!item.entry.occurredOn&&(item.entry.occurredOn===year||item.entry.occurredOn.startsWith(year+'-'));
}
const highlights=computed<EntryDetail[]>(()=>{
 const details=new Map(props.entries.map(item=>[item.entry.id,item]));
 const listed=props.review.entries.filter(entry=>!entry.deleted).map(entry=>{
  const detail=details.get(entry.id);
  return detail?{...detail,entry}:{entry,photos:[],removedPhotos:[],reflections:[]};
 });
 const ids=new Set(listed.map(item=>item.entry.id));
 return [...listed,...props.entries.filter(item=>item.entry.highlight&&!item.entry.deleted&&!ids.has(item.entry.id)&&belongsToYear(item))];
});
const overviewIds=computed(()=>new Set(props.review.entries.map(item=>item.id)));
const otherMemories=computed(()=>{
 const highlighted=new Set(highlights.value.map(item=>item.entry.id));
 return props.entries.filter(item=>!item.entry.deleted&&!highlighted.has(item.entry.id)&&belongsToYear(item));
});
const memoryGroups=computed(()=>[
 {key:'highlights',title:'这一年的珍藏时刻',caption:'那些你曾认真收藏下来的日子。',items:highlights.value},
 {key:'memories',title:'这一年的平凡片刻',caption:'这里呈现了部分经历，还有更多回忆等你翻阅。',items:otherMemories.value}
].filter(group=>group.key==='highlights'||group.items.length));
function changeYear(year:number){
 if(props.active&&Number.isInteger(year)&&years.value.includes(year)&&year!==props.review.year)emit('year',year);
}
function favorite(item:EntryDetail){
 if(props.active&&!props.busy&&!item.entry.deleted)emit('favorite',item);
}
function onPhotoError(id:string){if(props.active&&!failed.value.includes(id)){failed.value.push(id);emit('unavailable');}}
const countTotal=computed(()=>props.review.categoryCounts.reduce((sum,item)=>sum+Math.max(0,item.count),0));
const countWidth=(count:number)=>`${countTotal.value?Math.min(100,Math.max(0,count/countTotal.value*100)):0}%`;
</script>

<template>
 <div class="annual-review" role="region" aria-label="年度回望">
  <header class="annual-year-hero">
   <div class="annual-hero-top">
    <div class="annual-eyebrow"><span class="annual-eyebrow-mark" aria-hidden="true"></span>简章 · 年度回望</div>
    <nav class="annual-year-switch" aria-label="选择回望年份">
     <button type="button" :disabled="!active||yearIndex>=years.length-1" aria-label="更早的年份" @click="changeYear(years[yearIndex+1])">‹</button>
     <label><span class="annual-visually-hidden">回望年份</span><select :value="review.year" :disabled="!active" @change="changeYear(Number(($event.target as HTMLSelectElement).value))"><option v-for="year in years" :key="year" :value="year">{{year}} 年</option></select></label>
     <button type="button" :disabled="!active||yearIndex<=0" aria-label="更新的年份" @click="changeYear(years[yearIndex-1])">›</button>
    </nav>
   </div>
   <h1 class="annual-year-digits" :aria-label="String(review.year)"><span v-for="(digit,i) in String(review.year)" :key="i" aria-hidden="true">{{digit}}</span></h1>
   <div class="annual-hero-caption">
    <h2>这一年，<br>我走到了这里。</h2>
    <p>有些日子平凡，有些日子闪亮。<br>写下来，就是一种留下。</p>
   </div>
   <div class="annual-hero-metrics" aria-label="年度记录概览">
    <div class="annual-metric"><strong>{{review.total}}</strong><span>段经历</span></div>
    <div class="annual-metric"><strong>{{review.highlights}}</strong><span>个珍藏时刻</span></div>
    <div class="annual-metric"><strong>{{review.stageCount}}</strong><span>个人生章节</span></div>
   </div>
  </header>

  <section class="annual-chapter annual-memories" aria-labelledby="annual-memories-title">
   <div class="annual-section-head">
    <div><div class="annual-section-label"><span>01</span> 岁月留下的片刻</div><h2 id="annual-memories-title">有些日子，值得记住</h2><p>珍藏时刻和真实经历，都是留给自己的回忆。</p></div>
    <a class="annual-all-link" :href="`#/entries?year=${review.year}`">查看全部经历 <span aria-hidden="true">↗</span></a>
   </div>
   <div v-for="group in memoryGroups" :key="group.key" class="annual-memory-group">
   <header class="annual-memory-group-heading"><h3>{{group.title}}</h3><p>{{group.caption}}</p></header>
   <ol v-if="group.items.length" class="annual-memory-grid">
    <li v-for="(item,i) in group.items" :key="item.entry.id" class="annual-memory-card" :class="{'has-photo':active&&item.photos.length>0,'is-overview':overviewIds.has(item.entry.id),'is-late-memory':!overviewIds.has(item.entry.id)}">
     <article>
      <a :href="`#/entries/${item.entry.id}`" class="annual-memory-reading">
       <figure v-if="active&&item.photos.length" class="annual-memory-image">
        <img v-if="!failed.includes(item.photos[0].id)" :src="photoUrl(item.photos[0].id)" :alt="`${item.entry.title}的第一张照片`" loading="lazy" decoding="async" fetchpriority="low" @error="onPhotoError(item.photos[0].id)">
        <p v-else class="annual-photo-unavailable">照片暂时无法读取，请打开这一页查看。</p>
        <figcaption>{{item.photos.length}} 张照片</figcaption>
       </figure>
       <figure v-else-if="active&&overviewIds.has(item.entry.id)" class="annual-memory-image annual-memory-plate" aria-hidden="true"><span>记忆手札</span><strong>{{String(i+1).padStart(2,'0')}}</strong><small>{{item.entry.dateLabel}}</small></figure>
       <div class="annual-memory-copy">
        <div class="annual-memory-meta"><time>{{item.entry.dateLabel}}</time><span class="annual-memory-number">{{String(i+1).padStart(2,'0')}}</span></div>
        <h4>{{item.entry.title}}</h4><p>{{item.entry.body}}</p>
        <span class="annual-memory-category">{{item.entry.stageTitle||item.entry.categoryLabel}}</span>
       </div>
      </a>
      <button type="button" class="annual-memory-save" :disabled="busy||!active" :aria-pressed="item.entry.highlight" :aria-label="`${item.entry.highlight?'取消珍藏':'珍藏'}：${item.entry.title}`" @click="favorite(item)"><AlbumIcon name="star"/></button>
     </article>
    </li>
   </ol>
   <div v-else class="annual-empty"><AlbumIcon name="star"/><h3>留给未来的空白页</h3><p>{{review.total?'这一年还没有珍藏时刻。你可以在经历中选择想留住的记忆。':'这一年还没有写下经历。第一段故事，从这里开始。'}}</p><a v-if="!review.total" href="#/write">写下第一段经历 <span aria-hidden="true">↗</span></a><a v-else :href="`#/entries?year=${review.year}`">翻阅这一年的经历 <span aria-hidden="true">↗</span></a></div>
   </div>
   <div v-if="hydrating" class="annual-details-loading" role="status"><span class="archive-button-spinner" aria-hidden="true"></span>正在整理更多经历与照片…</div>
  </section>

  <section class="annual-chapter annual-categories" aria-labelledby="annual-categories-title">
   <div class="annual-section-head"><div><div class="annual-section-label"><span>02</span> 生活的纹理</div><h2 id="annual-categories-title">这一年的生活侧面</h2><p>每一种生活，都是这段时间的一部分。</p></div></div>
   <ul v-if="review.categoryCounts.length" class="annual-category-rhythm">
    <li v-for="(item,i) in review.categoryCounts" :key="item.label" :style="{'--annual-category-accent':String(i%6),'--annual-category-width':countWidth(item.count)}"><span>{{item.label}}</span><div class="annual-category-track" aria-hidden="true"><span></span></div><strong>{{item.count}} <small>段</small></strong></li>
   </ul>
   <p v-else class="annual-no-categories">这一年还没有写下经历。</p>
  </section>

  <footer class="annual-chapter annual-epilogue">
   <span class="annual-section-label">未完待续 · {{review.year}}</span>
   <h2>不必急着给这一年下结论。</h2>
   <p>回忆没有终点，下一页仍在等你。</p>
   <a class="annual-all-link" :href="`#/entries?year=${review.year}`">回到这一年的每一页 <span aria-hidden="true">↗</span></a>
  </footer>
 </div>
</template>
