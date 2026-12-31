<script setup lang="ts">
import {computed,onBeforeUnmount,onMounted,ref} from 'vue';
import {ApiError,api} from '../services/api';
import {groupCards,memoryCard,type AtlasState,type Point} from './atlas';
import {cities,coastline} from './atlasData';
const props=defineProps<{atlas:AtlasState}>();
const emit=defineEmits<{auth:[]}>();
const a=props.atlas,controller=new AbortController(),error=ref(''),loading=ref(false);
const groups=computed(()=>groupCards(a.cards,a.mode));
const labels=computed(()=>[...groups.value.keys()].filter(name=>name.includes(a.filter.trim())));
const markers=computed(()=>{
 const pins:{name:string;point:Point;key:string}[]=[];
 for(const name of labels.value){
  const points=new Map<string,Point>();
  for(const card of groups.value.get(name)!){
   const point=card.point||cities[name.replace(/市$/,'')];
   if(Array.isArray(point))points.set(point.join(','),point);
  }
  points.forEach((point,id)=>pins.push({name,point,key:name+id}));
 }
 return pins;
});
function select(name:string){a.selected=name;a.limit=12;}
async function readMore(){
 if(loading.value||!a.more)return;
 loading.value=true;error.value='';
 try{
  // Bounded reads. Keep only labels and thumbnail IDs between visits.
  const known=new Set(a.cards.map(card=>card.id));
  for(let i=0;i<4&&a.more;i++){
   const page=await api.entries({page:a.page},false,controller.signal);
   if(controller.signal.aborted)return;
   if(page.page!==a.page)throw Error();
   for(const detail of page.items){
    if(!known.has(detail.entry.id)&&!detail.entry.deleted){a.cards.push(memoryCard(detail));known.add(detail.entry.id);}
   }
   a.more=page.hasNext;a.page++;
  }
 }catch(e){
  if(controller.signal.aborted)return;
  error.value='读取中断，已读内容保留。';
  if(e instanceof ApiError&&[401,403].includes(e.status))emit('auth');
 }finally{loading.value=false;}
}
onMounted(()=>{if(!a.page)void readMore();});
onBeforeUnmount(()=>controller.abort());
</script>
<template>
 <section class="atlas" aria-label="记忆索引">
  <p v-if="a.mode==='people'">按正文线索整理。写下「人物：小林、阿夏」可以一起找到他们。</p>
  <template v-else>
   <p>足迹仅在本机匹配。图钉表示近似坐标或城市中心，无法定位的地点仍可从下方选择。</p>
   <svg viewBox="0 0 1440 720" role="img" aria-label="离线足迹图，地点可在下方列表选择">
    <path :d="coastline" fill="currentColor" opacity=".38"/>
    <circle v-for="pin in markers" :key="pin.key" :cx="(pin.point[0]+180)*4" :cy="(90-pin.point[1])*4"
     :class="{chosen:pin.name===a.selected}" :r="pin.name===a.selected?18:12" @click="select(pin.name)"><title>{{pin.name}}</title></circle>
   </svg>
   <small>地图数据 · Natural Earth</small>
  </template>
  <div class="tools">
   <input v-if="groups.size>8" v-model="a.filter" aria-label="筛选名称" placeholder="筛选名称" @input="select('')">
   <span role="status">{{error||(loading?'正在整理…':'已读 '+a.cards.length+' 段经历')}}</span>
   <button v-if="!loading&&a.more" @click="readMore">{{error?'重试读取':'继续查找'}}</button>
  </div>
  <div class="names">
   <button v-for="name in labels" :key="name" :aria-pressed="a.selected===name" @click="select(name)">{{name}} · {{groups.get(name)?.length}}</button>
   <p v-if="!loading&&!labels.length">暂时没找到匹配的线索。</p>
  </div>
  <div v-if="a.selected" :key="a.selected" class="matches">
   <a v-for="card in groups.get(a.selected)?.slice(0,a.limit)" :key="card.id" :href="'#/entries/'+card.id" :data-album-entry="card.id" data-reading-source="atlas">
    <img v-if="card.photo" :src="'/media/'+encodeURIComponent(card.photo)+'?thumbnail=true'" alt="" loading="lazy" @error="($event.target as HTMLImageElement).hidden=true">
    <span>{{card.title}}<small>{{card.date}} · {{card.photoCount}} 张照片 · {{card.notes}} 次感悟</small></span>
   </a>
   <button v-if="(groups.get(a.selected)?.length||0)>a.limit" @click="a.limit+=12">更多经历</button>
  </div>
 </section>
</template>
<style scoped>
.atlas{border-block:1px solid var(--editorial-rule);padding:16px 0;margin:12px 0 24px;line-height:1.7;color:var(--editorial-ink)}
.tools,.names{display:flex;flex-wrap:wrap;gap:8px;align-items:center;margin:8px 0}
.names{max-height:220px;overflow:auto;padding:4px}
.matches{display:grid;grid-template-columns:repeat(auto-fit,minmax(min(260px,100%),1fr));gap:12px}
a{display:flex;align-items:center;gap:12px;padding:8px;border-top:1px solid var(--editorial-rule);font-family:var(--j-serif);color:inherit;text-decoration:none;overflow-wrap:anywhere}
img{width:56px;height:56px;object-fit:cover}
button,input{font:inherit;color:inherit;min-height:44px;padding:6px 12px;background:transparent;border:1px solid var(--editorial-rule);border-radius:12px;cursor:pointer;overflow-wrap:anywhere;max-width:100%}
button[aria-pressed=true]{background:var(--editorial-ink);color:var(--editorial-paper)}
small{display:block;color:var(--editorial-muted);font:14px/1.6 system-ui}
svg{display:block;width:100%;max-width:840px;margin:auto;background:var(--editorial-selection);color:var(--editorial-blue);border-radius:16px}
circle{fill:#b35129;stroke:white;stroke-width:4;cursor:pointer}
.chosen{fill:#163146;stroke:#f4ca74;stroke-width:7}
@media(prefers-reduced-motion:no-preference){
 .matches{animation:unfold .24s ease-out}
 svg{animation:unfold .42s ease-out}
 @keyframes unfold{from{opacity:0;transform:translateY(8px)}}
}
</style>
