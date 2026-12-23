<script setup lang="ts">
import {ref} from 'vue';
import type {EntryDetail} from '../services/api';
import AlbumIcon from './AlbumIcon.vue';
const props=defineProps<{items:EntryDetail[];busy:boolean;active:boolean}>();
const emit=defineEmits<{favorite:[item:EntryDetail];unavailable:[]}>();
const failed=ref<string[]>([]);
const photoUrl=(id:string)=>`/media/${encodeURIComponent(id)}?thumbnail=true`;
const entryLink=(item:EntryDetail)=>`#/entries/${item.entry.id}${item.entry.deleted?'?trash=true':''}`;
function onError(id:string){if(!props.active)return;if(!failed.value.includes(id)){failed.value.push(id);emit('unavailable');}}
</script>
<template>
 <ol class="album-grid">
  <li v-for="item in items" :key="item.entry.id" :class="{'album-no-image':!item.photos.length||item.entry.deleted}">
   <article>
    <a :href="entryLink(item)" class="album-grid-reading">
     <figure v-if="active&&item.photos.length&&!item.entry.deleted"><img v-if="!failed.includes(item.photos[0].id)" :src="photoUrl(item.photos[0].id)" :alt="`${item.entry.title}的第一张照片`" loading="lazy" fetchpriority="low" decoding="async" @error="onError(item.photos[0].id)"><p v-else class="j-photo-unavailable">这张照片暂时无法读取，请打开经历核对。</p><figcaption>已保存照片 {{item.photos.length}} 张</figcaption></figure>
     <div class="album-grid-copy"><span class="album-story-date">{{item.entry.dateLabel}}</span><h2>{{item.entry.title}}</h2><p>{{item.entry.body}}</p><span class="album-grid-stage">{{item.entry.stageTitle||item.entry.categoryLabel}}</span></div>
    </a>
    <button v-if="!item.entry.deleted" type="button" class="album-save" :disabled="busy" :aria-pressed="item.entry.highlight" :aria-label="`${item.entry.highlight?'取消珍藏':'珍藏'}：${item.entry.title}`" @click="emit('favorite',item)"><AlbumIcon name="star"/></button>
   </article>
  </li>
 </ol>
</template>
