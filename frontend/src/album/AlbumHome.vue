<script setup lang="ts">
import type {Home,Stage} from '../services/api';
import {stageYears,reflectionTargetHash} from '../production/state';
import AlbumIcon from './AlbumIcon.vue';
defineProps<{home:Home;cover:Stage|null|undefined}>();
const base=import.meta.env.BASE_URL;
</script>
<template>
 <section class="album-home">
  <div class="album-heading"><div><p>一页经历，一页此刻的自己</p><h1>我的人生档案</h1></div><a href="#/entries" class="album-search" aria-label="搜索记忆"><AlbumIcon name="search"/><span>找一段记忆</span></a></div>
  <section class="album-cover" :aria-label="cover?'人生章节封面':'开始你的人生档案'">
   <img :src="base+'album-ocean.jpg'" alt="AI 生成的蓝色海面与远帆，装饰封面" fetchpriority="high" width="1672" height="941">
   <div class="album-cover-content"><span class="album-cover-date">{{cover?stageYears(cover):'给日子留一页'}} <span v-if="cover?.ongoing">正在经历</span></span><h2>{{cover?.title||'你的人生，未完待续。'}}</h2><p>{{cover?.summary||'把值得记得的日子，慢慢收成一本书。'}}</p><a :href="cover?`#/chapters/${cover.id}`:'#/chapters/new'" class="album-cover-open"><AlbumIcon name="book"/>{{cover?'翻开这一章':'开启第一章'}}</a></div>
   <span class="album-image-note">AI 生成装饰封面</span>
  </section>
  <nav class="album-home-shortcuts" aria-label="开始记录"><a href="#/write"><AlbumIcon name="write"/><span>写一段经历</span></a><a href="#/fragments"><AlbumIcon name="plus"/><span>留一个片段</span></a><a href="#/entries?highlight=true"><AlbumIcon name="star"/><span>翻看珍藏</span></a></nav>
  <section class="album-chapter-section"><div class="album-section-label"><h2>一路走过</h2><p>人生的不同章节</p><a href="#/chapters/new" class="j-text-link">开启新章节</a></div><ol v-if="home.stages.length" class="album-chapter-index"><li v-for="(item,index) in home.stages" :key="item.id"><a :href="`#/chapters/${item.id}`"><span class="album-chapter-spine">{{String(index+1).padStart(2,'0')}}</span><div class="album-chapter-thumb" aria-hidden="true"><AlbumIcon name="book"/></div><div class="album-chapter-info"><span>{{stageYears(item)}}</span><h3>{{item.title}}</h3><p>{{item.summary||'还没有写下这一章的简介。'}}</p><p class="album-chapter-counts">{{item.experienceCount}} 段经历 / {{item.reflectionCount}} 则感悟</p></div><span class="album-chapter-state">{{item.ongoing?'进行中':'翻阅'}}</span></a></li></ol><p v-else class="j-empty-inline">还没有章节。可以先写经历，等想好名字时再归入章节。</p></section>
  <section class="album-recent"><div class="album-section-heading"><div><p>本页最近写下的 {{home.recentEntries.length}} 段</p><h2>记得这些日子</h2></div><a href="#/entries" class="j-text-link">全部经历</a></div><div v-if="home.recentEntries.length" class="album-story-spread album-summary-spread"><article v-for="(item,index) in home.recentEntries" :key="item.id" :class="['album-story',{'album-story-featured':index===0}]"><a :href="`#/entries/${item.id}`"><div class="album-story-copy"><span class="album-story-date">{{item.dateLabel}} <span>{{item.categoryLabel}}</span></span><h3>{{item.title}}</h3><p>{{item.body}}</p><span class="album-story-link">阅读这一段</span></div></a></article></div><div v-else class="j-empty"><h3>从一个记得的场景开始。</h3><p>不必按时间写，也不必一次写完。</p><a href="#/write" class="j-button j-button-light">记下第一段经历</a></div></section>
  <section v-if="home.latestReflection" class="album-reflection-note"><div><AlbumIcon name="book"/><span>后来，再读这一页</span></div><blockquote>{{home.latestReflection.body}}</blockquote><a :href="reflectionTargetHash(home.latestReflection.targetPath)"><span>{{home.latestReflection.targetTitle}}</span><time>{{home.latestReflection.createdAt}}</time><span>重读</span></a></section>
 </section>
</template>
