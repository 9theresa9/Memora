<script setup lang="ts">
import {formatEntryDate} from '../domain/timeline';
import type {Entry,Chapter} from '../services/archive';
import BookIcon from './BookIcon.vue';
defineProps<{entries:Entry[];chapters:Chapter[]}>();
</script>
<template><div v-if="entries.length" class="entry-list"><article v-for="entry in entries" :key="entry.id" class="entry-card"><div class="entry-date"><time>{{formatEntryDate(entry.date)}}</time><span v-if="entry.highlight" class="highlight-label"><BookIcon name="spark"/>珍藏</span></div><a class="entry-content" :href="`#/entries/${entry.id}`"><p class="entry-kicker">{{entry.category}}<span>{{chapters.find(c=>c.id===entry.chapterId)?.title}}</span></p><h3>{{entry.title}}</h3><p class="entry-excerpt">{{entry.body}}</p><span class="entry-read">读这一段 <BookIcon/></span></a></article></div><div v-else class="empty-panel"><h3>这里还没有片段。</h3><p>可以调整筛选，或试写一段示例经历。</p><a class="book-text-link" href="#/write">记一段经历</a></div></template>
