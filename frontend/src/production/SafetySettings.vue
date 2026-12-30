<script setup lang="ts">
import type {SafetyState} from './safetyCenter';
import type {SecurityEvent} from '../services/api';
defineProps<{state:SafetyState;busy:boolean}>();
const emit=defineEmits<{refresh:[];revoke:[handle?:string];events:[page:number];history:[page:number];export:[]}>();
const labels:Record<SecurityEvent['type'],string>={LOGIN:'登录',LOGIN_THROTTLED:'登录频率受限',LOGOUT:'退出登录',SESSION_REVOKED:'结束一个会话',OTHER_SESSIONS_REVOKED:'结束其他会话',EXPORT_GENERATED:'生成个人档案导出'};
const time=(value:string)=>new Date(value).toLocaleString('zh-CN',{hour12:false});
const bytes=(value:number)=>`${(value/1024/1024).toFixed(2)} MiB`;
</script>
<template>
 <div class="safety-center">
  <p v-if="state.error" class="j-error" role="alert">{{state.error}}</p><p v-if="state.notice" class="j-notice" role="status">{{state.notice}}</p>
  <div class="safety-heading"><p class="j-muted">只读取当前账号的安全记录</p><button class="j-text-button" :disabled="busy||state.loading" @click="emit('refresh')">{{state.loading?'读取中…':'刷新状态'}}</button></div>
  <section class="safety-panel" aria-labelledby="sessions-title"><div class="safety-heading"><div><p class="safety-eyebrow">ACCOUNT SAFETY</p><h2 id="sessions-title">登录会话</h2></div><button class="j-button j-button-light" :disabled="busy||state.busy||!state.sessions" @click="emit('revoke')">结束其他会话</button></div><p>这里只显示当前服务进程仍在管理的会话。服务重启后需重新登录。时间信息不能识别设备，也不代表精确的活动记录。</p>
   <ul v-if="state.sessions" class="safety-rows"><li v-for="(item,index) in state.sessions.items" :key="item.handle"><div><strong>{{item.current?'当前会话':`其他会话 ${index+1}`}}</strong><span>建立于 {{time(item.createdAt)}}</span><span>最近请求 {{time(item.lastSeenAt)}}</span></div><button class="j-text-button" :disabled="busy||state.busy" @click="emit('revoke',item.handle)">{{item.current?'退出当前会话':'结束此会话'}}</button></li></ul><p v-else class="j-hint">{{state.loading?'正在读取会话…':'会话状态尚未读取成功。'}}</p>
  </section>
  <section class="safety-panel" aria-labelledby="security-title"><h2 id="security-title">近期安全记录</h2><p>仅保留事件、结果与时间。显示最近 90 天、最多 1,000 条；过期记录在后续使用时清理；不记录密码、令牌、IP、照片或正文。</p><ul v-if="state.events?.items.length" class="safety-rows"><li v-for="(item,index) in state.events.items" :key="`${item.occurredAt}-${index}`"><div><strong>{{labels[item.type]}}</strong><span>{{time(item.occurredAt)}}</span></div><span class="safety-badge">{{item.result==='SUCCESS'?'成功':'未成功'}}</span></li></ul><p v-else class="j-hint">{{state.events?'暂无安全记录。':'安全记录尚未读取成功。'}}</p><nav v-if="state.events&&(state.events.page>0||state.events.hasNext)" class="j-pagination" aria-label="安全记录分页"><button class="j-text-button" :disabled="busy||state.loading||!state.events.page" @click="emit('events',state.events.page-1)">上一页</button><span>第 {{state.events.page+1}} 页</span><button class="j-text-button" :disabled="busy||state.loading||!state.events.hasNext" @click="emit('events',state.events.page+1)">下一页</button></nav></section>
  <section class="safety-panel" aria-labelledby="backup-title"><p class="safety-eyebrow">KEEP A PRIVATE COPY</p><h2 id="backup-title">个人导出与系统备份</h2><p>下载当前账号的文字与照片 ZIP。文件含私人内容，请放在可信位置。个人导出不含账号凭据，也不是系统恢复快照。</p><button class="j-button j-button-ink" :disabled="busy" @click="emit('export')">{{busy?'处理中…':'下载个人 ZIP 档案'}}</button>
   <p v-if="state.backup?.photoBytes!=null">本账号照片占用 {{bytes(state.backup.photoBytes)}}，含缩略图、片段和已移除的照片。</p>
   <div v-if="state.backup" class="backup-status"><div><span>自动与异地系统备份</span><strong>未配置</strong></div><div><span>系统恢复验证</span><strong>未验证</strong></div></div><p v-else class="j-hint">系统备份状态尚未读取成功，不能确认保护情况。</p><p class="j-hint">管理员可在服务器命令行使用加密快照工具；这项能力本身不证明已建立备份、设置计划或完成恢复测试。</p>
   <h3>个人导出生成记录</h3><p class="j-hint">“已生成”仅表示 ZIP 在服务器生成完成，不代表浏览器下载完成、异地保存或恢复已验证。</p><ul v-if="state.history?.items.length" class="safety-rows"><li v-for="item in state.history.items" :key="item.id"><div><strong>个人档案 ZIP · 已生成</strong><span>{{time(item.generatedAt)}} · {{bytes(item.bytes)}}</span></div></li></ul><p v-else class="j-hint">{{state.history?'还没有已生成的个人导出。':'导出生成记录尚未读取成功。'}}</p><nav v-if="state.history&&(state.history.page>0||state.history.hasNext)" class="j-pagination" aria-label="导出记录分页"><button class="j-text-button" :disabled="busy||state.loading||!state.history.page" @click="emit('history',state.history.page-1)">上一页</button><span>第 {{state.history.page+1}} 页</span><button class="j-text-button" :disabled="busy||state.loading||!state.history.hasNext" @click="emit('history',state.history.page+1)">下一页</button></nav>
  </section>
 </div>
</template>
