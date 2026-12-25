<script setup lang="ts">
import {computed,ref,watch} from 'vue';
import type {EntryDetail} from '../services/api';
import AlbumIcon from './AlbumIcon.vue';
const props=defineProps<{items:EntryDetail[];busy?:boolean;active?:boolean}>();
const emit=defineEmits<{favorite:[EntryDetail]}>();
const selectedId=ref(props.items[0]?.entry.id||'');
const direction=ref<'forward'|'backward'>('forward');
const index=computed(()=>Math.max(0,props.items.findIndex(item=>item.entry.id===selectedId.value)));
const selected=computed(()=>props.items[index.value]);
const latest=computed(()=>selected.value?.reflections.at(-1));
watch(()=>props.items.map(item=>item.entry.id).join('|'),()=>{
 if(!props.items.some(item=>item.entry.id===selectedId.value)){direction.value='forward';selectedId.value=props.items[0]?.entry.id||'';}
});
function turn(next:number){
 if(next<0||next>=props.items.length||next===index.value||props.active===false)return;
 direction.value=next>index.value?'forward':'backward';
 selectedId.value=props.items[next].entry.id;
}
</script>
<template>
 <section v-if="selected" class="timeline-book" aria-label="时间轴书册" :class="{'is-inactive':active===false}">
  <aside class="timeline-book-index">
   <div class="timeline-index-head"><span>这一册</span><h2>时间目录</h2><p>选择日期，翻开那一页。</p></div>
   <ol class="timeline-leaf-list" aria-label="本页时间目录">
    <li v-for="(item,i) in items" :key="item.entry.id"><button type="button" :aria-current="i===index?'true':undefined" :aria-label="`翻到 ${item.entry.dateLabel}，${item.entry.title}`" :disabled="active===false" @click="turn(i)"><span class="timeline-leaf-node" aria-hidden="true"></span><span class="timeline-leaf-caption"><time>{{item.entry.dateLabel}}</time><strong>{{item.entry.title}}</strong></span><span class="timeline-leaf-number" aria-hidden="true">{{String(i+1).padStart(2,'0')}}</span></button></li>
   </ol>
   <span class="timeline-index-foot">{{items.length}} 页记忆</span>
  </aside>
  <div class="timeline-book-leaves">
   <div class="timeline-book-backing" aria-hidden="true"></div>
   <div class="timeline-leaf-window" aria-live="polite">
    <Transition :name="`archive-leaf-${direction}`" mode="out-in">
      <article :key="selected.entry.id" class="timeline-readable-leaf">
        <div class="timeline-leaf-heading"><span>{{selected.entry.dateLabel}}</span><span>{{selected.entry.categoryLabel}}</span></div>
        <h2>{{selected.entry.title}}</h2>
        <p v-if="selected.entry.stageTitle" class="timeline-leaf-stage">{{selected.entry.stageTitle}}</p>
        <p class="timeline-leaf-body">{{selected.entry.body}}</p>
        <blockquote v-if="selected.entry.feelings" class="timeline-leaf-feeling"><span>那时的感受</span><p>{{selected.entry.feelings}}</p></blockquote>
        <section v-if="latest" class="timeline-leaf-reflection"><span>后来，重新读懂</span><p>{{latest.body}}</p></section>
        <div class="timeline-leaf-links">
         <a class="j-text-link" :href="`#/entries/${selected.entry.id}`">读完整这一页 <span aria-hidden="true">↗</span></a>
         <button type="button" class="timeline-leaf-star" :aria-pressed="selected.entry.highlight" :disabled="busy||active===false" :aria-label="selected.entry.highlight?'取消珍藏':'珍藏这一页'" @click="emit('favorite',selected)"><AlbumIcon name="star"/></button>
        </div>
      </article>
    </Transition>
   </div>
   <nav class="timeline-book-controls" aria-label="翻阅本册">
    <button type="button" class="timeline-turn" :disabled="index===0||active===false" @click="turn(index-1)"><span aria-hidden="true">‹</span> 上一页</button>
    <span class="timeline-page-counter" role="status" aria-live="polite"><strong>{{String(index+1).padStart(2,'0')}}</strong><span> / {{String(items.length).padStart(2,'0')}}</span></span>
    <button type="button" class="timeline-turn" :disabled="index===items.length-1||active===false" @click="turn(index+1)">下一页 <span aria-hidden="true">›</span></button>
   </nav>
  </div>
 </section>
</template>
