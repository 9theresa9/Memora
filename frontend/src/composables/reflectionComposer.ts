import {reactive} from 'vue';
import type {ArchiveService,Reflection} from '../services/archive.ts';
/** One inline draft. Submitted text is appended to the existing entry record. */
export function createReflectionComposer(service:Pick<ArchiveService,'addReflection'>) {
 const state=reactive({entryId:'',body:'',isOpen:false,busy:false,error:'',noticeEntryId:''});
 function open(id:string):boolean {
  if(state.busy)return false;
  state.entryId=id;state.body='';state.error='';state.noticeEntryId='';state.isOpen=true;return true;
 }
 function cancel():boolean {
  if(state.busy)return false;
  state.entryId='';state.body='';state.error='';state.isOpen=false;return true;
 }
 async function submit():Promise<Reflection|null> {
  if(state.busy||!state.isOpen)return null;
  if(!state.body.trim()){state.error='请先写下这一刻的感悟。';return null;}
  const targetId=state.entryId;const body=state.body.trim();state.busy=true;state.error='';
  try {
   const saved=await service.addReflection('entry',targetId,body);
   state.body='';state.isOpen=false;state.noticeEntryId=targetId;return saved;
  } catch(error) {
   state.error=error instanceof Error?error.message:'暂时没能加入感悟，请再试一次。';return null;
  } finally {state.busy=false;}
 }
 return {state,open,cancel,submit};
}
