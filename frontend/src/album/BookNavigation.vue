<script setup lang="ts">
import {computed, nextTick, onBeforeUnmount, onMounted, ref, watch} from 'vue';
import AlbumIcon from './AlbumIcon.vue';
import {primaryTabs} from './primaryNavigation';
import {routeHash} from '../production/state';

const props=defineProps<{index:number; current:string; blocked:boolean}>();
const emit=defineEmits<{navigate:[hash:string]}>();
const dialog=ref<HTMLDialogElement>();
const field=ref<HTMLInputElement>();
const query=ref('');
const selected=ref(0);
const actions=[
 ...primaryTabs,
 {label:'写一页',href:'#/write',icon:'write'},
 {label:'开启新章节',href:'#/chapters/new',icon:'book'},
 {label:'片段箱',href:'#/fragments',icon:'list'},
 {label:'人生专题',href:'#/topics',icon:'star'},
 {label:'当时与现在',href:'#/compare',icon:'time'},
 {label:'整理与备份',href:'#/settings',icon:'more'},
 {label:'回收站',href:'#/trash',icon:'list'}
];
const results=computed(()=>{
 const q=query.value.trim();
 if(!q)return actions;
 return [...actions.filter(item=>item.label.includes(q)),
  {label:'搜索经历「'+q+'」',href:routeHash('entries',{q}),icon:'search'}];
});
function fitKeyboard(){
 const viewport=window.visualViewport;
 if(!viewport||!dialog.value?.open)return;
 dialog.value.style.setProperty('--available',viewport.height+'px');
 dialog.value.style.setProperty('--pan',viewport.offsetTop+'px');
}
function open(){
 if(props.blocked||document.querySelector('dialog[open]'))return;
 query.value='';
 selected.value=0;
 dialog.value?.showModal();
 fitKeyboard();
 field.value?.focus();
}
function shortcut(event:KeyboardEvent){
 if(event.isComposing||event.defaultPrevented||event.repeat||!(event.metaKey||event.ctrlKey)||event.key.toLowerCase()!=='k')return;
 event.preventDefault();
 open();
}
function move(delta:number){
 const size=results.value.length;
 selected.value=(selected.value+delta+size)%size;
 void nextTick(()=>dialog.value?.querySelector('[aria-selected=true]')?.scrollIntoView({block:'nearest'}));
}
function choose(index:number){
 const item=results.value[index];
 if(!item||props.blocked)return;
 dialog.value?.close();
 emit('navigate',item.href);
}
function onKey(event:KeyboardEvent){
 if(event.isComposing||event.keyCode===229)return;
 if(event.key==='ArrowUp'||event.key==='ArrowDown'){
  event.preventDefault();
  move(event.key==='ArrowUp'?-1:1);
 }else if(event.key==='Enter'){
  event.preventDefault();
  choose(selected.value);
 }
}
watch(query,()=>{selected.value=0;});
watch(()=>[props.blocked,props.current],()=>dialog.value?.close(),{flush:'sync'});
onMounted(()=>{
 window.addEventListener('keydown',shortcut);
 window.visualViewport?.addEventListener('resize',fitKeyboard);
 window.visualViewport?.addEventListener('scroll',fitKeyboard);
});
onBeforeUnmount(()=>{
 window.removeEventListener('keydown',shortcut);
 window.visualViewport?.removeEventListener('resize',fitKeyboard);
 window.visualViewport?.removeEventListener('scroll',fitKeyboard);
 dialog.value?.close();
});
</script>
<template>
 <header class="book-mast" :class="{compact:/^#\/(write|timeline|chapters|entries\/|fragments|topics|compare)/.test(current)}">
  <a class="book-mark" href="#/" aria-label="简章首页"><AlbumIcon name="book"/>简章</a>
  <nav aria-label="书册导航">
   <a v-for="(tab,i) in primaryTabs" :key="tab.href" :href="tab.href" :aria-current="i===index?'page':undefined">{{tab.label}}</a>
  </nav>
  <div class="book-tools">
   <button type="button" aria-label="搜索与快速跳转" aria-keyshortcuts="Control+k Meta+k" aria-haspopup="dialog" @click="open">
    <AlbumIcon name="search"/><span>搜索</span><kbd>⌘ K</kbd>
   </button>
   <a v-if="!current.startsWith('#/write')" href="#/write" aria-label="写一段新经历"><AlbumIcon name="write"/>写一页</a>
  </div>
 </header>
 <dialog ref="dialog" class="book-finder" aria-label="搜索与快速跳转" @click.self="dialog?.close()" @close="query=''">
  <div class="finder-field">
   <AlbumIcon name="search"/>
   <input ref="field" v-model="query" type="search" maxlength="200" autofocus autocomplete="off" enterkeyhint="search"
    role="combobox" aria-label="搜索经历或跳转到页面" placeholder="搜索经历或跳转到页面" aria-controls="book-options"
    aria-expanded="true" aria-autocomplete="list" :aria-activedescendant="'jump-'+selected" @keydown="onKey">
   <button type="button" aria-label="关闭搜索" @click="dialog?.close()"><AlbumIcon name="close"/></button>
  </div>
  <ul id="book-options" role="listbox" aria-label="快捷操作">
   <li v-for="(item,i) in results" :id="'jump-'+i" :key="item.href" role="option" :aria-selected="i===selected"
    @pointermove="selected=i" @click="choose(i)"><AlbumIcon :name="item.icon"/><span>{{item.label}}</span><span aria-hidden="true">↵</span></li>
  </ul>
 </dialog>
</template>
