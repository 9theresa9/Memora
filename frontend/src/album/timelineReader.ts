import {shallowReactive} from 'vue';
import type {EntryDetail} from '../services/api';

export type ReadDetail=(id:string,signal:AbortSignal)=>Promise<EntryDetail>;

// Owned by one mounted book. Only the current page can trigger speculative reads.
export function createTimelineReader(read:ReadDetail,onError:(reason:unknown)=>void){
 const pages=shallowReactive(new Map<string,EntryDetail|null>());
 const pending=new Map<string,{controller:AbortController;version:number}>();
 let timer:ReturnType<typeof setTimeout>|undefined;
 let current='',neighbours:EntryDetail[]=[];

 function evict(id:string){
  pending.get(id)?.controller.abort();
  pending.delete(id);
  pages.delete(id);
 }
 function clear(){
  clearTimeout(timer);
  current='';neighbours=[];
  for(const id of pending.keys())evict(id);
  pages.clear();
 }
 function prefetch(){
  clearTimeout(timer);
  if(!neighbours.length)return;
  timer=setTimeout(()=>{
   for(const card of neighbours)void load(card);
  },350);
 }
 async function load(card:EntryDetail){
  const {id,version}=card.entry;
  if(pending.has(id)||pages.has(id))return;
  const controller=new AbortController();
  pending.set(id,{controller,version});
  try{
   const detail=await read(id,controller.signal);
   if(controller.signal.aborted)return;
   if(detail.entry.id!==id||detail.entry.deleted||detail.entry.version<version)
    throw new Error('这一页已变更，请重新读取。');
   pages.set(id,detail);
   if(id===current)prefetch();
  }catch(reason){
   if(controller.signal.aborted)return;
   if(id===current)pages.set(id,null);
   onError(reason);
  }finally{
   if(pending.get(id)?.controller===controller)pending.delete(id);
  }
 }
 function select(cards:EntryDetail[],index:number,anticipate=true){
  clearTimeout(timer);
  const card=cards[index];
  if(!card||card.entry.deleted){clear();return;}
  current=card.entry.id;
  const adjacent=[cards[index-1],cards[index+1]].filter(item=>item&&!item.entry.deleted);
  neighbours=anticipate?adjacent:[];
  const keep=new Map([card,...adjacent].map(item=>[item.entry.id,item.entry.version]));
  for(const id of [...pages.keys(),...pending.keys()]){
   const version=keep.get(id);
   const loaded=pages.get(id)?.entry.version??pending.get(id)?.version;
   if(version===undefined||(loaded!==undefined&&loaded<version)||(!anticipate&&id!==current&&pending.has(id)))evict(id);
  }
  if(pages.get(current))prefetch();
  else void load(card);
 }
 function retry(card:EntryDetail){
  if(current===card.entry.id&&pages.get(current)===null){pages.delete(current);void load(card);}
 }
 return {pages,select,retry,clear};
}
