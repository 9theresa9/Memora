<script setup lang="ts">
import type {EntryDetail} from '../services/api';
import type {ReflectionDraft} from './state';
import ReflectionSection from './ReflectionSection.vue';
defineProps<{items:EntryDetail[];timeline?:boolean;trash?:boolean;busy:boolean;reflection:ReflectionDraft|null}>();
const emit=defineEmits<{reflect:[kind:'entry'|'chapter',id:string,title:string];saveReflection:[];cancelReflection:[];favorite:[item:EntryDetail];restore:[item:EntryDetail]}>();
const entryLink=(id:string,trash?:boolean)=>`#/entries/${id}${trash?'?trash=true':''}`;
</script>
<template>
 <ol class="j-entry-list" :class="{'j-timeline':timeline}">
  <li v-for="item in items" :key="item.entry.id" class="j-entry-item">
   <div class="j-entry-date"><span>{{item.entry.dateLabel}}</span><span v-if="item.entry.highlight" class="j-kept">✧ 珍藏时刻</span></div>
   <article class="j-entry-card">
    <div class="j-entry-kicker"><a v-if="item.entry.stageId" :href="`#/chapters/${item.entry.stageId}`">{{item.entry.stageTitle}}</a><span>{{item.entry.categoryLabel}}</span></div>
    <h2><a :data-album-entry="item.entry.id" :href="entryLink(item.entry.id,trash)">{{item.entry.title}}</a></h2>
    <template v-if="timeline"><h3 class="j-part-label">这段经历</h3><p class="j-entry-excerpt">{{item.entry.body}}</p><div class="j-then-feeling"><h3 class="j-part-label">当时的感受</h3><p>{{item.entry.feelings||'当时没有留下感受。'}}</p></div></template>
    <p v-else class="j-entry-excerpt">{{item.entry.body}}</p>
    <div class="j-entry-actions"><a data-reading-source="read" :data-album-entry="item.entry.id" :href="entryLink(item.entry.id,trash)" class="j-text-link">阅读这一段</a><button v-if="trash" type="button" class="j-text-button" :disabled="busy" @click="emit('restore',item)">恢复经历</button><button v-else type="button" class="j-text-button" :disabled="busy" :aria-pressed="item.entry.highlight" @click="emit('favorite',item)">{{item.entry.highlight?'取消珍藏':'珍藏'}}</button></div>
    <ReflectionSection v-if="timeline" :reflections="item.reflections" :target-id="item.entry.id" target-kind="entry" :title="item.entry.title" :draft="reflection" :busy="busy" compact @open="(kind,id,title)=>emit('reflect',kind,id,title)" @save="emit('saveReflection')" @cancel="emit('cancelReflection')"/>
   </article>
  </li>
 </ol>
</template>
