<script setup lang="ts">
import {computed,ref} from 'vue';
import type {RecoveryState} from './serverDrafts';
import type {ServerDraftKind,ServerDraftSummary} from '../services/api';
const props=defineProps<{state:RecoveryState;kind:ServerDraftKind;editing:boolean;busy:boolean;blocked:boolean}>();
const emit=defineEmits<{refresh:[];retry:[];recover:[item:ServerDraftSummary];discard:[item:ServerDraftSummary]}>();
const names={entry:'经历',fragment:'片段',topic:'专题'};
const labels={NEW:'新记录草稿',CURRENT:'原记录版本一致',STALE:'原记录已有更新',DELETED:'原记录已在回收站',CONVERTED:'片段已整理成经历',MISSING:'原记录已不可用',SUBMITTED:'原提交已保存'};
const rows=computed(()=>props.state.items.filter(item=>item.kind===props.kind));
// Keep the first writing screen quiet. Errors and pending submit warnings stay outside this disclosure.
const showRecovery=ref(false);
function toggleRecovery(){
 if(props.kind!=='entry'){emit('refresh');return;}
 showRecovery.value=!showRecovery.value;
 if(showRecovery.value)emit('refresh');
}
const time=(value:string)=>new Date(value).toLocaleString('zh-CN',{hour12:false});
const previewText=computed(()=>props.state.preview?Object.entries(props.state.preview.form).map(([key,value])=>`${({body:'正文',title:'标题',description:'说明',feelings:'感受',date:'时间',place:'地点',tags:'标签',mood:'心情',entryIds:'专题引用',stageId:'章节'} as Record<string,string>)[key]||key}：${Array.isArray(value)?value.join('、'):value??''}`).join('\n'):'');
const currentLink=computed(()=>{const item=props.state.preview,id=item?.target.currentId||item?.targetId;if(!item||!id)return '';if(item.target.status==='SUBMITTED'||item.target.status==='CONVERTED')return item.kind==='topic'?`#/topics/${id}`:item.kind==='fragment'?'#/fragments':`#/entries/${id}`;return item.kind==='entry'?`#/entries/${id}${item.target.status==='DELETED'?'?trash=true':''}`:item.kind==='fragment'?`#/fragments${item.target.status==='DELETED'?'?trash=true':''}`:'#/topics/'+id;});
</script>
<template>
 <section class="draft-recovery" :class="{'draft-recovery-compact':kind==='entry'}" aria-labelledby="draft-recovery-title">
  <div class="safety-heading draft-recovery-toolbar">
   <div class="draft-recovery-summary">
    <h2 id="draft-recovery-title">{{names[kind]}}草稿</h2>
    <p v-if="editing" class="draft-save-status" role="status">{{state.status==='saving'?'正在暂存文字…':state.status==='waiting'?'等待暂存文字…':state.status==='saved'?'文字草稿已暂存':state.status==='conflict'?'草稿版本或有效期有冲突，请重新查看可恢复草稿':state.status==='error'?'文字暂存未完成；本页内容仍在':'开始编辑后会自动暂存文字'}}<span v-if="state.expiresAt"> · {{time(state.expiresAt)}} 到期</span></p>
    <p v-else-if="kind==='entry'" class="j-hint">文字暂存可恢复 7 天</p>
   </div>
   <button type="button" class="j-text-button" :disabled="busy||state.loading" :aria-expanded="kind==='entry'?showRecovery:undefined" :aria-controls="kind==='entry'?'draft-recovery-list':undefined" @click="toggleRecovery">{{kind==='entry'&&showRecovery?'收起草稿':'查看可恢复草稿'}}<span v-if="kind==='entry'&&rows.length">（{{rows.length}}）</span></button>
  </div>
  <p v-if="kind!=='entry'" class="j-hint">文字草稿保存在当前账号的服务器上，成功暂存后可恢复 7 天，过期后无法恢复；过期记录在后续使用时清理。恢复需要你确认；不会自动覆盖正式记录。照片、登录信息不会暂存，也不会写入浏览器存储。</p>
  <p v-if="state.error" class="j-field-error" role="alert">{{state.error}} 本页内容没有丢弃。<button v-if="editing&&state.status==='error'" class="j-text-button" :disabled="busy" @click="emit('retry')">重试暂存</button></p>
  <p v-if="state.status==='conflict'" class="j-hint">请先保留或复制本页文字，核对原记录后再重新打开编辑器。过期草稿不能续期恢复，不会自动换一个标识重试。</p>
  <p v-if="blocked" class="j-error" role="alert">原提交可能包含照片，服务器草稿没有这些文件，不能按纯文字重试。请回到保留原照片的页面核对提交结果；也可重新查看草稿，确认是否已生成正式记录。</p>
  <div id="draft-recovery-list" v-show="kind!=='entry'||showRecovery" class="draft-recovery-list">
   <div v-if="kind==='entry'" class="draft-recovery-list-heading"><p class="j-hint">文字草稿保存在当前账号的服务器上，成功暂存后可恢复 7 天，过期后无法恢复；过期记录在后续使用时清理。恢复需要你确认；不会自动覆盖正式记录。照片、登录信息不会暂存，也不会写入浏览器存储。</p><button type="button" class="j-text-button" :disabled="busy||state.loading" @click="emit('refresh')">刷新列表</button></div>
  <ul v-if="rows.length" class="draft-list"><li v-for="item in rows" :key="item.id"><div><strong>{{names[item.kind]}}草稿 · {{labels[item.target.status]}}</strong><span>{{time(item.updatedAt)}} 暂存 · {{time(item.expiresAt)}} 到期</span></div><div class="j-actions"><button class="j-text-button" :disabled="busy" @click="emit('recover',item)">查看并恢复</button><button class="j-text-button j-danger" :disabled="busy" @click="emit('discard',item)">丢弃</button></div></li></ul><p v-else class="j-hint">{{state.loading?'正在查找草稿…':'当前没有可恢复的此类草稿。'}}</p>
  </div><!-- recovery disclosure -->
  <div v-if="state.preview" class="draft-preview"><h3>{{labels[state.preview.target.status]}}</h3><p>这份草稿与当前正式记录需要核对，暂不放入可提交的编辑器。原来的目标版本为 {{state.preview.targetVersion??'新建'}}；不会用较新的版本号覆盖保存。</p><label for="recovery-text">保留下来的草稿文字</label><textarea id="recovery-text" :value="previewText" readonly rows="7"></textarea><p v-if="state.preview.attempt?.uncertain" class="j-hint">原提交的结果曾未确认，请先核对原记录，避免重复创建。</p><a v-if="currentLink" :href="currentLink" class="j-text-link" target="_blank" rel="noopener">在新标签页查看原记录或已生成结果</a></div>
 </section>
</template>

