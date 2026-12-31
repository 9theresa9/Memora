<script setup lang="ts">
import type {Home,Stage} from '../services/api';
import {stageYears,reflectionTargetHash,routeHash} from '../production/state';
import AlbumIcon from './AlbumIcon.vue';
defineProps<{home:Home;cover:Stage|null|undefined;image?:string;lastRead?:{id:string;title:string}|null}>();
const emit=defineEmits<{cover:[name:string]}>();
const covers=[['ocean','远帆'],['train','列车'],['desk','书桌']];
const chapterHash=(id:string)=>routeHash('timeline',{stageId:id});
const base=import.meta.env.BASE_URL;
</script>
<template>
 <section class="album-home archive-home">
  <h1 class="archive-sr-title">我的人生书册</h1>
  <div class="archive-home-book">
   <section class="album-chapter-section archive-contents-page"><div class="archive-contents-heading"><span>目录</span><a href="#/chapters/new" class="j-text-link" aria-label="开启新章节">＋ 新章</a></div>
    <ol v-if="home.stages.length" class="album-chapter-index"><li v-for="(item,index) in home.stages" :key="item.id"><a :href="chapterHash(item.id)" :aria-current="cover?.id===item.id?'true':undefined"><span class="album-chapter-spine">{{String(index+1).padStart(2,'0')}}</span><div class="album-chapter-info"><span>{{stageYears(item)}}</span><h3>{{item.title}}</h3><p>{{item.summary||'还没有写下这一章的简介。'}}</p><p class="album-chapter-counts">{{item.experienceCount}} 段经历 / {{item.reflectionCount}} 则感悟</p></div><span class="archive-chapter-arrow" aria-hidden="true">›</span></a></li></ol>
    <div v-else class="archive-contents-empty"><p>还没有章节。可以先写经历，等想好名字时再归入章节。</p><a href="#/chapters/new" class="j-text-link">开启第一章</a></div>
    <section class="archive-appendix" aria-label="书册附页">
     <h3>附册</h3>
     <a href="#/entries"><AlbumIcon name="photo"/><span><strong>经历与相册</strong><small>把散落的时光收入影集</small></span><span class="archive-chapter-arrow" aria-hidden="true">›</span></a>
     <a href="#/review"><AlbumIcon name="calendar"/><span><strong>年度回望</strong><small>回头看看这一年走过的路</small></span><span class="archive-chapter-arrow" aria-hidden="true">›</span></a>
    </section>
    <div class="archive-contents-footer"><span>慢慢写，不必急。</span><a href="#/write" class="j-text-link">＋ 写一页</a></div>
   </section>
   <section class="album-cover archive-contents-cover" :aria-label="cover?'人生章节封面':'开始你的人生档案'">
    <img :src="image||base+'assets/art-v1/ocean-sm.webp'" alt="" fetchpriority="high" width="1672" height="941">
    <div class="album-cover-content"><span class="album-cover-date">{{cover?stageYears(cover):'给日子留一页'}} <span v-if="cover?.ongoing">正在经历</span></span><h2>{{cover?.title||'你的人生，未完待续。'}}</h2><p>{{cover?.summary||'把值得记得的日子，慢慢收成一本书。'}}</p><a :href="cover?chapterHash(cover.id):'#/chapters/new'" class="album-cover-open"><AlbumIcon name="book"/>{{cover?'翻开这一章':'开启第一章'}}</a></div>
    <span class="album-image-note">AI 生成装饰封面</span>
   </section>
  </div>
  <div class="home-ribbons">
   <a data-reading-source="continue" v-if="lastRead" :href="'#/entries/'+lastRead.id"><small>继续阅读</small>{{lastRead.title}}</a>
   <a data-reading-source="anniversary" v-for="item in home.anniversaries" :key="item.id" :href="'#/entries/'+item.id"><small>往年今日 · {{item.date?.slice(0,4)}}</small>{{item.title}}</a>
   <div role="group" aria-label="本次登录的书册封面"><small>本次封面</small><button v-for="[key,name] in covers" :key="key" type="button" :aria-pressed="image?.includes('/'+key)" @click="emit('cover',key)">{{name}}</button></div>
  </div>
  <section class="album-recent archive-home-notes"><div class="album-section-heading"><div><p>本页最近写下的 {{home.recentEntries.length}} 段</p><h2>最近的书页</h2></div></div>
   <div v-if="home.recentEntries.length" class="album-story-spread album-summary-spread"><article v-for="item in home.recentEntries" :key="item.id" class="album-story"><a data-reading-source="recent" :href="`#/entries/${item.id}`"><div class="album-story-copy"><span class="album-story-date">{{item.dateLabel}} <span>{{item.categoryLabel}}</span></span><h3>{{item.title}}</h3><p>{{item.body}}</p><span class="album-story-link">阅读这一段</span></div></a></article></div>
   <div v-else class="j-empty"><h3>从一个记得的场景开始。</h3><p>不必按时间写，也不必一次写完。</p><a href="#/write" class="j-button j-button-light">记下第一段经历</a></div>
  </section>
  <section v-if="home.latestReflection" class="archive-home-reflection"><span>后来，再读这一页</span><blockquote>{{home.latestReflection.body}}</blockquote><a data-reading-source="reflection" :href="reflectionTargetHash(home.latestReflection.targetPath)">{{home.latestReflection.targetTitle}} · 重读</a></section>
  <section class="archive-colophon" aria-label="书末整理">
   <details><summary><span><small>书末</small><strong>整理档案</strong></span><AlbumIcon name="more"/></summary>
    <div class="archive-colophon-index"><a href="#/fragments">片段箱</a><a href="#/topics">人生专题</a><a href="#/compare">当时与现在</a><a href="#/settings">整理与备份</a></div>
   </details>
  </section>
 </section>
</template>
