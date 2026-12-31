import {ApiError,type ApiClient} from '../services/api.ts';
import {digest,duplicates,normalText,type Candidate} from './recall.ts';

// Only the cursor goes over the wire. A cancelled read must not mutate the previous set.
export async function refreshIndex(api:Pick<ApiClient,'fragmentChanges'|'fragmentIndex'|'fragments'>,signal:AbortSignal,old?:{cursor:string;hashes:Set<string>}){
 try{
  const delta=await api.fragmentChanges(old?.cursor||'',signal);
  if(signal.aborted)throw signal.reason;
  if(delta){
   if(!delta.cursor||typeof delta.reset!=='boolean'||!delta.reset&&!old||
      ![delta.added,delta.removed].every(set=>Array.isArray(set)&&set.every(hash=>/^[0-9a-f]{64}$/.test(hash))))
    throw Error('查重响应无效');
   const hashes=new Set<string>(delta.reset?[]:old!.hashes);
   for(const hash of delta.removed)hashes.delete(hash);
   for(const hash of delta.added)hashes.add(hash);
   return {hashes,cursor:delta.cursor,legacy:false};
  }
 }catch(e){
  if(signal.aborted||!(e instanceof ApiError&&e.status===404))throw e;
 }
 return {...await readIndex(api,signal),cursor:''};
}

export async function readIndex(api:Pick<ApiClient,'fragmentIndex'|'fragments'>,signal:AbortSignal){
 const hashes=new Set<string>();
 let after='';
 while(!signal.aborted){
  try{
   const page=await api.fragmentIndex(after,signal);
   if(!Array.isArray(page.hashes)||page.next!=null&&page.next<=after)throw Error('查重响应无效');
   for(const hash of page.hashes)hashes.add(hash);
   if(!page.next)return {hashes,legacy:false};
   after=page.next;
  }catch(e){
   if(after||signal.aborted||!(e instanceof ApiError&&e.status===404))throw e;
   const fragments=await api.fragments();
   for(const {fragment} of fragments){
    if(signal.aborted)throw signal.reason;
    hashes.add(await digest(normalText(fragment.body)));
   }
   return {hashes,legacy:true};
  }
 }
 throw signal.reason;
}
export function duplicateChecker(rows:Candidate[]){
 let generation=0;
 const cache=new Map<string,Promise<string>>();
 return async(hashes:Set<string>)=>{
  const current=++generation;
  const texts=new Set(rows.filter(r=>!r.files.length).map(r=>normalText(r.body)));
  for(const key of cache.keys())if(!texts.has(key))cache.delete(key);
  const matched=new Set<string>();
  const pending=[...texts];
  for(let offset=0;offset<pending.length;offset+=64){
   await Promise.all(pending.slice(offset,offset+64).map(async text=>{
    if(!cache.has(text))cache.set(text,digest(text));
    if(hashes.has((await cache.get(text))!))matched.add(text);
   }));
   if(current!==generation)return;
  }
  duplicates(rows,[],matched);
 };
}
