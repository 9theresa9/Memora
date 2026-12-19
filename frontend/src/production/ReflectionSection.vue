<script setup lang="ts">
import type {Reflection} from '../services/api';
import type {ReflectionDraft} from './state';
defineProps<{reflections:Reflection[];targetId:string;targetKind:'entry'|'chapter';title:string;draft:ReflectionDraft|null;busy:boolean;compact?:boolean;readonly?:boolean;demo?:boolean}>();
const emit=defineEmits<{open:[kind:'entry'|'chapter',id:string,title:string];save:[];cancel:[]}>();
</script>
<template>
 <section class="j-reflections" :class="{'j-reflections-compact':compact}" :aria-label="`关于${title}的后来感悟`">
  <div class="j-section-heading"><h2 v-if="!compact">后来，再读这一页</h2><h4 v-else>后来写下的感悟</h4><span class="j-muted">{{reflections.length}} 则</span></div>
  <p v-if="!compact" class="j-muted j-reflection-intro">保留当时的自己，也给今天的想法留一个位置。感悟只会追加，不改写过去。</p>
  <ol v-if="reflections.length" class="j-reflection-list"><li v-for="item in reflections" :key="item.id"><time>{{item.createdAt}}</time><p>{{item.body}}</p></li></ol>
  <p v-else class="j-muted j-reflection-empty">{{readonly?'还没有感悟。':'还没有后来的感悟，想起时再写。'}}</p>
  <form v-if="draft?.id===targetId&&draft.kind===targetKind&&!readonly" class="j-reflection-form" @submit.prevent="emit('save')">
   <label :for="`reflection-${targetId}`">关于「{{title}}」，今天又想到了什么？</label>
   <textarea :id="`reflection-${targetId}`" v-model="draft.body" rows="4" maxlength="50000" required :disabled="busy||draft.attempt?.uncertain" placeholder="后来回想，我开始明白……"></textarea>
   <p v-if="draft.attempt?.uncertain" class="j-outcome-unknown" role="status">上次提交的结果尚未确认，它可能已经保存。文字已暂时锁定，请按原内容重试确认；离开或刷新会丢失重试信息。</p>
   <p v-if="demo" class="j-hint">本次演示将追加到这{{targetKind==='chapter'?'一章':'段经历'}}。仅留在当前页面内存，刷新后重置。</p>
   <p v-else class="j-hint">保存后将追加到这{{targetKind==='chapter'?'一章':'段经历'}}。未保存的文字只留在当前页面。</p>
   <div class="j-actions"><button type="submit" class="j-button j-button-ink" :disabled="busy||(!draft.attempt&&!draft.body.trim())">{{busy?'保存中…':draft.attempt?.uncertain?'确认上次追加结果':'留下这则感悟'}}</button><button type="button" class="j-text-button" :disabled="busy" @click="emit('cancel')">取消</button></div>
  </form>
  <button v-else-if="!readonly" type="button" class="j-text-button" :disabled="busy" @click="emit('open',targetKind,targetId,title)">＋ 补写一则感悟</button>
 </section>
</template>
