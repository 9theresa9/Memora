import {canonicalDate} from '../production/state.ts';
import type {DatePrecision, FragmentDetail, ApiClient} from '../services/api.ts';

export function dateFields(date:string) {
 const precision:DatePrecision=!date?'UNKNOWN':date.length===4?'YEAR':date.length===7?'MONTH':'DAY';
 return {precision,occurredOn:canonicalDate(date,precision)};
}
const pad=(s:string)=>s.padStart(2,'0');
export function suggestDate(body:string) {
 const dates=new Set<string>();
 // Do not infer dates from transcript metadata, relative times or partial ranges.
 const text=body.replace(/^\s*(?:通话(?:日期|时间)|录音时间|会议时间|导出时间|Call date|Recorded on|Date)\s*[:：].*$/gim,'')
  .replace(/^\s*\[\d{4}[-/]\d{1,2}[-/]\d{1,2}[^\]]*\]/gm,'');
 for(const match of text.matchAll(/(?:^|[^\d])(\d{4})(?:\s*年(?:\s*(\d{1,2})\s*月(?:\s*(\d{1,2})\s*[日号])?)?|[-/.](\d{1,2})(?:[-/.](\d{1,2}))?)(?!\d)/g)){
  const [,year,cm,cd,m=cm,d=cd]=match;
  const date=year+(m?'-'+pad(m):'')+(d?'-'+pad(d):'');
  try{dateFields(date);}catch{return '';}
  dates.add(date);
 }
 return dates.size===1?[...dates][0]:'';
}
export interface Passage {body:string;speaker:string}
export function passages(input:string,max=2000):Passage[]{
 const out:Passage[]=[];
 let lines:string[]=[],speaker='';
 function flush(){
  let body=lines.join('\n').trim();lines=[];
  if(!body)return;
  if(out.length>=max)throw new Error('每批最多 2000 段，请将原文分批整理。');
  while(body.length>10000){
   let end=Math.max(...['\n','。','！','？','. '].map(p=>body.lastIndexOf(p,9999)))+1;
   if(end<5000)end=/[\uD800-\uDBFF]/.test(body[9999])?9999:10000;
   out.push({body:body.slice(0,end),speaker});body=body.slice(end);
  }
  if(body.trim())out.push({body,speaker});
  if(out.length>max)throw new Error('每批最多 2000 段，请将原文分批整理。');
 }
 const text=input.replace(/\r\n?/g,'\n');
 const captions=/^\s*WEBVTT|^\s*[\d:.,]+\s*-->\s*[\d:.,]+/m.test(text);
 const clean=captions?text.replace(/^WEBVTT.*$/gm,'').replace(/^(?:\d+[ \t]*\n)?[\d:.,]+[ \t]*-->.*$/gm,''):text;
 for(const line of clean.split('\n')){
  if(!line.trim()||/^\s*(?:-{3,}|\*{3,})\s*$/.test(line)){flush();continue;}
  if(/^\s*(?:通话日期|通话时间|录音时间|导出时间|会议时间|call date|recorded on|date)\s*[:：]/i.test(line)){
   flush();speaker='通话时间';lines.push(line);flush();speaker='';continue;
  }
  const match=line.match(/^\s*(?:\[[^\]]{1,35}\]\s*|\d{1,2}:\d{2}(?::\d{2})?\s*)?(?:\*\*)?([\p{L}][\p{L}\d_· -]{0,23}?)(?:\*\*)?\s*[:：](?!\/\/)/u);
  const name=match?.[1].trim();
  if(name&&!/^(?:日期|时间|地点|标题|备注|感受|经历|正文|http|https)$/i.test(name)){
   flush();speaker=name;
  }else if(/^#{1,6}\s/.test(line)){flush();speaker='';}
  else if(!speaker&&/^\s*\d{4}(?:年|[-/.]\d)/.test(line)&&lines.some(l=>/^\s*\d{4}(?:年|[-/.]\d)/.test(l)))flush();
  lines.push(line);
 }
 flush();return out;
}

