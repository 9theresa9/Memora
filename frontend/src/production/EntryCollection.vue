<script setup lang="ts">
import type {EntryDetail} from '../services/api';
defineProps<{items:EntryDetail[];trash?:boolean;busy:boolean}>();
const emit=defineEmits<{favorite:[item:EntryDetail];restore:[item:EntryDetail]}>();
const entryLink=(id:string,trash?:boolean)=>`#/entries/${id}${trash?'?trash=true':''}`;
</script>
<template>
 <ol class="j-entry-list">
  <li v-for="item in items" :key="item.entry.id" class="j-entry-item">
   <div class="j-entry-date"><span>{{item.entry.dateLabel}}</span><span v-if="item.entry.highlight" class="j-kept">✧ 珍藏时刻</span></div>
   <article class="j-entry-card">
    <div class="j-entry-kicker"><a v-if="item.entry.stageId" :href="`#/chapters/${item.entry.stageId}`">{{item.entry.stageTitle}}</a><span>{{item.entry.categoryLabel}}</span></div>
    <h2><a :data-album-entry="item.entry.id" :href="entryLink(item.entry.id,trash)">{{item.entry.title}}</a></h2>
    <p class="j-entry-excerpt">{{item.entry.body}}</p>
    <div class="j-entry-actions"><a data-reading-source="read" :data-album-entry="item.entry.id" :href="entryLink(item.entry.id,trash)" class="j-text-link">阅读这一段</a><button v-if="trash" type="button" class="j-text-button" :disabled="busy" @click="emit('restore',item)">恢复经历</button><button v-else type="button" class="j-text-button" :disabled="busy" :aria-pressed="item.entry.highlight" @click="emit('favorite',item)">{{item.entry.highlight?'取消珍藏':'珍藏'}}</button></div>
   </article>
  </li>
 </ol>
</template>
