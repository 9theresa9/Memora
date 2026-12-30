import {horizontalSwipe} from '../src/album/swipe.ts';
import test from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
const collection=readFileSync(new URL('../src/album/AlbumCollection.vue',import.meta.url),'utf8');
const gallery=readFileSync(new URL('../src/production/PhotoGallery.vue',import.meta.url),'utf8');
test('collection uses aligned, compact chronological contact sheets without stagger offsets',()=>{
 assert.match(collection,/album-contact-sheet/);
 assert.match(collection,/v-for="item in items"/);
 assert.match(collection,/margin-top:0/);
 assert.match(collection,/grid-template-columns:repeat\(2,minmax\(0,1fr\)\)/);
 assert.match(collection,/grid-template-columns:1fr/);
});
test('detail previews use a local modal with keyboard and privacy boundaries',()=>{
 assert.match(gallery,/<button[^>]*class="photo-preview-trigger"/);
 assert.match(gallery,/<dialog[^>]*@cancel.prevent="closePreview\(\)"/);
 assert.match(gallery,/showModal\(\)/);
 assert.match(gallery,/@keydown="handlePreviewKey"/);
 assert.match(gallery,/if\(!canShow.value\|\|!selectedPhoto.value\)closePreview\(false\)/);
 assert.match(gallery,/flush:'sync'/);
 assert.match(gallery,/onBeforeUnmount\(\(\)=>closePreview\(false\)\)/);
 assert.match(gallery,/v-if="canShow&&selectedPhoto"/);
 assert.doesNotMatch(gallery,/在新标签页查看照片/);
});
test('the original file remains a separate explicit action and thumbnails do not request original files',()=>{
 assert.match(gallery,/:src="photoUrl\(photo.id\)\+'\?thumbnail=true'"/);
 assert.match(gallery,/class="photo-viewer-original"/);
 assert.match(gallery,/target="_blank" rel="noopener"/);
 assert.match(gallery,/原图/);
});

import * as vue from 'vue';
import ts from 'typescript';

// The source script runs with real Vue refs/computed/watch. The tiny native
// dialog stand-in captures close() only; actual browser focus, Escape and
// modality are independently exercised by scripts/ui/photo-gallery-check.cjs.
function setupGallery(){
 const raw=gallery.match(/<script setup lang="ts">([\s\S]*?)<\/script>/)![1].replace(/^import .*\n/gm,'');
 const props=vue.reactive({photos:[{id:'first'},{id:'second'}],removedPhotos:[],busy:false,active:true,readonly:false});
 const setup=new Function('deps',`const {horizontalSwipe,computed,nextTick,onBeforeUnmount,ref,watch,withDefaults,defineProps,defineEmits}=deps;
 ${ts.transpile(raw,{target:ts.ScriptTarget.ES2022,module:ts.ModuleKind.ESNext})};
 return {choosePreview,previewId,selectedPhoto,originalReady,dialog,stepPreview,closePreview,isHeic,originalUrl};`);
 const scope=vue.effectScope();
 const state=scope.run(()=>setup({...vue,horizontalSwipe,withDefaults:(v:any)=>v,defineProps:()=>props,defineEmits:()=>()=>{},onBeforeUnmount:()=>{}}));
 return {scope,props,state};
}
test('directional selection is bounded in the current photo sequence',()=>{
 const {scope,state}=setupGallery();
 try{
  state.choosePreview('first');state.stepPreview(-1);assert.equal(state.selectedPhoto.value.id,'first');
  state.stepPreview(1);assert.equal(state.selectedPhoto.value.id,'second');
  state.stepPreview(1);assert.equal(state.selectedPhoto.value.id,'second');
  state.stepPreview(-1);assert.equal(state.selectedPhoto.value.id,'first');
 }finally{scope.stop();}
});
test('privacy lock and removal clear the selected photo and close modal synchronously',()=>{
 const {scope,state,props}=setupGallery();
 try{
  const modal={open:true,close(){this.open=false;}};
  state.choosePreview('first');state.dialog.value=modal;
  props.active=false;assert.equal(modal.open,false);assert.equal(state.previewId.value,null);
  props.active=true;assert.equal(state.selectedPhoto.value,undefined);
  state.choosePreview('second');modal.open=true;props.photos.splice(1,1);
  assert.equal(modal.open,false);assert.equal(state.previewId.value,null);
 }finally{scope.stop();}
});
test('HEIC/HEIF retain a distinct explicit original download URL',()=>{
 const {scope,state}=setupGallery();
 try{
  assert.equal(state.isHeic({id:'photo',contentType:'image/heic'}),true);
  assert.equal(state.isHeic({id:'photo',contentType:'image/heif'}),true);
  assert.equal(state.originalUrl({id:'photo/id',contentType:'image/heic'}),'/media/photo%2Fid?download=true');
  assert.equal(state.originalUrl({id:'photo/id',contentType:'image/png'}),'/media/photo%2Fid');
 }finally{scope.stop();}
});