export interface Candidate extends Passage {
 key:string; convertKey:string; source:string; files:File[]; original:string;
 date:string; stage:string; title:string; selected:boolean; duplicate:boolean;
 saved?:FragmentDetail; frozen:boolean; done:boolean; error:string;
}
export function candidate(part:Passage,source:string,files:File[]=[],date=suggestDate(part.body)):Candidate {
 return {...part,key:crypto.randomUUID(),convertKey:crypto.randomUUID(),source,files,
  original:part.body,date,stage:'',title:Array.from(part.body.split('\n')[0]).slice(0,30).join(''),
  selected:!/^(?:dot|助手|assistant|通话时间)$/i.test(part.speaker),
  duplicate:false,frozen:false,done:false,error:''};
}
export function combine(parts:Candidate[]){
 if(parts.length<2||parts.some(p=>p.frozen||p.done))return;
 const files=parts.flatMap(p=>p.files);
 if(files.length>6)return;
 const body=parts.map(p=>p.body).join('\n\n');
 if(body.length>10000)return;
 const dates=new Set(parts.map(p=>p.date).filter(Boolean));
 const merged=candidate({body,speaker:''},'合并的片段',files,dates.size===1?[...dates][0]:'');
 merged.original=parts.map(p=>p.original).join('\n\n');
 if(parts.every(p=>p.stage===parts[0].stage))merged.stage=parts[0].stage;
 return merged;
}
export function duplicates(rows:Candidate[],existing:FragmentDetail[]){
 const norm=(s:string)=>s.trim().normalize('NFC').replace(/\s+/g,' ');
 const known=new Set(existing.map(item=>norm(item.fragment.body)));
 for(const row of rows){
  if(row.files.length)continue;
  const text=norm(row.body);
  const duplicate=known.has(text);
  if(duplicate&&!row.duplicate&&!row.frozen)row.selected=false;
  row.duplicate=duplicate;
  known.add(text);
 }
}
export function summarize(rows:Candidate[]){
 const years=new Map<string,number>();
 const savedYears=new Map<string,number>();
 let count=0,photos=0,done=0,repeated=0,unknown=0,chapters=0,savedPhotos=0,savedEntries=0;
 for(const row of rows){
  if(row.done){
   done++;savedPhotos+=row.files.length;
   if(row.saved?.fragment.convertedEntryId)savedEntries++;
   const year=row.date?row.date.slice(0,4)+' 年':'时间待补';
   savedYears.set(year,(savedYears.get(year)||0)+1);
   continue;
  }
  if(row.duplicate)repeated++;
  if(!row.selected)continue;
  count++;photos+=row.files.length;
  if(row.stage)chapters++;
  if(!row.date){unknown++;continue;}
  const year=row.date.slice(0,4);
  years.set(year,(years.get(year)||0)+1);
 }
 return {count,photos,done,repeated,unknown,chapters,years:[...years].sort(),savedYears:[...savedYears].sort(),savedPhotos,savedEntries};
}
export function problem(row:Candidate){
 if(!row.body.trim()||row.body.length>10000)return '请填写 1 到 10000 字的正文。';
 if(row.stage&&row.title.length>120)return '标题最多 120 字。';
 try{dateFields(row.date);}catch{return '日期请填 YYYY、YYYY-MM 或 YYYY-MM-DD，也可以留空。';}
 return '';
}

// Persist the two steps independently. Never replace a request after an ambiguous response.
export async function collect(row:Candidate,client:Pick<ApiClient,'saveFragment'|'convertFragment'>,active:()=>boolean){
 if(row.done||!active())return;
 const issue=problem(row);
 if(issue)throw new Error(issue);
 row.frozen=true;
 if(!row.saved){
  const saved=await client.saveFragment({body:row.body,...dateFields(row.date),version:0,submissionKey:row.key},undefined,row.files);
  if(!saved?.fragment?.id||!Number.isInteger(saved.fragment.version))throw new Error('暂时无法确认收录结果，请重试。');
  row.saved=saved;
 }
 const f=row.saved.fragment;
 if(f.deleted)throw new Error('片段已在回收站，请到片段箱核对。');
 if(row.stage&&!f.convertedEntryId){
  if(!active())return;
  const result=await client.convertFragment(f.id,{version:f.version,submissionKey:row.convertKey,stageId:row.stage,title:row.title,feelings:''});
  if(!result.fragment.convertedEntryId)throw new Error('请在片段箱核对转换结果。');
  row.saved=result;
 }
 row.done=true;
}

export interface RecallWork {
 owner:string; text:string; answer:string; question:number; rows:Candidate[]; hashes:Set<string>;
}
