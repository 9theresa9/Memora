import {parseNotes,type Candidate} from './recall';

export function parseLocal(text:string,source:string,limit:number,signal:AbortSignal):Promise<Candidate[]>{
 if(signal.aborted)return Promise.reject(signal.reason);
 if(text.length<20000||typeof Worker==='undefined')return Promise.resolve(parseNotes(text,source,limit));
 return new Promise((resolve,reject)=>{
  let worker:Worker;
  function stop(){worker?.terminate();signal.removeEventListener('abort',cancel);}
  function cancel(){stop();reject(signal.reason);}
  function fallback(){
   stop();
   try{resolve(parseNotes(text,source,limit));}catch(e){reject(e);}
  }
  try{worker=new Worker(new URL('./recallWorker.ts',import.meta.url),{type:'module'});}
  catch{return fallback();}
  signal.addEventListener('abort',cancel,{once:true});
  worker.onmessage=({data})=>{
   stop();
   if(data.error)reject(Error('每批最多 2000 段，请将原文分批整理。'));
   else resolve(data.rows);
  };
  worker.onerror=fallback;
  worker.postMessage({text,source,limit});
 });
}
