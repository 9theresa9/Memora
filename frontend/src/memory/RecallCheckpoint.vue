<script setup lang="ts">
import {ref,onBeforeUnmount} from 'vue';
import {api,ApiError,type RecallForm,type RecallSummary} from '../services/api';
import {candidate,type RecallWork} from './recall';

const props=defineProps<{work:RecallWork;active:boolean;busy:boolean}>();
const emit=defineEmits<{busy:[value:boolean];auth:[];restored:[]}>();
const list=ref<RecallSummary[]>(),notice=ref('');
const abort=new AbortController();
onBeforeUnmount(()=>abort.abort());
const work=props.work;
function current(){return !abort.signal.aborted&&props.active;}
function identity(item:RecallSummary){
 const {id,submissionKey,revision}=item;
 return {id,submissionKey,revision};
}
async function run(task:()=>Promise<void>){
 if(props.busy||!current())return;
 emit('busy',true);notice.value='';
 try{
  if((await api.session()).username!==work.owner){emit('auth');return;}
  if(current())await task();
 }catch(e){
  if(!current())return;
  if(e instanceof ApiError&&[401,403].includes(e.status))emit('auth');
  notice.value=e instanceof ApiError&&e.status===409?'其他设备已修改，请重新查看草稿或另存一份。':
   '未能确认操作。当前预览已保留，请刷新草稿列表核对。';
 }finally{if(!abort.signal.aborted)emit('busy',false);}
}
async function load(){
 const drafts=await api.recallDrafts(abort.signal);
 if(current())list.value=drafts;
}
async function save(copy=false){
 const rows=work.rows.filter(r=>!r.files.length&&!r.done&&!r.frozen)
  .map(({body,original,speaker,date,title,stage,selected})=>({body,original,speaker,date,title,stageId:stage||null,selected}));
 const form:RecallForm={text:work.text,answer:work.answer,question:work.question,rows};
 if(!rows.length&&!form.text&&!form.answer){notice.value='还没有可暂存的文字。';return;}
 if(new Blob([JSON.stringify(form)]).size>1000000){notice.value='草稿较大，请分批暂存。';return;}
 if(!confirm('将输入区和 '+rows.length+' 段文字（含修改前原文和未勾选项）保存到本人账号 7 天？照片行、已提交和结果待核对的行不暂存。'))return;
 if(copy||!work.checkpoint)work.checkpoint={id:crypto.randomUUID(),revision:0,submissionKey:crypto.randomUUID()};
 const saved=await api.saveRecall(work.checkpoint,form);
 if(!current())return;
 work.checkpoint=identity(saved);
 notice.value='已暂存至 '+new Date(saved.expiresAt).toLocaleDateString()+'，后续修改需要再次暂存。';
 list.value=undefined;
}
async function recover(item:RecallSummary){
 if(work.text||work.answer||work.rows.length){notice.value='请先保存当前工作并清空预览，再恢复草稿。';return;}
 const saved=await api.recoverRecall(item);
 if(!current()||saved.kind!=='recall'||saved.id!==item.id)return;
 const form=saved.form;
 const rows=form.rows.map(r=>({...candidate({body:r.body,speaker:r.speaker},'文字草稿',[],r.date),
  original:r.original,title:r.title,stage:r.stageId||'',selected:r.selected}));
 work.rows.push(...rows);
 work.text=form.text;work.answer=form.answer;work.question=form.question;work.page=0;work.tab=form.answer&&!form.text?2:0;
 work.checkpoint=identity(saved);
 notice.value='已恢复，请核对日期、去向和重复项后再收录。';
 emit('restored');
}
async function discard(item:RecallSummary){
 if(!confirm('永久删除这份文字草稿？当前预览和已收录内容会保留。'))return;
 await api.discardRecall(item);
 if(!current())return;
 if(work.checkpoint?.id===item.id)work.checkpoint=undefined;
 list.value=list.value?.filter(r=>r.id!==item.id);
 notice.value='文字草稿已删除。';
}
</script>
<template>
 <details class="checkpoint">
  <summary>跨设备继续整理</summary>
  <p>手动保存文字快照，有效期 7 天。照片仅留在本页，收录后可在这里删除草稿。</p>
  <fieldset :disabled="busy||!active">
   <button @click="run(()=>save())">{{work.checkpoint?'更新暂存':'暂存文字'}}</button>
   <button v-if="work.checkpoint" @click="run(()=>save(true))">另存一份</button>
   <button @click="run(load)">查看文字草稿</button>
   <p v-if="list&&!list.length">没有可恢复的文字草稿。</p>
   <div v-for="item in list" :key="item.id">{{new Date(item.updatedAt).toLocaleString()}}
    <button @click="run(()=>recover(item))">恢复</button><button @click="run(()=>discard(item))">删除</button>
   </div>
  </fieldset>
  <p role="status">{{notice}}</p>
 </details>
</template>
<style scoped>
.checkpoint{margin-block:12px;color:inherit;font-size:15px;line-height:1.65}
summary,button{cursor:pointer;padding:10px 4px}
fieldset{border:0;padding:0;margin:0;min-width:0}
button{border:none;background:transparent;font:inherit;color:inherit;text-decoration:underline;text-underline-offset:4px;margin-right:12px}
</style>
