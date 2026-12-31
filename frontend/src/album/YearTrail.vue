<script setup lang="ts">
import {onBeforeUnmount,ref} from 'vue';
import {api,ApiError,type Stage} from '../services/api';
import {routeHash} from '../production/state';
defineProps<{stages:Stage[];year?:number}>();
const emit=defineEmits<{auth:[];period:[label:string]}>();
const years=ref<number[]>(),loading=ref(false),error=ref(false);
const controller=new AbortController();
onBeforeUnmount(()=>controller.abort());
async function load(){
 if(loading.value||years.value)return;
 loading.value=true;error.value=false;
 try{
  const review=await api.review(undefined,false,controller.signal);
  years.value=review.years.filter(y=>y!==review.year||review.total>0).sort((a,b)=>b-a);
 }catch(e){
  if(controller.signal.aborted)return;
  if(e instanceof ApiError&&[401,403].includes(e.status))emit('auth');
  else error.value=true;
 }finally{loading.value=false;}
}
function gap(high:number,low:number){
 return high-low===2?String(high-1):[low+1,high-1].join(' – ');
}
</script>
<template>
 <section class="trail" aria-label="人生阶段与年份">
  <a v-for="stage in stages" :key="stage.id" :href="routeHash('timeline',{stageId:stage.id})">{{stage.title}}</a>
  <button v-if="!years" class="j-text-button" :disabled="loading" @click="load">{{loading?'正在翻阅…':error?'重试读取年份':'看看哪些年份还没写'}}</button>
  <template v-else>
   <small>全部章节 · 只列出已注明年份的经历和中间的空白年份</small>
   <template v-for="(y,i) in years" :key="y">
    <a v-if="i&&years[i-1]-y>1" class="gap" href="#/recall" @click="emit('period',gap(years[i-1],y))">补记 {{gap(years[i-1],y)}}</a>
    <a :href="routeHash('timeline',{year:y})" :aria-current="year===y?'date':undefined">{{y}} 年</a>
   </template>
   <a v-if="!years.length" class="gap" href="#/recall">还没有标明年份的经历，去补记</a>
  </template>
 </section>
</template>
<style scoped>
.trail{display:flex;align-items:center;gap:4px 12px;flex-wrap:wrap;margin:12px 0;max-height:32dvh;overflow:auto}
.trail a,.trail button{display:inline-flex;align-items:center;min-height:44px;color:var(--j-ink,#1d4656);overflow-wrap:anywhere}
.trail a{padding-inline:8px;text-decoration:underline;text-underline-offset:5px}
.trail .gap{color:#85502a;text-decoration-style:dotted}
.trail small{width:100%}
.trail [aria-current]{font-weight:700}
@media(prefers-reduced-motion:no-preference){.trail a{animation:rise .24s ease-out}@keyframes rise{from{opacity:.35;transform:translateY(6px)}}}
</style>
