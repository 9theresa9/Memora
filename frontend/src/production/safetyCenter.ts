import {ApiError} from '../services/api.ts';
import type {ApiClient,SecuritySessions,SecurityEventsPage,BackupStatus,BackupHistory} from '../services/api.ts';
export interface SafetyState {sessions:SecuritySessions|null;events:SecurityEventsPage|null;backup:BackupStatus|null;history:BackupHistory|null;loading:boolean;busy:boolean;error:string;notice:string}
export function createSafetyState():SafetyState{return {sessions:null,events:null,backup:null,history:null,loading:false,busy:false,error:'',notice:''};}
type SafetyApi=Pick<ApiClient,'securitySessions'|'securityEvents'|'backupStatus'|'backupHistory'|'revokeSession'|'revokeOtherSessions'>;
export function createSafetyCenter(api:SafetyApi,state:SafetyState,onFailure:(reason:unknown)=>void,onLogout:()=>void){
 let owner:string|null=null,allowed=false,epoch=0,request=0;
 function setContext(next:string|null,enabled:boolean){if(next!==owner){epoch++;request++;owner=next;Object.assign(state,createSafetyState());}if(allowed&&!enabled)request++;allowed=enabled;}
 const valid=(stamp:number,read?:number)=>!!owner&&allowed&&stamp===epoch&&(read===undefined||read===request);
 function fail(reason:unknown){state.error=reason instanceof Error?reason.message:'暂时无法读取安全状态。';if(reason instanceof ApiError&&[401,403].includes(reason.status))onFailure(reason);}
 async function load(eventPage=state.events?.page??0,historyPage=state.history?.page??0){if(!owner||!allowed)return;const stamp=epoch,read=++request;state.loading=true;state.error='';try{
  const [sessions,events,backup,history]=await Promise.all([api.securitySessions(),api.securityEvents(eventPage),api.backupStatus(),api.backupHistory(historyPage)]);if(valid(stamp,read))Object.assign(state,{sessions,events,backup,history});
 }catch(reason){if(valid(stamp,read))fail(reason);}finally{if(valid(stamp,read))state.loading=false;}}
 async function revoke(handle?:string){if(!owner||!allowed||state.busy)return;const stamp=epoch;state.busy=true;state.error='';try{
  const result=handle?await api.revokeSession(handle):await api.revokeOtherSessions();if(!valid(stamp))return;if(result.loggedOut){setContext(null,false);onLogout();return;}state.notice=`已结束 ${result.revoked} 个会话，当前登录保留。`;await load();
 }catch(reason){if(valid(stamp))fail(reason);}finally{if(stamp===epoch)state.busy=false;}}
 return {setContext,load,revoke,dispose:()=>setContext(null,false)};
}
