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
 <ol class="album-grid album-contact-sheet">
  <li v-for="item in items" :key="item.entry.id" :class="{'album-no-image':!item.photos.length||item.entry.deleted}">
   <article>
    <a :href="entryLink(item)" :data-album-entry="item.entry.id" class="album-grid-reading">
     <figure v-if="active&&item.photos.length&&!item.entry.deleted"><img v-if="!failed.includes(item.photos[0].id)" :src="photoUrl(item.photos[0].id)" :alt="`${item.entry.title}的第一张照片`" loading="lazy" fetchpriority="low" decoding="async" @error="onError(item.photos[0].id)"><p v-else class="j-photo-unavailable">这张照片暂时无法读取，请打开经历核对。</p><figcaption>已保存照片 {{item.photos.length}} 张</figcaption></figure>
     <div class="album-grid-copy"><span class="album-story-date">{{item.entry.dateLabel}}</span><h2>{{item.entry.title}}</h2><p>{{item.entry.body}}</p><span class="album-grid-stage">{{item.entry.stageTitle||item.entry.categoryLabel}}</span></div>
    </a>
    <button v-if="!item.entry.deleted" type="button" class="album-save" :disabled="busy" :aria-pressed="item.entry.highlight" :aria-label="`${item.entry.highlight?'取消珍藏':'珍藏'}：${item.entry.title}`" @click="emit('favorite',item)"><AlbumIcon name="star"/></button>
   </article>
  </li>
 </ol>
</template>

<style scoped>
/* A chronological contact sheet: aligned photographs, small paper labels and
   full-width text for memories without a photograph. No staggered grid rows. */
.album-grid.album-contact-sheet {
 display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:18px;
 align-items:stretch;
}
.album-contact-sheet>li:nth-child(n) {margin-top:0;min-width:0;display:flex}
.album-contact-sheet article {
 width:100%;min-width:0;display:flex;overflow:hidden;
 border-radius:15px;box-shadow:0 5px 18px #324d5e0b;
}
.album-contact-sheet .album-grid-reading {
 min-width:0;width:100%;display:grid;grid-template-columns:minmax(0,.86fr) minmax(0,1.14fr);
 align-items:stretch;
}
.album-contact-sheet figure {
 position:relative;margin:8px 0 8px 8px;border-radius:9px;min-height:170px;
 background:#e5e9e7;overflow:hidden;
}
.album-contact-sheet>li:nth-child(n) figure img {
 position:absolute;inset:0;width:100%;height:100%;aspect-ratio:auto;object-fit:cover;
}
.album-contact-sheet figure .j-photo-unavailable {
 position:relative;min-height:100%;height:100%;padding:12px;text-align:center;
 font-size:.75rem;line-height:1.6;
}
.album-contact-sheet .album-grid-copy {
 min-width:0;display:flex;flex-direction:column;padding:20px 19px 14px;
}
.album-contact-sheet h2 {font-size:clamp(1.1rem,1.55vw,1.4rem);line-height:1.48;margin:6px 0 8px;padding:0}
.album-contact-sheet .album-grid-copy>p {
 font-size:.84rem;line-height:1.8;-webkit-line-clamp:3;
}
.album-contact-sheet .album-grid-stage {
 margin-top:auto;padding-top:12px;padding-right:46px;border-color:#dedbd2;
 overflow-wrap:anywhere;min-height:42px;display:flex;align-items:flex-start;
}
.album-contact-sheet .album-grid-copy>p+.album-grid-stage {margin-top:auto}
.album-contact-sheet .album-save {right:9px;bottom:8px;box-shadow:none;border-radius:10px}
.album-contact-sheet .album-no-image .album-grid-reading,
.album-contact-sheet .album-grid-reading:not(:has(figure)) {display:flex}
.album-contact-sheet .album-no-image .album-grid-copy,
.album-contact-sheet .album-grid-reading:not(:has(figure)) .album-grid-copy {
 min-height:202px;width:100%;padding:20px 22px 14px;
}
.album-contact-sheet .album-no-image .album-grid-copy>p {-webkit-line-clamp:5}
.album-contact-sheet .album-grid-copy>p {margin-bottom:12px}
@media(max-width:920px) {
 .album-grid.album-contact-sheet {grid-template-columns:1fr}
 .album-contact-sheet .album-grid-reading {grid-template-columns:minmax(0,.72fr) minmax(0,1.28fr)}
 .album-contact-sheet figure {min-height:168px}
}
@media(max-width:540px) {
 .album-contact-sheet .album-grid-reading {display:flex;flex-direction:column}
 .album-contact-sheet figure {margin:8px 8px 0;min-height:0;aspect-ratio:1.65}
 .album-contact-sheet .album-grid-copy {padding:16px 17px 13px}
 .album-contact-sheet .album-no-image .album-grid-copy,
 .album-contact-sheet .album-grid-reading:not(:has(figure)) .album-grid-copy {min-height:0;padding:17px 19px 13px}
 .album-contact-sheet h2 {font-size:1.2rem}
}
</style>
