<script setup lang="ts">
import {ref} from 'vue';
import {localPhotoUrl} from '../../services/localPhotos';
import type {Photo} from '../../services/api';
defineProps<{photos:Photo[];busy:boolean;readonly?:boolean}>();
const emit=defineEmits<{remove:[photoId:string];unavailable:[]}>();
const failed=ref<string[]>([]);
function onError(id:string){if(!failed.value.includes(id))failed.value.push(id);emit('unavailable');}
const photoUrl=localPhotoUrl;
</script>
<template>
 <section v-if="photos.length" class="j-photos" aria-label="这段经历的照片"><div class="j-section-heading"><h2>记忆里的画面</h2><span class="j-muted">{{photos.length}} 张示例图片</span></div><p v-if="readonly" class="j-muted">恢复这段经历后即可查看照片。</p><div v-else class="j-photo-grid"><figure v-for="(photo,index) in photos" :key="photo.id"><a v-if="!failed.includes(photo.id)" :href="photoUrl(photo.id)" target="_blank" rel="noopener" :aria-label="`在新标签页查看照片 ${index+1}`"><img :src="photoUrl(photo.id)" :alt="photo.id==='demo-sky'?'AI 生成的天空与海，仅用于界面演示':'本地临时选择的图片，未上传'" loading="lazy" decoding="async" @error="onError(photo.id)"></a><p v-else class="j-photo-unavailable">这张照片暂时无法读取，请重新打开这一页。</p><figcaption><span>{{photo.id==='demo-sky'?'AI 生成的示例图片':'本地临时图片 · 未上传'}}</span><button type="button" class="j-text-button j-danger" :disabled="busy" @click="emit('remove',photo.id)">移除示例</button></figcaption></figure></div></section>
</template>
