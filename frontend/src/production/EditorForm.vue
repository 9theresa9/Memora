<script setup lang="ts">
import {computed, nextTick, onBeforeUnmount, ref, watch} from 'vue';
import type {Stage} from '../services/api';
import type {Draft} from './state';
import {categories,precisions,changeDatePrecision,choosePhotoFiles} from './state';
const props=defineProps<{draft:Draft;autosave?:string;blocked?:boolean;stages:Stage[];busy:boolean;fields:Record<string,string>}>();
const emit=defineEmits<{save:[];cancel:[]}>();
watch(()=>props.blocked,blocked=>{if(blocked)closePaper();},{flush:'sync'});
const paper=ref<HTMLDialogElement>();
const manuscript=ref<HTMLTextAreaElement>();
const writing=ref(false);
const writingArea=ref<HTMLDivElement>();
function cursor(){
 const el=manuscript.value;
 if(!el)return;
 const {selectionStart,selectionEnd,selectionDirection}=el;
 const position=el.scrollTop/Math.max(1,el.scrollHeight-el.clientHeight);
 return ()=>{
  if(manuscript.value!==el||!el.isConnected)return;
  el.setSelectionRange(selectionStart,selectionEnd,selectionDirection);
  el.scrollTop=position*Math.max(0,el.scrollHeight-el.clientHeight);
 };
}
let resizeFrame=0;
function queuePaperFit(){
 if(!resizeFrame)resizeFrame=requestAnimationFrame(()=>{resizeFrame=0;fitPaper();});
}
function fitPaper(){
 const viewport=window.visualViewport;
 if(!viewport||!paper.value||!writing.value||viewport.height<=0)return;
 paper.value.classList.toggle('short-paper',viewport.height<330);
 paper.value.style.setProperty('--paper-height',viewport.height+'px');
 paper.value.style.setProperty('--paper-top',viewport.offsetTop+'px');
}
function closePaper(){
 if(resizeFrame){cancelAnimationFrame(resizeFrame);resizeFrame=0;}
 window.visualViewport?.removeEventListener('resize',queuePaperFit);
 window.visualViewport?.removeEventListener('scroll',queuePaperFit);
 if(!writing.value)return;
 const restore=cursor();
 writing.value=false;
 paper.value?.close();
 void nextTick(()=>{if(!writing.value)restore?.();});
}
async function write(){
 if(props.blocked||writing.value||!writingArea.value)return;
 const restore=cursor();
 writing.value=true;
 await nextTick();
 if(!paper.value||!writing.value||props.blocked)return;
 paper.value.showModal();
 fitPaper();
 window.visualViewport?.addEventListener('resize',queuePaperFit);
 window.visualViewport?.addEventListener('scroll',queuePaperFit);
 manuscript.value?.focus({preventScroll:true});
 restore?.();
}
onBeforeUnmount(closePaper);
const fileError=ref('');
const chapterReview=computed(()=>props.draft.kind==='chapter'&&!!props.draft.id&&!!props.draft.attempt);
const cancelTarget=computed(()=>props.draft.id?`#/${props.draft.kind==='entry'?'entries':'chapters'}/${props.draft.id}`:props.draft.kind==='entry'?'#/entries':'#/');
function precisionChanged(){if(props.draft.kind==='entry')props.draft.date=changeDatePrecision(props.draft.date,props.draft.form.precision);}
const dragging=ref(false);
function addFiles(files:File[],append=false){
 const draft=props.draft;
 if(!files.length||draft.kind!=='entry'||props.busy||draft.attempt?.uncertain)return;
 const result=choosePhotoFiles(draft.files,append?[...draft.files,...files]:files,draft.existingPhotos);
 fileError.value=result.error;
 draft.files=result.files;
}
function selectFiles(event:Event){
 const input=event.target as HTMLInputElement;
 addFiles(Array.from(input.files||[]));
 if(fileError.value)input.value='';
}
function dropFiles(event:DragEvent){
 dragging.value=false;
 addFiles(Array.from(event.dataTransfer?.files||[]),true);
}
function submit(){if(!props.busy)emit('save');}
</script>
<template>
 <div class="j-editor" :class="{'writing-paper-editor':draft.kind==='entry'}">
  <header class="j-page-heading"><p v-if="draft.kind!=='entry'" class="j-muted">不必写得完美，从记得的片段开始。</p><h1>{{draft.kind==='entry'?(draft.id?'再读，再写':'记一段经历'):(draft.id?'整理这一章':'开启新章节')}}</h1><p>{{draft.kind==='entry'?'从一个记得的片段开始，慢慢写。':'为一段日子起个名字。'}}</p></header>
  <form class="j-editor-sheet" @submit.prevent="submit">
   <p class="j-form-intro">{{draft.kind==='entry'?'点击保存后才会写入正式记录。成功暂存的文字可恢复 7 天；照片只留在本页，刷新或关闭会丢失未上传的照片。':'点击保存后才会写入私人档案。章节草稿只留在当前页面，刷新或关闭页面会丢失。'}}</p>
   <p v-if="draft.attempt?.uncertain" class="j-outcome-unknown" role="status">{{chapterReview?'上次章节提交的结果尚未确认，它可能已经保存。编辑已暂时锁定；请先读取服务器版本，核对后再决定如何继续。':'上次提交的结果尚未确认，它可能已经保存。编辑已暂时锁定，请用原来的内容与照片重试确认。请先保留本页的照片并核对原记录，再决定如何继续。'}}</p>
   <fieldset :disabled="busy||draft.attempt?.uncertain">
    <template v-if="draft.kind==='entry'">
     <div class="album-editor-layout">
      <div class="album-editor-writing">
      <a v-if="!draft.id" class="j-text-link" href="#/recall">拾忆 · 批量补记</a>
      <button type="button" class="j-text-button focus-write" @click="write">专注写作</button>
      <dialog ref="paper" class="writing-room" aria-label="专注写作" @close="closePaper" @vue:before-unmount="closePaper">
       <header><strong>{{draft.form.title||'写下这一页'}}</strong><button class="j-text-button" type="button" @click="closePaper">完成</button></header>
       <div ref="writingArea" class="writing-area"></div>
       <footer><span>{{draft.form.body.length}} 字</span><span role="status">{{autosave==='offline'?'离线 · 请保留本页':autosave==='saved'?'文字草稿已暂存':autosave==='saving'?'正在暂存…':autosave==='waiting'?'待暂存':autosave==='error'||autosave==='conflict'?'暂存失败，请返回处理':'完成后请返回保存'}}</span></footer>
      </dialog>
     <div class="j-field j-title-field"><label for="entry-title">给这段经历起个名字 <span>可留空</span></label><input id="entry-title" v-model="draft.form.title" maxlength="120" placeholder="那一天，发生了什么？" :aria-invalid="!!fields.title"><p v-if="fields.title" class="j-field-error">{{fields.title}}</p></div>
     <div class="j-field"><label for="entry-body">发生的事 <span>必填</span></label><Teleport :to="writingArea||'body'" :disabled="!writing"><textarea id="entry-body" ref="manuscript" :aria-label="writing?'专注写作正文':undefined" v-model="draft.form.body" rows="5" maxlength="100000" required placeholder="从一个记得的场景开始……" :aria-invalid="!!fields.body"></textarea></Teleport><p class="j-hint">{{draft.form.body.length.toLocaleString()}} / 100,000 字</p><p v-if="fields.body" class="j-field-error">{{fields.body}}</p></div>
     <div class="j-field"><label for="entry-feelings">当时的感受</label><textarea id="entry-feelings" v-model="draft.form.feelings" rows="4" maxlength="30000" placeholder="那时的心情、想法，或还说不清的感受。"></textarea></div>
     <div class="j-field j-upload" :class="{'is-dragging':dragging}"
      @dragover.prevent="dragging=!busy&&!draft.attempt?.uncertain" @dragleave="dragging=false" @drop.prevent="dropFiles"><label for="entry-photos">为这段记忆加上照片 <span class="drop-hint">也可以拖到这里</span></label><input id="entry-photos" type="file" accept="image/jpeg,image/png,image/heic,image/heif,.heic,.heif" multiple @change="selectFiles"><p class="j-hint">支持 JPEG、PNG、HEIC/HEIF（iPhone），单张不超过 8 MiB、2000 万像素，最多 6 张。不支持 RAW。原图及 EXIF（可能含拍摄位置）会私密保留；分享或下载原图时请留意这些信息。{{draft.existingPhotos?`已保存 ${draft.existingPhotos} 张，可在阅读页查看或移除。`:''}}</p><p v-if="fileError" class="j-field-error" role="alert">{{fileError}}</p><ul v-if="draft.files.length" class="j-file-list"><li v-for="(file,index) in draft.files" :key="index"><span>{{file.name}} <small>{{(file.size/1024/1024).toFixed(1)}} MiB</small></span><button type="button" class="j-text-button" @click="draft.files.splice(index,1); fileError=''">取消选择</button></li></ul><p v-if="draft.files.length" class="j-hint">{{draft.files.length}} 张照片会和文字一起保存。</p></div>
      </div>
      <aside class="album-editor-metadata" aria-label="经历的时间与归属"><h2>这一页的线索</h2><p class="j-muted">只留下记得的部分。</p>
     <div class="j-field-grid">
      <div class="j-field"><label for="date-precision">记得多具体</label><select id="date-precision" v-model="draft.form.precision" @change="precisionChanged"><option v-for="item in precisions" :key="item.value" :value="item.value">{{item.label}}</option></select></div>
      <div v-if="draft.form.precision!=='UNKNOWN'" class="j-field"><label for="entry-date">{{draft.form.precision==='YEAR'?'发生年份':draft.form.precision==='MONTH'?'发生年月':'发生日期'}}</label><input id="entry-date" v-model="draft.date" :type="draft.form.precision==='DAY'?'date':draft.form.precision==='MONTH'?'month':'text'" :inputmode="draft.form.precision==='YEAR'?'numeric':undefined" :maxlength="draft.form.precision==='YEAR'?4:undefined" :placeholder="draft.form.precision==='YEAR'?'例如：2024':undefined" required :aria-invalid="!!fields.occurredOn"><p class="j-hint">只填记得的部分，不会把模糊时间显示成具体日期。</p><p v-if="fields.occurredOn" class="j-field-error">{{fields.occurredOn}}</p></div>
      <p v-else class="j-date-note">先留下记忆，时间可以以后再补。</p>
     </div>
     <div class="j-field-grid">
      <div class="j-field"><label for="entry-category">经历类别</label><select id="entry-category" v-model="draft.form.category"><option v-for="item in categories" :key="item.value" :value="item.value">{{item.label}}</option></select></div>
      <div class="j-field"><label for="entry-stage">收录到哪个章节</label><select id="entry-stage" v-model="draft.form.stageId"><option value="">暂不归入章节</option><option v-for="stage in stages" :key="stage.id" :value="stage.id">{{stage.title}}</option></select><p v-if="fields.stageId" class="j-field-error">{{fields.stageId}}</p></div>
     </div>
     <div class="j-field-grid"><div class="j-field"><label for="entry-place">地点</label><input id="entry-place" v-model="draft.form.place" maxlength="160"></div><div class="j-field"><label for="entry-mood">心情</label><input id="entry-mood" v-model="draft.form.mood" maxlength="60" placeholder="如：平静、雀跃"></div></div>
     <div class="j-field"><label for="entry-tags">标签</label><input id="entry-tags" v-model="draft.form.tags" maxlength="300" placeholder="用逗号隔开，慢慢整理"></div>
     <label class="j-check"><input v-model="draft.form.highlight" type="checkbox">珍藏这个时刻</label>
      </aside>
     </div>
    </template>
    <template v-else>
     <div class="j-field j-title-field"><label for="stage-title">章节名称 <span>必填</span></label><input id="stage-title" v-model="draft.form.title" maxlength="80" required placeholder="为这一段日子起个名字" :aria-invalid="!!fields.title"><p v-if="fields.title" class="j-field-error">{{fields.title}}</p></div>
     <div class="j-field-grid"><div class="j-field"><label for="stage-start">开始年份 <span>可留空</span></label><input id="stage-start" v-model="draft.startYear" inputmode="numeric" maxlength="4" placeholder="例如：2020"></div><div v-if="!draft.form.ongoing" class="j-field"><label for="stage-end">结束年份 <span>可留空</span></label><input id="stage-end" v-model="draft.endYear" inputmode="numeric" maxlength="4"></div></div>
     <label class="j-check"><input v-model="draft.form.ongoing" type="checkbox">这一章，还在继续</label>
     <div class="j-field"><label for="stage-summary">这一章的简介</label><textarea id="stage-summary" v-model="draft.form.summary" maxlength="10000" rows="8" placeholder="用几句话，留下这一阶段的轮廓。"></textarea></div>
    </template>
   </fieldset>
   <div class="j-editor-bottom"><p class="j-muted">{{busy?'正在处理，请稍候。':'未保存内容不会写入浏览器持久存储。'}}</p><div class="j-actions"><a :href="cancelTarget" class="j-button j-button-light" :aria-disabled="busy">取消</a><button type="submit" class="j-button j-button-ink" :disabled="busy">{{busy?'处理中…':chapterReview?'核对服务器版本':draft.attempt?.uncertain?'确认上次保存结果':'保存到私人档案'}}</button></div></div>
  </form>
 </div>
</template>

<style src="./writingPaper.css"></style>
