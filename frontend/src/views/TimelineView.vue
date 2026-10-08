<script setup lang="ts">
import {computed,nextTick} from 'vue';
import {archiveService} from '../services/archive';
import {createReflectionComposer} from '../composables/reflectionComposer';
import type {Archive} from '../services/archive';
import {buildTimeline,formatEntryDate} from '../domain/timeline';
import BookIcon from '../components/BookIcon.vue';
const props=defineProps<{data:Archive}>();
const emit=defineEmits<{updated:[]}>();
const {state:draft,open,cancel,submit}=createReflectionComposer(archiveService);
async function openComposer(id:string){if(open(id)){await nextTick();document.getElementById(`timeline-reflection-${id}`)?.focus();}}
async function addReflection(){if(await submit())emit('updated');}
const groups=computed(()=>buildTimeline(props.data));
const chapterTone=(index:number)=>`chapter-tone-${Math.max(0,index)%3}`;
</script>
<template>
 <div class="inner-page life-timeline-page">
  <header class="page-heading heading-with-action"><div><span class="eyebrow">把走过的日子，连成一条线。</span><h1>人生时间轴</h1><p>沿着时间，读发生的事、当时的感受，和后来才有的理解。</p></div><a class="book-button book-button-ink" href="#/write"><BookIcon name="plus"/>记一段经历</a></header>
  <nav class="timeline-chapter-key" aria-label="时间轴中的人生章节"><a v-for="(chapter,index) in data.chapters" :key="chapter.id" :href="`#/chapters/${chapter.id}`" :class="chapterTone(index)"><span class="chapter-color-mark" aria-hidden="true"></span><span>{{chapter.title}}</span><small>{{chapter.startYear}} — {{chapter.ongoing?'至今':chapter.endYear}}</small></a></nav>
  <p class="timeline-order-note">从早到晚翻阅。日期未详的片段，集中放在对应月份或年份之后；补写感悟不会改变经历的位置。</p>
  <div v-if="!groups.length" class="empty-panel"><h2>时间轴的第一页，等你来写。</h2><p>从一件记得的事开始，日期也可以以后再补。</p><a class="book-text-link" href="#/write">记一段经历</a></div>
  <div v-else class="life-timeline">
   <section v-for="group in groups" :key="group.year??'unknown'" class="timeline-year-group" :aria-labelledby="`year-${group.year??'unknown'}`">
    <header class="timeline-year-heading"><h2 :id="`year-${group.year??'unknown'}`">{{group.year??'还没有日期的记忆'}}</h2><p>{{group.year===null?'不急着把它放进某一年。':`${group.items.length} 段经历`}}</p></header>
    <ol class="timeline-year-list">
     <li v-for="(item,index) in group.items" :key="item.entry.id" class="timeline-row" :class="[index%2?'timeline-right':'timeline-left',chapterTone(item.chapterIndex)]" :data-entry-id="item.entry.id">
      <span class="timeline-node" aria-hidden="true"></span>
      <article class="timeline-story">
       <div class="timeline-story-date"><time :datetime="item.date.precision==='day'?item.entry.date:undefined">{{formatEntryDate(item.entry.date)}}</time><span v-if="item.entry.highlight" class="timeline-kept"><BookIcon name="spark"/><span class="sr-only">珍藏时刻</span></span></div>
       <a v-if="item.chapter" class="timeline-stage-link" :href="`#/chapters/${item.chapter.id}`"><span class="chapter-color-mark" aria-hidden="true"></span>{{item.chapter.title}}</a><span v-else class="timeline-stage-link">暂未归入章节</span>
       <h3><a :href="`#/entries/${item.entry.id}`">{{item.entry.title}}</a></h3>
       <section class="timeline-event-section" :aria-labelledby="`event-label-${item.entry.id}`"><h4 class="timeline-part-label" :id="`event-label-${item.entry.id}`">发生的事</h4><p class="timeline-story-body">{{item.entry.body}}</p></section>
       <section class="timeline-feeling" :aria-labelledby="`feeling-label-${item.entry.id}`"><h4 class="timeline-part-label" :id="`feeling-label-${item.entry.id}`">当时的感受<span v-if="item.entry.mood"> · {{item.entry.mood}}</span></h4><p v-if="item.entry.feelings">{{item.entry.feelings}}</p><p v-else class="timeline-no-feeling">当时的感受，还没有写下。</p></section>
       <a class="timeline-read-link" :href="`#/entries/${item.entry.id}`">阅读全文<BookIcon/></a>
       <section class="timeline-reflections timeline-linked-reflections" :aria-labelledby="`reflection-label-${item.entry.id}`">
        <div class="timeline-reflection-heading"><h4 class="timeline-part-label" :id="`reflection-label-${item.entry.id}`">后来的感悟</h4><span>{{item.reflections.length}} 次回看</span></div>
        <ol v-if="item.reflections.length"><li v-for="reflection in item.reflections" :key="reflection.id"><time :datetime="reflection.createdAt">{{formatEntryDate(reflection.createdAt)}} · 补写</time><p>{{reflection.body}}</p></li></ol>
        <p v-else class="timeline-reflection-empty">有了新的理解，可以回来补一页。</p>
        <form v-if="draft.isOpen&&draft.entryId===item.entry.id" class="timeline-reflection-form" @submit.prevent="addReflection" novalidate :aria-label="`为${item.entry.title}补充感悟`">
         <label :for="`timeline-reflection-${item.entry.id}`">此刻，再看这段经历</label>
         <textarea :id="`timeline-reflection-${item.entry.id}`" v-model="draft.body" rows="4" maxlength="4000" aria-required="true" :aria-invalid="Boolean(draft.error)" :aria-describedby="`reflection-hint-${item.entry.id}`" :disabled="draft.busy" placeholder="现在的你，有了怎样的新理解？"></textarea>
         <p class="field-hint" :id="`reflection-hint-${item.entry.id}`">会关联到这段经历，并标记今天的补写日期。仅本次演示有效，刷新后重置。</p>
         <p v-if="draft.error" class="form-error" role="alert">{{draft.error}}</p>
         <div class="timeline-reflection-actions"><button class="book-button book-button-ink" type="submit" :disabled="draft.busy">{{draft.busy?'加入中…':'加入演示感悟'}}</button><button class="text-button" type="button" :disabled="draft.busy" @click="cancel">取消</button></div>
        </form>
        <button v-else class="timeline-add-reflection text-button" type="button" :aria-label="`为${item.entry.title}补充感悟`" :disabled="draft.busy" @click="openComposer(item.entry.id)"><BookIcon name="plus"/>补充感悟</button>
        <p v-if="draft.noticeEntryId===item.entry.id" class="timeline-reflection-notice" role="status">已关联到这段经历，阅读全文也能看到。</p>
       </section>
      </article>
     </li>
    </ol>
   </section>
   <div class="timeline-closing"><span class="timeline-end" aria-hidden="true"></span><p>还有很多日子，正在成为故事。</p></div>
  </div>
 </div>
</template>
