<script setup lang="ts">
import {ref,onMounted,onBeforeUnmount,watch} from 'vue';
import {schedulePreview} from './previewQueue';
const props=defineProps<{file:File}>();
const canvas=ref<HTMLCanvasElement>();
const ready=ref(false);
let observer:IntersectionObserver|undefined;
onMounted(observe);
watch(()=>props.file,observe);
function observe(){
 ready.value=false;
 observer?.disconnect();
 const file=props.file;
 observer=new IntersectionObserver(entries=>{
  if(!entries.some(entry=>entry.isIntersecting))return;
  observer?.disconnect();
  void schedulePreview(async()=>{
   if(!canvas.value||file!==props.file)return;
   const image=await createImageBitmap(file,{resizeWidth:180,resizeQuality:'low'});
   try{
    const ctx=canvas.value?.getContext('2d');
    if(!ctx||file!==props.file)return;
    const side=Math.min(image.width,image.height);
    ctx.drawImage(image,(image.width-side)/2,(image.height-side)/2,side,side,0,0,160,160);
    ready.value=true;
   }finally{image.close();}
  });
 });
 observer.observe(canvas.value!);
}
onBeforeUnmount(()=>observer?.disconnect());
</script>
<template>
 <figure><canvas ref="canvas" :class="{ready}" width="160" height="160" aria-hidden="true"></canvas>
 <figcaption>{{file.name}}<span v-if="!ready"> · 原图</span></figcaption></figure>
</template>
<style scoped>
figure{margin:0;max-width:96px;font-size:12px}
canvas{display:block;width:80px;height:80px;background:#e4eef4;border:4px solid white;box-shadow:0 2px 6px #2c587f17}
canvas:not(.ready){height:8px}
</style>
